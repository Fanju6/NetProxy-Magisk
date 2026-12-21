package com.fanjv.netproxy.feature.dashboard.presentation

import com.fanjv.netproxy.core.module.ModuleAvailability
import com.fanjv.netproxy.core.module.ModuleConnectionState
import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardSnapshotReducerTest {
    @Test
    fun `computes resource usage from a service snapshot`() {
        val reducer = DashboardSnapshotReducer()
        val initial = CatalogDashboardUiState(connection = ModuleAvailability(ModuleConnectionState.READY, "10.0.0.2"))
        reducer.reduce(initial, service(download = 1_000, upload = 500), 1_000)

        val state = reducer.reduce(
            initial,
            service(
                download = 3_000,
                upload = 1_500,
                processTicks = 30,
                systemTicks = 200,
                memoryPercent = 25f
            ),
            3_000,
        )

        assertEquals(3_000, state.downloadTotal)
        assertEquals(1_500, state.uploadTotal)
        assertEquals(40f, state.cpuUsage)
        assertEquals(25f, state.memoryUsage)
        assertEquals("10.0.0.2", state.internalIp)
    }

    @Test
    fun `uses service ready time as the only startup time`() {
        val reducer = DashboardSnapshotReducer()

        val first = reducer.reduce(
            CatalogDashboardUiState(),
            service(pid = 10, readyAt = 95),
            101_000,
        )
        val restarted = reducer.reduce(
            first,
            service(pid = 11, readyAt = 105),
            106_000,
        )

        assertEquals(95, first.readyAt)
        assertEquals(6, first.uptimeSeconds)
        assertEquals(105, restarted.readyAt)
        assertEquals(1, restarted.uptimeSeconds)
    }

    @Test
    fun `shows the effective runtime outbound mode`() {
        val reducer = DashboardSnapshotReducer()

        val state = reducer.reduce(
            CatalogDashboardUiState(),
            service(outboundMode = "Direct", configuredOutboundMode = "Rule"),
            1_000,
        )

        assertEquals("Direct", state.outboundMode)
    }

    @Test
    fun `preserves custom modes from native status`() {
        val snapshot = service(outboundMode = "Office").copy(
            availableOutboundModes = listOf("Office", "Direct")
        )
        val state = DashboardSnapshotReducer().reduce(
            CatalogDashboardUiState(), snapshot, 1_000
        )
        assertEquals("Office", state.outboundMode)
        assertEquals(listOf("Office", "Direct"), state.availableOutboundModes)
    }

    private fun service(
        pid: Int = 10,
        readyAt: Long = 1,
        download: Long = 0,
        upload: Long = 0,
        processTicks: Long = 10,
        systemTicks: Long = 100,
        memoryPercent: Float? = null,
        outboundMode: String = "Rule",
        configuredOutboundMode: String = outboundMode
    ) = ServiceStatusSnapshot(
        state = "ready",
        pid = pid,
        readyAt = readyAt,
        downloadTotal = download,
        uploadTotal = upload,
        processCpuTicks = processTicks,
        systemCpuTicks = systemTicks,
        cpuCount = 2,
        memoryPercent = memoryPercent,
        outboundMode = outboundMode,
        configuredOutboundMode = configuredOutboundMode
    )
}
