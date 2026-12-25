package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.ModuleApiResponse
import com.fanjv.netproxy.core.api.ApiConnection
import kotlinx.serialization.json.Json

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class HostAccessViewModelTest {
    @Test fun explicitReconnectCancelsOldProbeBeforePublishingConfirmedAccess(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val connected = CompletableDeferred<Unit>()
        val vm = HostAccessViewModel(object : HostEnvironment {
            override suspend fun availability(): HostAvailability {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            override suspend fun reconnect(candidate: ApiConnection): HostAvailability {
                assertEquals("http://127.0.0.1:9092", candidate.address)
                assertTrue(cancelled.isCompleted)
                connected.complete(Unit)
                return HostAvailability.fromInfo(ModuleApiResponse("api.info", "",
                    Json.parseToJsonElement("""{"device_ipv4":"192.168.50.1"}""")))
            }
        }, this)
        vm.refresh()
        withTimeout(5_000) { entered.await(); vm.reconnect(ApiConnection("http://127.0.0.1:9092", "NETPROXY")); connected.await() }
        assertEquals(HostAvailability(ApiConnectionState.READY, "192.168.50.1"), vm.state.value)
    }

    @Test fun resumeDuringReconnectDoesNotStartCompetingProbe() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var probes = 0
        val vm = HostAccessViewModel(object : HostEnvironment {
            override suspend fun availability(): HostAvailability {
                probes++
                return HostAvailability(ApiConnectionState.UNAVAILABLE)
            }
            override suspend fun reconnect(candidate: ApiConnection): HostAvailability {
                entered.complete(Unit)
                release.await()
                return HostAvailability(ApiConnectionState.READY, "192.0.2.1")
            }
        }, this)
        val reconnect = launch { vm.reconnect(ApiConnection.Default) }
        entered.await()
        vm.refresh()
        yield()
        release.complete(Unit)
        reconnect.join()
        assertEquals(0, probes)
        assertTrue(vm.state.value!!.available)
    }

    private fun model(scope: CoroutineScope, query: suspend () -> HostAvailability) =
        HostAccessViewModel(object : HostEnvironment {
            override suspend fun availability() = query()
            override suspend fun reconnect(candidate: ApiConnection) = query()
        }, scope)

    @Test fun refreshIsSingleFlightAndKeepsPreviousStateWhileChecking() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        try {
            val vm = model(scope) {
                if (++calls == 1) HostAvailability(ApiConnectionState.UNAVAILABLE)
                else {
                    started.complete(Unit)
                    finish.await()
                    HostAvailability(ApiConnectionState.READY)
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
                if (fail) error("unavailable") else HostAvailability(ApiConnectionState.READY)
            }
            vm.refresh()
            withTimeout(2_000) { vm.state.first { it?.available == true } }
            fail = true
            vm.refresh()
            withTimeout(2_000) { vm.state.first { it?.available == false } }
        } finally { scope.cancel() }
    }

    @Test fun addressCanArriveAfterAccessIsReady(): Unit = runBlocking {
        var calls = 0
        val vm = model(this) {
            HostAvailability(ApiConnectionState.READY, if (++calls == 1) null else "192.0.2.12")
        }
        vm.refresh()
        withTimeout(3000) { vm.state.first { it?.deviceIpv4 == "192.0.2.12" } }
        assertEquals(2, calls)
    }

    @Test fun capabilitiesComeFromHostNotPlatformName() {
        val info = ModuleApiResponse("api.info", "", Json.parseToJsonElement(
            """{"platform":"desktop","interfaces":["eth0","wlan0"],"capabilities":{"inbound_backends":["tun"],"app_proxy":false,"network_matching":true,"auto_start":false,"tun_auto_redirect":false}}"""
        ))
        val host = HostAvailability.fromInfo(info)
        assertEquals(listOf("eth0", "wlan0"), host.interfaces)
        val caps = host.capabilities
        assertEquals(true, caps.tunOnly)
        assertEquals(false, caps.appProxy)
        assertEquals(true, caps.networkMatching)
        assertEquals(false, caps.autoStart)
    }

    @Test fun infoWithoutAddressDoesNotUseTheConnectionAddress() {
        val info = ModuleApiResponse("api.info", "", Json.parseToJsonElement("{}"))
        assertEquals(HostAvailability(ApiConnectionState.READY), HostAvailability.fromInfo(info))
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
