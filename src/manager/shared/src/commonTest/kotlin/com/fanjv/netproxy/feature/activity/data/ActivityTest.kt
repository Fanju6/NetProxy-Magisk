package com.fanjv.netproxy.feature.activity.data

import androidx.compose.ui.unit.Density
import com.fanjv.netproxy.feature.activity.presentation.CenterActivityNotice
import com.fanjv.netproxy.feature.activity.presentation.RequestSort
import com.fanjv.netproxy.feature.activity.presentation.RequestStatus
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityTest {
    @Test
    fun connectionsDecodeAndMatch() {
        val snapshot = Json { ignoreUnknownKeys = true }.decodeFromString<Connections>(
            """{"online":true,"total":1,"items":[{"id":"01234567-89ab-4cde-8abc-0123456789ab","network":"tcp","inbound":"tun-in","source":"192.0.2.3:51000","destination":"198.51.100.1:443","domain":"example.org","protocol":"tls","app":"org.example.browser","rule":"domain_suffix=example.org","outbound":"Example","outbound_type":"vless","chain":["Example","Auto","Proxy"],"started_at_ms":1782000000000,"closed_at_ms":0,"upload_rate":128,"download_rate":512,"upload":1024,"download":4096}]}"""
        )
        val item = snapshot.items.single()
        assertTrue(item.matches("BROWSER"))
        assertTrue(item.matches("proxy"))
        assertTrue(item.matches("VLESS"))
        assertEquals("Proxy → Auto → Example", item.routeChain)
        assertEquals("", item.copy(chain = listOf("Example")).routeChain)
        assertTrue(item.matches("198.51.100.1"))
        assertFalse(item.matches("example.net"))
        assertEquals("example.org", item.target)
        assertEquals(item.destination, item.copy(domain = "").target)
        assertEquals(512L, item.downloadRate)

        val closed = item.copy(id = "closed", started = item.started + 1, closed = item.started + 2,
            uploadRate = 0, downloadRate = 0, upload = 5000)
        val fast = item.copy(id = "fast", started = item.started - 1, uploadRate = 800)
        val items = listOf(fast, closed, item)
        assertEquals(listOf(fast, item), items.filter(RequestStatus.Active::accepts))
        assertEquals(listOf(closed), items.filter(RequestStatus.Closed::accepts))
        assertEquals(items, items.filter(RequestStatus.All::accepts))
        assertEquals(listOf(closed, item, fast), items.sortedWith(RequestSort.Time.order))
        assertEquals(listOf(fast, item, closed), items.sortedWith(RequestSort.Speed.order))
        assertEquals(listOf(closed, item, fast), items.sortedWith(RequestSort.Traffic.order))
    }

    @Test
    fun noticeCentersBelowSearchOrRankingTabsAndNeverOverlapsContent() {
        fun positions(height: Int, vararg sizes: Int) = with(CenterActivityNotice) {
            IntArray(sizes.size).also { Density(1f).arrange(height, sizes, it) }.toList()
        }
        assertEquals(listOf(0, 292), positions(620, 56, 92))
        assertEquals(listOf(0, 56), positions(110, 56, 92))
        assertEquals(listOf(0, 296, 440), positions(620, 296, 56, 92))
        assertEquals(listOf(0, 80, 376, 480), positions(620, 80, 296, 56, 92))
        assertEquals(listOf(0, 296, 352), positions(320, 296, 56, 92))
    }

    @Test
    fun reportsUseExactFilters() {
        assertEquals(mapOf("period" to "day", "offset" to "0"), UsageQuery().parameters())
        assertEquals(mapOf("period" to "month", "offset" to "1", "dimension" to "node", "value" to "A + B"),
            UsageQuery(2, 1, Dimension.Node to "A + B").parameters())
        assertEquals("", UsageQuery(filter = Dimension.App to "").parameters()["value"])
        assertEquals(8_000_000_000L, Traffic(4_000_000_000, 4_000_000_000).sum)
    }
}
