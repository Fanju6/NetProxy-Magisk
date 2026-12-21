package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection

class LocalHostEnvironment(private val client: NetProxyApiClient) : HostEnvironment {
    override suspend fun availability() = HostAvailability.fromInfo(client.get("/info"))

    override suspend fun reconnect(candidate: ApiConnection) = HostAvailability.fromInfo(client.reconnect(candidate))
}
