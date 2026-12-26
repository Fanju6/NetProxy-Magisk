package com.fanjv.netproxy.feature.settings.presentation

import kotlin.test.*

class TailscaleStatusTest {
    private val running = TailStatus("Running", self = TailDevice(name = "phone"))
    private val login = TailStatus("NeedsLogin", authUrl = "https://login.tailscale.com/example")

    @Test
    fun startupDoesNotOfferLoginOrReuseAnOldLink() {
        for (state in listOf("ServiceStarting", "Starting")) {
            val pending = TailStatus(state)
            assertNull(pending.forDisplay(null))
            assertNull(pending.forDisplay(login))
            assertEquals(running, pending.forDisplay(running))
        }
    }

    @Test
    fun confirmedStatusReplacesPreviousSession() {
        assertEquals(login, login.forDisplay(running))
        assertEquals(running, running.forDisplay(login))
        for (state in listOf("NeedsMachineAuth", "NeedsTailnetLock", "Stopped", "ServiceStopped", "Unavailable")) {
            val next = TailStatus(state)
            assertEquals(next, next.forDisplay(running))
            assertEquals(next, next.forDisplay(login))
        }
    }
}
