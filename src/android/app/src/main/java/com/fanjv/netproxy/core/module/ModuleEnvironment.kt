package com.fanjv.netproxy.core.module

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ModuleConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import java.net.Inet4Address
import java.net.NetworkInterface

internal enum class ModuleConnectionState { READY, UNAVAILABLE, UNAUTHORIZED }
internal data class ModuleAvailability(val state: ModuleConnectionState) {
    val available: Boolean get() = state == ModuleConnectionState.READY
}

internal interface ModuleEnvironment {
    val totalMemoryBytes: Long
    suspend fun availability(): ModuleAvailability
    suspend fun reconnect(candidate: ModuleConnection)
}

internal class ModuleAccessViewModel(
    private val environment: ModuleEnvironment,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow<ModuleAvailability?>(null)
    val state = _state.asStateFlow()
    private var refreshJob: Job? = null

    suspend fun reconnect(candidate: ModuleConnection) {
        refreshJob?.cancelAndJoin()
        environment.reconnect(candidate)
        _state.value = ModuleAvailability(ModuleConnectionState.READY)
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _state.value = try {
                environment.availability()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ModuleAvailability(ModuleConnectionState.UNAVAILABLE)
            }
        }
    }
}

internal class AndroidModuleEnvironment(
    context: Context,
    private val client: ModuleApiClient
) : ModuleEnvironment {
    override val totalMemoryBytes: Long = ActivityManager.MemoryInfo().also { info ->
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.getMemoryInfo(info)
    }.totalMem

    // 内网地址不一定在默认网络上。沿用网卡顺序，只在前台订阅和网络变化时重新枚举。
    val localAddresses = callbackFlow<Unit> {
        trySend(Unit)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                trySend(Unit)
            }

            override fun onLost(network: Network) {
                trySend(Unit)
            }
        }
        try {
            val request = NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
            manager.registerNetworkCallback(request, callback)
        } catch (_: RuntimeException) {
            // 系统拒绝注册时仍提供初始地址，不影响服务事件。
            close()
            return@callbackFlow
        }
        awaitClose { runCatching { manager.unregisterNetworkCallback(callback) }.getOrNull() }
    }.conflate().map {
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress ?: "--"
        }.getOrDefault("--")
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun availability(): ModuleAvailability {
        return try {
            client.get("/info")
            ModuleAvailability(ModuleConnectionState.READY)
        } catch (error: CancellationException) { throw error }
        catch (error: ModuleApiException) {
            ModuleAvailability(if (error.resultCode == "api.unauthorized") ModuleConnectionState.UNAUTHORIZED else ModuleConnectionState.UNAVAILABLE)
        }
    }

    override suspend fun reconnect(candidate: ModuleConnection) = client.reconnect(candidate)
}
