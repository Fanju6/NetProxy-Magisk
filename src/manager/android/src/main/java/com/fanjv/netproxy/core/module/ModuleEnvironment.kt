package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ModuleConnection
import kotlinx.coroutines.CancellationException

internal class AndroidModuleEnvironment(private val client: ModuleApiClient) : ModuleEnvironment {
    override suspend fun availability(): ModuleAvailability {
        return try {
            ModuleAvailability.fromInfo(client.get("/info"))
        } catch (error: CancellationException) { throw error }
        catch (error: ModuleApiException) {
            ModuleAvailability(if (error.resultCode == "api.unauthorized") ModuleConnectionState.UNAUTHORIZED else ModuleConnectionState.UNAVAILABLE)
        }
    }

    override suspend fun reconnect(candidate: ModuleConnection) = ModuleAvailability.fromInfo(client.reconnect(candidate))
}
