package com.fanjv.netproxy.core.module

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.api.ModuleConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface ModuleEnvironment {
    suspend fun availability(): ModuleAvailability
    suspend fun reconnect(candidate: ModuleConnection)
}

class ModuleAccessViewModel(
    private val environment: ModuleEnvironment,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow<ModuleAvailability?>(null)
    val state = _state.asStateFlow()
    private var refreshJob: Job? = null

    private var reconnecting = false

    suspend fun reconnect(candidate: ModuleConnection) {
        check(!reconnecting)
        reconnecting = true
        try {
            refreshJob?.cancelAndJoin()
            environment.reconnect(candidate)
            _state.value = ModuleAvailability(ModuleConnectionState.READY)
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
            } catch (_: Exception) {
                ModuleAvailability(ModuleConnectionState.UNAVAILABLE)
            }
        }
    }
}
