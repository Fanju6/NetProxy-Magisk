package com.fanjv.netproxy.core.module

import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ModuleApiResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class ApiConnectionState { READY, UNAVAILABLE, UNAUTHORIZED }

@Serializable
data class HostCapabilities(
    @SerialName("inbound_backends") val inboundBackends: List<String> = emptyList(),
    @SerialName("app_proxy") val appProxy: Boolean = false,
    @SerialName("process_proxy") val processProxy: Boolean = false,
    @SerialName("network_matching") val networkMatching: Boolean = false,
    @SerialName("auto_start") val autoStart: Boolean = false,
    @SerialName("tun_fields") val tunFields: Set<String>? = null,
    @SerialName("tun_auto_redirect") val tunAutoRedirect: Boolean = false,
) {
    val tunOnly get() = inboundBackends.singleOrNull() == "tun"
}

data class HostAvailability(
    val state: ApiConnectionState,
    val deviceIpv4: String? = null,
    val capabilities: HostCapabilities = HostCapabilities(),
    val interfaces: List<String> = emptyList(),
    val version: String = "",
    val build: Long? = null,
    val platform: String = "",
) {
    val available: Boolean get() = state == ApiConnectionState.READY

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromInfo(info: ModuleApiResponse): HostAvailability {
            if (info.code != "api.info") throw ModuleApiException("api.invalid_response", "宿主未返回有效信息")
            val data = info.data as? JsonObject
            val ip = (data?.get("device_ipv4") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val caps = (data?.get("capabilities") as? JsonObject)?.let { json.decodeFromJsonElement<HostCapabilities>(it) }
            val interfaces = data?.get("interfaces")?.let { json.decodeFromJsonElement<List<String>>(it) }.orEmpty()
            fun value(key: String) = (data?.get(key) as? JsonPrimitive)?.content.orEmpty()
            return HostAvailability(ApiConnectionState.READY, ip, caps ?: HostCapabilities(), interfaces,
                value("version"), value("version_code").toLongOrNull(), value("platform"))
        }
    }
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
