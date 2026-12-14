package com.fanjv.netproxy

import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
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
}
