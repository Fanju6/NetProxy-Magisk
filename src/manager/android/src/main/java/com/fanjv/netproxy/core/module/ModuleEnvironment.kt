package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ApiConnection
import kotlinx.coroutines.CancellationException

internal class AndroidHostEnvironment(private val client: NetProxyApiClient) : HostEnvironment {
    override suspend fun availability(): HostAvailability {
        return try {
            HostAvailability.fromInfo(client.get("/info"))
        } catch (error: CancellationException) { throw error }
        catch (error: ModuleApiException) {
            HostAvailability(if (error.resultCode == "api.unauthorized") ApiConnectionState.UNAUTHORIZED else ApiConnectionState.UNAVAILABLE)
        }
    }

    override suspend fun reconnect(candidate: ApiConnection) = HostAvailability.fromInfo(client.reconnect(candidate))
}
