package com.fanjv.netproxy.feature.dashboard.presentation

import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DashboardCpuSampleTest {
    @Test
    fun usesDeltasOnlyWithinTheSameCore() {
        val reducer = DashboardSnapshotReducer()
        val sample = ServiceStatusSnapshot(
            "ready", coreStartedAtMillis = 1, processCpuTicks = 10, systemCpuTicks = 100,
            memoryPercent = 10f, cpuCount = 2,
        )
        val first = reducer.reduce(CatalogDashboardUiState(), sample, 100)
        assertNull(first.cpuUsage)
        val next = sample.copy(processCpuTicks = 20, systemCpuTicks = 200)
        val measured = reducer.reduce(first, next, 200)
        assertEquals(20f, measured.cpuUsage)
        assertEquals(10f, measured.memoryUsage)
        assertEquals(20f, reducer.reduce(measured, sample, 200).cpuUsage)
        assertNull(reducer.reduce(measured, next.copy(coreStartedAtMillis = 2), 300).cpuUsage)
    }

    @Test
    fun onlyUsesMemoryPercentFromTheRunningService() {
        val reducer = DashboardSnapshotReducer()
        val state = CatalogDashboardUiState()
        val running = ServiceStatusSnapshot("ready", memoryPercent = 5.5f)
        val measured = reducer.reduce(state, running, 0)
        assertEquals(5.5f, measured.memoryUsage)
        assertNull(reducer.reduce(measured, running.copy(memoryPercent = null), 0).memoryUsage)
        assertNull(reducer.reduce(measured, running.copy(state = "stopped"), 0).memoryUsage)
    }
}
