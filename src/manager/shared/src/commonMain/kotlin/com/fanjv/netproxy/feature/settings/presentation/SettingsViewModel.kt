package com.fanjv.netproxy.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.config.ConfigurationWrites
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.UpdateChannel
import com.fanjv.netproxy.core.api.ApiConnection
import kotlinx.serialization.json.*
import com.fanjv.netproxy.feature.settings.data.applyAutoStart
import com.fanjv.netproxy.feature.settings.data.applyWifi
import com.fanjv.netproxy.feature.settings.data.readAutoStart
import com.fanjv.netproxy.feature.settings.data.readWifi
import com.fanjv.netproxy.feature.settings.model.HostAutoStartConfig
import com.fanjv.netproxy.feature.settings.model.HostWifiConfig
import com.fanjv.netproxy.feature.settings.model.WifiPolicySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: ConfigRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val writes: ConfigurationWrites = ConfigurationWrites(scope)
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(SettingsUiState())
    val state = mutableState.asStateFlow()
    private var wifiSnapshot: HostWifiConfig? = null
    private var autoStartSnapshot: HostAutoStartConfig? = null
    private val confirmedWifi get() = wifiSnapshot?.wifi ?: WifiPolicySettings()
    private var saveJob: Job? = null
    private var requestedWifi: WifiPolicySettings? = null
    private var refreshJob: Job? = null

    fun refresh(includeWifi: Boolean = true) {
        if (state.value.isLoading || state.value.isSaving || state.value.hasPendingWifi || state.value.requiresReload) return
        mutableState.value = state.value.copy(isLoading = true, error = "")
        refreshJob = viewModelScope.launch {
            try {
                mutableState.value = readSettings(includeWifi)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.value = state.value.copy(isLoading = false, error = error.userMessage())
            }
        }
    }

    fun setWifiEnabled(value: Boolean) = edit { it.copy(enabled = value) }
    fun setWifiSsidMode(value: String) = edit { it.copy(mode = value) }
    fun setWifiSsids(values: List<String>) = edit { it.withSsids(values.distinct()) }
    fun setProxyOnNonWifi(value: Boolean) = edit { it.copy(proxyOnNonWifi = value) }
    suspend fun latestRelease(channel: UpdateChannel) = repository.latestRelease(channel)

    suspend fun readApi() = repository.readSnapshot("netproxy/api").let { snapshot ->
        HostApi(Json.parseToJsonElement(snapshot.content).jsonObject["api"]?.jsonObject ?: JsonObject(emptyMap()), snapshot.revision)
    }

    suspend fun saveApi(previous: HostApi, value: ApiConnection) {
        val api = buildJsonObject {
            previous.fields.forEach { (k, v) -> put(k, v) }
            put("listen", value.address)
            put("secret", value.secret)
        }
        repository.apply("netproxy/api", buildJsonObject { put("api", api) }.toString(), previous.revision)
    }

    class HostApi(val fields: JsonObject, val revision: String) {
        fun connection() = ApiConnection(fields["listen"]?.jsonPrimitive?.content ?: ApiConnection.Default.address.removePrefix("http://"),
            fields["secret"]?.jsonPrimitive?.content ?: ApiConnection.Default.secret)
    }

    suspend fun resetRevision(target: String) = repository.readSnapshot(target).revision

    suspend fun reset(target: String, revision: String): Boolean {
        var applied = false
        writes.launch(target, write = {
            repository.reset(target, revision)
            applied = true
        }).join()
        return applied
    }

    suspend fun savedWifiNetworks(): List<String> = repository.savedWifiNetworks()

    private fun edit(transform: (WifiPolicySettings) -> WifiPolicySettings) {
        if (!state.value.hasLoaded || state.value.requiresReload) return
        refreshJob?.cancel()
        mutableState.update {
            val wifi = transform(it.wifi)
            it.copy(wifi = wifi, isLoading = false, hasPendingWifi = wifi != confirmedWifi || it.isSavingWifi, error = "")
        }
    }

    fun requestWifiFlush() {
        if (!state.value.hasPendingWifi || state.value.requiresReload) return
        requestedWifi = state.value.wifi
        if (saveJob?.isActive == true) return
        mutableState.update { it.copy(isSavingWifi = true) }
        saveJob = writes.launch("netproxy/wifi", write = {
            try {
                while (requestedWifi != null) {
                    val saved = requestedWifi!!
                    requestedWifi = null
                    if (saved == confirmedWifi) continue
                    val revision = repository.applyWifi(saved, checkNotNull(wifiSnapshot).revision)
                    wifiSnapshot = HostWifiConfig(saved, revision)
                }
            } finally {
                mutableState.update { it.copy(isSavingWifi = false, hasPendingWifi = it.wifi != confirmedWifi) }
            }
        }, onFailure = { error ->
            requestedWifi = null
            mutableState.update { it.copy(requiresReload = true, error = error.userMessage()) }
        })
    }

    fun discardWifiAndReload() {
        if (saveJob?.isActive == true || state.value.isSaving) return
        mutableState.update { it.copy(wifi = confirmedWifi, hasPendingWifi = false, requiresReload = false) }
        refresh()
    }

    fun setAutoStartEnabled(value: Boolean) {
        if (!state.value.hasLoaded || state.value.isSavingAutoStart || state.value.isLoading) return
        val previous = autoStartSnapshot ?: return
        if (value == previous.enabled) return
        mutableState.update { it.copy(isSavingAutoStart = true, error = "") }
        writes.launch("netproxy/auto_start", write = {
            try {
                val revision = repository.applyAutoStart(value, previous.revision)
                autoStartSnapshot = HostAutoStartConfig(value, revision)
                mutableState.update { it.copy(autoStartEnabled = value) }
            } finally {
                mutableState.update { it.copy(isSavingAutoStart = false) }
            }
        }, onFailure = { error ->
            autoStartSnapshot = null
            mutableState.update { it.copy(error = error.userMessage()) }
        })
    }

    private suspend fun readSettings(includeWifi: Boolean): SettingsUiState {
        val wifi = if (includeWifi) repository.readWifi() else null
        val autoStart = repository.readAutoStart()
        currentCoroutineContext().ensureActive()
        wifiSnapshot = wifi
        autoStartSnapshot = autoStart
        return SettingsUiState(
            hasLoaded = true,
            autoStartEnabled = autoStart.enabled,
            wifi = confirmedWifi
        )
    }
}
