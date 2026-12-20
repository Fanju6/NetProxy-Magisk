package com.fanjv.netproxy.core.module

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ModuleConnectionState { READY, UNAVAILABLE, UNAUTHORIZED }

data class ModuleAvailability(val state: ModuleConnectionState) {
    val available: Boolean get() = state == ModuleConnectionState.READY
}

@Serializable
data class ServiceStatusSnapshot(
    val state: String,
    val pid: Int? = null,
    @SerialName("started_at") val startedAt: Long = 0,
    @SerialName("core_started_at_millis") val coreStartedAtMillis: Long = 0,
    @SerialName("ready_at") val readyAt: Long = 0,
    @SerialName("uptime_seconds") val uptimeSeconds: Long = 0,
    val error: String = "",
    @SerialName("outbound_mode") val outboundMode: String = "unknown",
    @SerialName("configured_outbound_mode") val configuredOutboundMode: String = "",
    @SerialName("available_outbound_modes") val availableOutboundModes: List<String> = emptyList(),
    @SerialName("configured_backend") val configuredBackend: String = "",
    @SerialName("active_backend") val activeBackend: String? = null,
    @SerialName("memory_percent") val memoryPercent: Float? = null,
    @SerialName("process_cpu_ticks") val processCpuTicks: Long = 0,
    @SerialName("system_cpu_ticks") val systemCpuTicks: Long = 0,
    @SerialName("cpu_count") val cpuCount: Int = 1,
    @SerialName("connections_in") val connectionsIn: Int = 0,
    @SerialName("connections_out") val connectionsOut: Int = 0,
    @SerialName("upload_total") val uploadTotal: Long = 0,
    @SerialName("download_total") val downloadTotal: Long = 0,
    @SerialName("worker_state") val workerState: String = "stopped",
    @SerialName("worker_pid") val workerPid: Int? = null
)
