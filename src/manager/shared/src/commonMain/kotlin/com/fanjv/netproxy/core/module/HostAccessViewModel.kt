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

    private var reconnecting = false

    suspend fun reconnect(candidate: ApiConnection) {
        check(!reconnecting)
        reconnecting = true
        try {
            refreshJob?.cancelAndJoin()
            _state.value = environment.reconnect(candidate)
        } finally {
            reconnecting = false
        }
    }

    fun refresh() {
        if (reconnecting || refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _state.value = try {
                environment.availability()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ModuleApiException) {
                HostAvailability(if (error.resultCode == "api.unauthorized") ApiConnectionState.UNAUTHORIZED else ApiConnectionState.UNAVAILABLE)
            } catch (_: Exception) {
                HostAvailability(ApiConnectionState.UNAVAILABLE)
            }
        }
    }
}
