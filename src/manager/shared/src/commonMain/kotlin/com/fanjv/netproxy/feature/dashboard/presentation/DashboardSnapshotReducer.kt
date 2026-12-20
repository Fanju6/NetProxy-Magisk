package com.fanjv.netproxy.feature.dashboard.presentation

import com.fanjv.netproxy.core.module.ServiceStatusSnapshot

/** 将服务快照归并为仪表盘状态。 */
class DashboardSnapshotReducer {
    private data class CpuSample(val identity: Long, val pid: Int?, val process: Long, val system: Long)
    private var lastCpuSample: CpuSample? = null

    fun reduce(
        current: CatalogDashboardUiState,
        service: ServiceStatusSnapshot,
        nowMillis: Long,
    ): CatalogDashboardUiState {
        val nowSeconds = nowMillis / 1000
        val displayedReadyAt = service.readyAt
        val displayedUptime = if (displayedReadyAt > 0 && service.state == "ready") {
            (nowSeconds - displayedReadyAt).coerceAtLeast(0)
        } else {
            service.uptimeSeconds
        }
        val ready = service.state == "ready"
        val cpuSample = CpuSample(service.coreStartedAtMillis, service.pid, service.processCpuTicks, service.systemCpuTicks)
        val previousCpu = lastCpuSample?.takeIf { it.identity == cpuSample.identity && it.pid == cpuSample.pid }
        val fresh = ready && cpuSample.system > 0 && previousCpu != null &&
            cpuSample.system > previousCpu.system && cpuSample.process >= previousCpu.process
        val unchanged = ready && previousCpu != null && cpuSample.system <= previousCpu.system
        val cpuUsage = when {
            fresh -> ((cpuSample.process - previousCpu.process).toDouble() /
                (cpuSample.system - previousCpu.system) * service.cpuCount.coerceAtLeast(1) * 100).toFloat()
            unchanged -> current.cpuUsage
            else -> null
        }
        val traffic = service.downloadTotal to service.uploadTotal

        lastCpuSample = when {
            !ready -> null
            unchanged -> previousCpu
            cpuSample.system > 0 -> cpuSample
            else -> null
        }

        return current.copy(
            loading = false,
            serviceStatusKnown = true,
            serviceState = service.state,
            serviceError = service.error,
            readyAt = displayedReadyAt,
            uptimeSeconds = displayedUptime,
            outboundMode = service.outboundMode,
            availableOutboundModes = service.availableOutboundModes.toList(),
            downloadTotal = traffic.first,
            uploadTotal = traffic.second,
            cpuUsage = cpuUsage,
            memoryUsage = service.memoryPercent.takeIf { ready },
        )
    }
}
