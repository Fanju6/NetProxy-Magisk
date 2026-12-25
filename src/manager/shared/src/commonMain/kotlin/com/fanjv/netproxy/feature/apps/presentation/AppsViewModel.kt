package com.fanjv.netproxy.feature.apps.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.config.ConfigurationWrites
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.apps.data.AppIconCache
import com.fanjv.netproxy.feature.apps.data.AppPackageRepository
import com.fanjv.netproxy.feature.apps.data.AppPolicyRepository
import com.fanjv.netproxy.feature.apps.model.AppProxyConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 系统应用清单与分应用策略。 */
class AppsViewModel(
    private val repository: AppPolicyRepository,
    private val packageCatalog: AppPackageRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val modelDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val writes: ConfigurationWrites = ConfigurationWrites(scope),
    val desktop: Boolean = false,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(AppsUiState())
    val state: StateFlow<AppsUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var modelJob: Job? = null
    private var mutationJob: Job? = null
    private var loadRevision = 0L
    private var modelRevision = 0L
    private var confirmedConfig = AppProxyConfig()
    private var draftConfig: AppProxyConfig? = null
    private var requestedConfig: AppProxyConfig? = null
    private val policyMutationMutex = Mutex()
    private var loaded = false

    fun load(force: Boolean = false) {
        if (_state.value.requiresPolicyReload) return
        if (!force && (loadJob?.isActive == true || loaded)) return
        val revision = ++loadRevision
        loadJob?.cancel()
        if (force) {
            modelRevision++
            modelJob?.cancel()
            loaded = false
        }
        _state.update { it.copy(isLoadingApps = true, error = "") }
        loadJob = viewModelScope.launch {
            try {
                if (force || desktop) packageCatalog.invalidatePackageListingCaches()
                val master = coroutineScope {
                    val config = async {
                        policyMutationMutex.withLock {
                            if (draftConfig != null || _state.value.isSavingPolicy) return@withLock draftConfig ?: confirmedConfig
                            val result = repository.config(desktop)
                            currentCoroutineContext().ensureActive()
                            if (revision == loadRevision && draftConfig == null && !_state.value.isSavingPolicy) {
                                confirmedConfig = result
                                publishPolicy()
                            }
                            result
                        }
                    }
                    val snapshot = packageCatalog.snapshot()
                    val policy = config.await()
                    withContext(Dispatchers.Default) {
                        val apps = snapshot.users.flatMap { user ->
                            val profile = if (desktop) "" else requireNotNull(user.id).toString()
                            user.apps.map { app ->
                                currentCoroutineContext().ensureActive()
                                AppInfoModel(app.identifier, app.label.ifBlank { app.identifier }, profile, app.system, app.iconKey)
                            }
                        }
                        // 保留不再运行的已选进程，清单中的真实名称和图标优先。
                        if (!desktop) apps else (apps + (policy.proxyApps + policy.bypassApps).map {
                            AppInfoModel(it, it, userId = "")
                        }).distinctBy { it.id }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (revision != loadRevision) return@launch
                loaded = true
                _state.update {
                    it.copy(
                        masterAppList = master,
                        isLoadingApps = false,
                        hasLoadedApps = true
                    )
                }
                applyFilterAndSort()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                currentCoroutineContext().ensureActive()
                if (revision != loadRevision) return@launch
                _state.update {
                    it.copy(
                        isLoadingApps = false,
                        isFilteringApps = false,
                        hasLoadedApps = true,
                        error = error.userMessage()
                    )
                }
            }
        }
    }

    fun setProxySettings(enabled: Boolean, mode: String? = null) {
        editPolicy { it.copy(enabled = enabled, mode = mode ?: it.mode) }
    }

    fun toggle(appId: String) {
        if (!_state.value.appProxyEnabled) return
        val items = _state.value.proxiedApps
        replaceSelection(if (appId in items) items - appId else items + appId)
    }

    suspend fun smartSelect() {
        val domestic = packageCatalog.classify()
        val selection = state.value.smartSelection(domestic)
        editPolicy { it.copy(proxyApps = selection.proxy.toList(), bypassApps = selection.bypass.toList()) }
    }

    fun replaceSelection(selected: Set<String>) {
        editPolicy { config ->
            if (config.mode == "blacklist") config.copy(bypassApps = selected.toList())
            else config.copy(proxyApps = selected.toList())
        }
    }

    private fun editPolicy(transform: (AppProxyConfig) -> AppProxyConfig) {
        if (!_state.value.policyConfirmed) return
        draftConfig = transform(draftConfig ?: confirmedConfig).takeIf(::policyChanged)
        publishPolicy()
    }

    fun requestPolicyFlush() {
        if (!_state.value.policyConfirmed || (draftConfig == null && mutationJob?.isActive != true)) return
        requestedConfig = draftConfig ?: confirmedConfig
        if (mutationJob?.isActive == true) return
        _state.update { it.copy(isSavingPolicy = true) }
        mutationJob = writes.launch("inbound/app", write = {
            try {
                policyMutationMutex.withLock {
                    while (requestedConfig != null) {
                        val requested = requestedConfig!!.copy(revision = confirmedConfig.revision)
                        requestedConfig = null
                        if (!policyChanged(requested)) continue
                        val applied = repository.apply(requested)
                        currentCoroutineContext().ensureActive()
                        val latest = draftConfig ?: confirmedConfig
                        confirmedConfig = applied
                        // 确认结果只推进 revision，不能覆盖写入期间的新意图或撤销。
                        draftConfig = latest.copy(revision = applied.revision).takeIf(::policyChanged)
                        publishPolicy()
                    }
                }
            } finally {
                _state.update { it.copy(isSavingPolicy = false) }
                publishPolicy(_state.value.error)
            }
        }, onFailure = { error ->
            requestedConfig = null
            _state.update { it.copy(policyConfirmed = false, requiresPolicyReload = true, error = error.userMessage()) }
        })
    }

    fun discardPolicyAndReload() {
        if (mutationJob?.isActive == true) return
        draftConfig = null
        _state.update { it.copy(requiresPolicyReload = false, hasPendingPolicy = false) }
        load(force = true)
    }

    fun setShowSystemApps(show: Boolean) {
        _state.update { it.copy(showSystemApps = show) }
        applyFilterAndSort()
    }

    fun setSelectedFirst(enabled: Boolean) {
        _state.update { it.copy(appSelectedFirst = enabled) }
    }

    fun setReverseSort(enabled: Boolean) {
        _state.update { it.copy(appReverseSort = enabled) }
        applyFilterAndSort()
    }

    fun setShowPackageName(enabled: Boolean) {
        _state.update { it.copy(appShowPackageName = enabled) }
    }

    fun updateSearch(query: String) {
        if (_state.value.appSearchQuery == query) return
        _state.update {
            it.copy(appSearchQuery = query, searchResults = emptyList())
        }
        applyFilterAndSort()
    }

    private fun applyFilterAndSort() {
        val revision = ++modelRevision
        modelJob?.cancel()
        val snapshot = _state.value
        _state.update { it.copy(isFilteringApps = true) }
        modelJob = viewModelScope.launch {
            val (apps, search) = withContext(modelDispatcher) {
                calculateAppsList(snapshot)
            }
            currentCoroutineContext().ensureActive()
            if (revision != modelRevision) return@launch
            _state.update {
                it.copy(allApps = apps, searchResults = search, isFilteringApps = false)
            }
        }
    }

    suspend fun loadIcons(references: List<String>) {
        val ids = references.toSet()
        AppIconCache.loadMissing(_state.value.masterAppList.filter { it.id in ids }.map { it.iconKey }, packageCatalog)
    }

    private fun activeItems(
        mode: String,
        proxyApps: Set<String>,
        bypassApps: Set<String>
    ): Set<String> = if (mode == "blacklist") bypassApps else proxyApps

    private fun publishPolicy(error: String = "") {
        val config = draftConfig ?: confirmedConfig
        val proxyApps = config.proxyApps.toSet()
        val bypassApps = config.bypassApps.toSet()
        _state.update {
            it.copy(
                policyConfirmed = true,
                appProxyEnabled = config.enabled,
                appProxyMode = config.mode,
                proxyApps = proxyApps,
                bypassApps = bypassApps,
                proxiedApps = activeItems(config.mode, proxyApps, bypassApps),
                hasPendingPolicy = draftConfig != null || it.isSavingPolicy,
                error = error
            )
        }
    }

    private fun policyChanged(config: AppProxyConfig) =
        config.enabled != confirmedConfig.enabled || config.mode != confirmedConfig.mode ||
            config.proxyApps.toSet() != confirmedConfig.proxyApps.toSet() ||
            config.bypassApps.toSet() != confirmedConfig.bypassApps.toSet()

}

suspend fun calculateAppsList(
    snapshot: AppsUiState,
): Pair<List<AppInfoModel>, List<AppInfoModel>> {
    val context = currentCoroutineContext()
    var apps = snapshot.masterAppList
        .asSequence()
        .filter {
            context.ensureActive()
            snapshot.showSystemApps || !it.isSystem
        }
        .toList()
    apps = apps.sortedWith { left, right ->
        context.ensureActive()
        appLabelComparator.compare(left, right)
    }
    if (snapshot.appReverseSort) apps = apps.reversed()
    val query = snapshot.appSearchQuery
    val search = if (query.isBlank()) emptyList() else apps.filter {
        context.ensureActive()
        it.label.contains(query, true) || it.packageName.contains(query, true)
    }
    context.ensureActive()
    return apps to search
}

private val appLabelComparator = Comparator<AppInfoModel> { left, right ->
    val labelComparison = left.label.compareTo(right.label, ignoreCase = true)
    if (labelComparison != 0) labelComparison else left.id.compareTo(right.id)
}
