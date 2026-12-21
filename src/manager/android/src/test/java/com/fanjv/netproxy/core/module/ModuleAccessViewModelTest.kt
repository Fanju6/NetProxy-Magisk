package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.ModuleApiResponse
import com.fanjv.netproxy.core.api.ModuleConnection
import kotlinx.serialization.json.Json

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ModuleAccessViewModelTest {
    @Test fun explicitReconnectCancelsOldProbeBeforePublishingConfirmedAccess(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val connected = CompletableDeferred<Unit>()
        val vm = ModuleAccessViewModel(object : ModuleEnvironment {
            override suspend fun availability(): ModuleAvailability {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            override suspend fun reconnect(candidate: ModuleConnection): ModuleAvailability {
                assertEquals("http://127.0.0.1:9092", candidate.address)
                assertTrue(cancelled.isCompleted)
                connected.complete(Unit)
                return ModuleAvailability.fromInfo(ModuleApiResponse("api.info", "",
                    Json.parseToJsonElement("""{"device_ipv4":"192.168.50.1"}""")))
            }
        }, this)
        vm.refresh()
        withTimeout(5_000) { entered.await(); vm.reconnect(ModuleConnection("http://127.0.0.1:9092", "NETPROXY")); connected.await() }
        assertEquals(ModuleAvailability(ModuleConnectionState.READY, "192.168.50.1"), vm.state.value)
    }

    @Test fun resumeDuringReconnectDoesNotStartCompetingProbe() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var probes = 0
        val vm = ModuleAccessViewModel(object : ModuleEnvironment {
            override suspend fun availability(): ModuleAvailability {
                probes++
                return ModuleAvailability(ModuleConnectionState.UNAVAILABLE)
            }
            override suspend fun reconnect(candidate: ModuleConnection): ModuleAvailability {
                entered.complete(Unit)
                release.await()
                return ModuleAvailability(ModuleConnectionState.READY)
            }
        }, this)
        val reconnect = launch { vm.reconnect(ModuleConnection.Default) }
        entered.await()
        vm.refresh()
        yield()
        release.complete(Unit)
        reconnect.join()
        assertEquals(0, probes)
        assertTrue(vm.state.value!!.available)
    }

    private fun model(scope: CoroutineScope, query: suspend () -> ModuleAvailability) =
        ModuleAccessViewModel(object : ModuleEnvironment {
            override suspend fun availability() = query()
            override suspend fun reconnect(candidate: ModuleConnection) = query()
        }, scope)

    @Test fun refreshIsSingleFlightAndKeepsPreviousStateWhileChecking() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        try {
            val vm = model(scope) {
                if (++calls == 1) ModuleAvailability(ModuleConnectionState.UNAVAILABLE)
                else {
                    started.complete(Unit)
                    finish.await()
                    ModuleAvailability(ModuleConnectionState.READY)
                }
            }
            assertNull(vm.state.value)
            vm.refresh()
            withTimeout(2_000) { vm.state.first { it != null } }
            assertFalse(vm.state.value!!.available)
            vm.refresh()
            started.await()
            vm.refresh()
            assertFalse(vm.state.value!!.available)
            finish.complete(Unit)
            withTimeout(2_000) { vm.state.first { it?.available == true } }
            assertEquals(2, calls)
        } finally { scope.cancel() }
    }

    @Test fun failedProbeCannotLeaveCheckingOrKeepStaleAccess(): Unit = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var fail = false
        try {
            val vm = model(scope) {
                if (fail) error("unavailable") else ModuleAvailability(ModuleConnectionState.READY)
            }
            vm.refresh()
            withTimeout(2_000) { vm.state.first { it?.available == true } }
            fail = true
            vm.refresh()
            withTimeout(2_000) { vm.state.first { it?.available == false } }
        } finally { scope.cancel() }
    }

    @Test fun infoWithoutAddressDoesNotUseTheConnectionAddress() {
        val info = ModuleApiResponse("api.info", "", Json.parseToJsonElement("{}"))
        assertEquals(ModuleAvailability(ModuleConnectionState.READY), ModuleAvailability.fromInfo(info))
    }

    @Test fun cancellationIsNotACompletedDenial() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val vm = model(scope) { throw CancellationException() }
        vm.refresh()
        scope.coroutineContext.job.children.toList().joinAll()
        assertNull(vm.state.value)
        scope.cancel()
    }
}
