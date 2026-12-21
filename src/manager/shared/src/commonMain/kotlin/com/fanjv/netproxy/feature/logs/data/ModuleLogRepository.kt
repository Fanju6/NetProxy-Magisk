package com.fanjv.netproxy.feature.logs.data

import com.fanjv.netproxy.core.api.ModuleDownloadTarget
import com.fanjv.netproxy.core.api.NetProxyApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 通过同一模块 API 读取和清理两类日志。 */
open class ModuleLogRepository(private val client: NetProxyApiClient) {
    suspend fun downloadReport(target: ModuleDownloadTarget, version: String, code: Int? = null) {
        client.download("/diagnostics/export", buildMap {
            put("manager_version", version)
            if (code != null) put("manager_version_code", code.toString())
        }, target)
    }

    suspend fun read(type: LogType, lines: Int = 800): List<LogItem> {
        val data = client.get("/logs", mapOf("kind" to type.commandName, "lines" to lines.toString())).data.jsonObject
        return withContext(Dispatchers.Default) { when (type) {
            LogType.SERVICE -> {
                val entries = data["entries"]?.jsonArray
                    ?: error("Native 日志响应缺少 entries")
                LogParser.parseNative(entries)
            }

            LogType.KERNEL -> {
                val content = data["content"]?.jsonPrimitive?.content.orEmpty()
                LogParser.parseKernel(content)
            }
        } }
    }

    suspend fun clear(type: LogType) {
        client.delete("/logs", mapOf("kind" to type.commandName))
    }

    private val LogType.commandName: String
        get() = when (this) {
            LogType.SERVICE -> "service"
            LogType.KERNEL -> "core"
        }
}
