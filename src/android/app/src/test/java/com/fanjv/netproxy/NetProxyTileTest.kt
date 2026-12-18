package com.fanjv.netproxy

import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetProxyTileTest {
    @Test
    fun onlyConfirmedStatesAllowToggling() {
        assertEquals(false, ServiceStatusSnapshot("stopped").tileRunning())
        assertEquals(true, ServiceStatusSnapshot("ready", coreStartedAtMillis = 12).tileRunning())
        assertNull(ServiceStatusSnapshot("stopped", pid = 42).tileRunning())
        for (state in listOf("preparing", "starting", "ready", "stopping", "failed", "")) {
            assertNull(ServiceStatusSnapshot(state).tileRunning())
        }
    }

    @Test
    fun temporaryConnectionFailureAndUnconfirmedCoreAreReadAgain() = runTest {
        var reads = 0
        val actual = readTileRunning {
            when (++reads) {
                1 -> throw connectionFailure
                2 -> ServiceStatusSnapshot("ready")
                else -> running
            }
        }
        assertEquals(true, actual)
        assertEquals(3, reads)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stalledReadsAreCancelledWithoutWaitingForTheGeneralHttpTimeout() = runTest {
        var reads = 0
        assertNull(readTileRunning {
            reads++
            awaitCancellation()
        })
        assertEquals(3, reads)
        assertEquals(7_000L, testScheduler.currentTime)
    }

    @Test
    fun authAndCoreFailureDoNotRetryOrBecomeStopped() = runTest {
        var reads = 0
        assertNull(readTileRunning {
            reads++
            throw ModuleApiException("api.unauthorized", "unauthorized")
        })
        assertNull(readTileRunning {
            reads++
            ServiceStatusSnapshot("failed")
        })
        assertEquals(2, reads)
    }

    @Test
    fun staleDisplayedStateIsCorrectedWithoutExecutingTheOppositeAction() = runTest {
        assertEquals(false, toggleTile(expected = true, readStatus = { stopped }) {
            throw AssertionError("unexpected write")
        })
        assertEquals(true, toggleTile(expected = false, readStatus = { running }) {
            throw AssertionError("unexpected write")
        })
        assertNull(toggleTile(expected = false, readStatus = { ServiceStatusSnapshot("starting") }) {
            throw AssertionError("unexpected write")
        })
    }

    @Test
    fun onlySendsOneWriteEvenWhenItsResponseIsLost() = runTest {
        val actions = mutableListOf<String>()
        val statuses = listOf(stopped, ServiceStatusSnapshot("starting"), running).iterator()
        val actual = toggleTile(expected = false, readStatus = { statuses.next() }) { action ->
            actions += action
            throw connectionFailure
        }
        assertEquals(listOf("start"), actions)
        assertEquals(true, actual)
    }

    private val connectionFailure = ModuleApiException("api.connection_failed", "offline")
    private val running = ServiceStatusSnapshot("ready", coreStartedAtMillis = 12)
    private val stopped = ServiceStatusSnapshot("stopped")
}
