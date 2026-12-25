package com.fanjv.netproxy.core.config

import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.encodeModulePathSegment
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class UpdateChannel(val page: String) {
    Stable("latest"), Nightly("tag/nightly")
}

@kotlinx.serialization.Serializable
data class OfficialRelease(
    val version: String,
    @kotlinx.serialization.SerialName("version_code") val build: Long,
    @kotlinx.serialization.Transient val channel: UpdateChannel = UpdateChannel.Stable,
) {
    val tag get() = version.removePrefix("Module ")
    val displayVersion get() = if (channel == UpdateChannel.Nightly) "$tag (#$build)" else tag
    val downloadTag get() = if (channel == UpdateChannel.Nightly) "nightly" else tag
}

class ReleaseInstaller(
    val platform: String,
    val install: suspend (OfficialRelease, (Int) -> Unit) -> Unit,
)

/** 模块与 sing-box 配置的事务读取、校验和写入入口。 */
class ConfigRepository(
    private val client: NetProxyApiClient,
    private val awaitPendingWrites: suspend (String) -> Unit = {}
) {
    suspend fun listDocuments(): List<ManagedConfigDocument> =
        client.read("/configs")

    private fun configPath(target: String) = "/configs/" + encodeModulePathSegment(target)

    suspend fun read(target: String): String =
        readSnapshot(target).content

    suspend fun readSnapshot(target: String): ConfigSnapshot {
        awaitPendingWrites(target)
        return client.read(configPath(target))
    }

    suspend fun apply(target: String, content: String, revision: String): String =
        client.put(configPath(target), buildJsonObject { put("content", content); put("revision", revision) }).data.jsonObject["revision"]?.jsonPrimitive?.content
            ?: error("模块没有返回配置版本")

    suspend fun reset(target: String, revision: String) {
        client.put(configPath(target), buildJsonObject { put("reset", true); put("revision", revision) })
    }

    suspend fun resetInstance(): String =
        client.get("/info").data.jsonObject.getValue("instance_id").jsonPrimitive.content

    suspend fun clearData(instance: String) {
        client.post("/service/reset", buildJsonObject {
            put("instance_id", instance)
            put("confirm", true)
        })
    }

    suspend fun latestRelease(channel: UpdateChannel): OfficialRelease {
        val query = if (channel == UpdateChannel.Nightly) mapOf("channel" to "nightly") else emptyMap()
        return client.read<OfficialRelease>("/updates/latest", query).copy(channel = channel)
    }

    suspend fun check() {
        client.post("/service/check")
    }

    suspend fun validate(target: String, content: String, revision: String) {
        client.post(configPath(target) + "/validate", buildJsonObject { put("content", content); put("revision", revision) },
            mutation = false)
    }

    suspend fun ebpfStatus(mode: String = "configured"): String =
        client.post("/diagnostics/ebpf", buildJsonObject { put("mode", mode) }).data.jsonObject["content"]
            ?.jsonPrimitive?.content
            ?: error("模块没有返回 eBPF 诊断结果")

    suspend fun savedWifiNetworks(): List<String> =
        client.json.decodeFromJsonElement(client.get("/network/wifi").data.jsonObject.getValue("ssids"))
}
