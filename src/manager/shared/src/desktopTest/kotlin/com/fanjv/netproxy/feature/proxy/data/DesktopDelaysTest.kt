package com.fanjv.netproxy.feature.proxy.data

import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopDelaysTest {
    @Test fun largeGroupsSurviveReopenAndIncompleteWritesAreIgnored() {
        val cache = Preferences.userRoot().node("netproxy-test-" + UUID.randomUUID())
        try {
            val delays = PolicyDelays(42, mapOf("Auto" to (1..1500).associate { "节点-$it" to it }))
            desktopDelays(cache).save(delays)
            assertEquals(delays, desktopDelays(cache).load())
            cache.remove("1")
            assertEquals(PolicyDelays(), desktopDelays(cache).load())
            desktopDelays(cache).save(PolicyDelays(43))
            assertEquals(PolicyDelays(43), desktopDelays(cache).load())
            assertEquals(setOf("0", "count"), cache.keys().toSet())
        } finally {
            cache.removeNode()
        }
    }
}
