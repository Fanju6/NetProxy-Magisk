package com.fanjv.netproxy.core.module

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.api.ModuleApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface HostEnvironment {
    suspend fun availability(): HostAvailability
    suspend fun reconnect(candidate: ApiConnection): HostAvailability
}

class HostAccessViewModel(
    private val environment: HostEnvironment,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow<HostAvailability?>(null)
    val state = _state.asStateFlow()
    private var refreshJob: Job? = null

    private var addressProbe: Job? = null

    private fun publish(result: HostAvailability) {
        _state.value = result
        if (!result.available || !result.deviceIpv4.isNullOrBlank()) return
        // 宿主就绪时网卡可能还未分配地址，补查失败不改变已确认的连接。
        addressProbe = viewModelScope.launch {
            for (wait in listOf(1000L, 3000L, 6000L)) {
                delay(wait)
                val next = try {
                    environment.availability()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    return@launch
                }
                if (!next.available) return@launch
                if (!next.deviceIpv4.isNullOrBlank()) {
                    _state.value = next
                    return@launch
                }
            }
        }
    }

    private var reconnecting = false

    suspend fun reconnect(candidate: ApiConnection) {
        check(!reconnecting)
        reconnecting = true
        try {
            refreshJob?.cancelAndJoin()
            addressProbe?.cancelAndJoin()
            publish(environment.reconnect(candidate))
        } finally {
            reconnecting = false
        }
    }

    fun disconnect() {
        refreshJob?.cancel()
        addressProbe?.cancel()
        publish(HostAvailability(ApiConnectionState.UNAVAILABLE))
    }

    fun refresh() {
        if (reconnecting || refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            addressProbe?.cancelAndJoin()
            val result = try {
                environment.availability()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ModuleApiException) {
                HostAvailability(if (error.resultCode == "api.unauthorized") ApiConnectionState.UNAUTHORIZED else ApiConnectionState.UNAVAILABLE)
            } catch (_: Exception) {
                HostAvailability(ApiConnectionState.UNAVAILABLE)
            }
            publish(result)
        }
    }
}
