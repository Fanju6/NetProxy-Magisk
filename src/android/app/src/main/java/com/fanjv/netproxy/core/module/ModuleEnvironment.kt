package com.fanjv.netproxy.core.module

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ModuleConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.net.Inet4Address
import java.net.NetworkInterface

internal class AndroidModuleEnvironment(
    context: Context,
    private val client: ModuleApiClient
) : ModuleEnvironment {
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
