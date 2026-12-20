package com.fanjv.netproxy.feature.logs.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 日志类型：服务、内核。 */
enum class LogType {
    SERVICE,
    KERNEL
}

/** 日志级别。 */
enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
    UNKNOWN
}

/** 一条出站连接的路由信息（来源 / 目标 / 出站）。 */
@Immutable
data class OutboundFlow(
    val source: String,
    val target: String,
    val outbound: String
)

/** 解析后的单条日志。 */
@Immutable
data class LogItem(
    val rawLine: String,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val outboundFlow: OutboundFlow? = null,
    val event: String = "",
    val result: String = "",
    val errorCode: String = "",
    val connectionId: String? = null,
    val latency: String? = null,
    val latencyMs: Int? = null
)

/** 将模块服务和内核日志转换为统一展示模型。 */
object LogParser {

    // 格式 1：2026-05-31T18:14:00Z INFO routing: message
    private val kernelLogPattern1 =
        Regex("""^([\d\-T:.Z+]+)\s+([A-Z]+)\s+([^:]+):\s+(.*)$""")

    // 格式 2：INFO[0000] routing: message 或 INFO[0000] [12345] routing: message
    private val kernelLogPattern2 =
        Regex("""^([A-Z]+)\[\d+\]\s+([^:]+):\s+(.*)$""")

    // 格式 3：+0800 2026-05-31 16:12:12 INFO network: message
    private val kernelLogPattern3 =
        Regex("""^([+-]\d{4})\s+([\d\-:\s]+)\s+([A-Z]+)\s+([^:]+):\s+(.*)$""")

    private val connectionPattern =
        Regex("""^\[(\d+)(?:\s+([^\]\s]+))?\s*\]\s*(.*)$""")

    private val latencyPattern =
        Regex("""^(\d+(?:\.\d+)?)(ms|s)$""", RegexOption.IGNORE_CASE)

    // 路由日志：routed connection from X to Y [outbound]
    private val routingPattern =
        Regex("""routed connection from (\S+) to (\S+) \[(\S+)\]""")

    // 出站连接明细（如 outbound connection to 1.1.1.1:443）
    private val outboundConnPattern =
        Regex("""^outbound\s+(?:packet\s+)?connection\s+to\s+(\S+)$""")

    fun parseKernel(content: String): List<LogItem> =
        content.lineSequence()
            .filter(String::isNotBlank)
            .map(::parseKernelLine)
            .toList()

    fun parseNative(entries: JsonArray): List<LogItem> = entries.map { element ->
        val entry = element.jsonObject
        val timestamp = entry.requiredString("timestamp")
        val levelText = entry.requiredString("level")
        val component = entry.requiredString("component")
        val event = entry.requiredString("event")
        val result = entry.requiredString("result")
        val errorCode = entry.requiredString("error_code")
        val message = entry.requiredString("message")
        LogItem(
            rawLine = "[$timestamp] [$levelText] [$component] [$event] [$result] [${errorCode.ifEmpty { "-" }}] $message",
            timestamp = timestamp,
            level = parseLogLevel(levelText),
            tag = component,
            message = message,
            event = event,
            result = result,
            errorCode = errorCode,
        )
    }

    private fun parseKernelLine(line: String): LogItem {
        val m3 = kernelLogPattern3.matchEntire(line)
        if (m3 != null) {
            return kernelItem(
                line,
                formatDateTimeTimestamp(m3.groupValues[2].trim()),
                m3.groupValues[3],
                m3.groupValues[4],
                m3.groupValues[5],
            )
        }
        val m1 = kernelLogPattern1.matchEntire(line)
        if (m1 != null) {
            return kernelItem(
                line,
                formatIsoTimestamp(m1.groupValues[1]),
                m1.groupValues[2],
                m1.groupValues[3],
                m1.groupValues[4],
            )
        }
        val m2 = kernelLogPattern2.matchEntire(line)
        if (m2 != null) {
            return kernelItem(
                line, "", m2.groupValues[1], m2.groupValues[2], m2.groupValues[3],
            )
        }
        return kernelItem(line, "", "", "Kernel", line)
    }

    private fun kernelItem(
        rawLine: String,
        timestamp: String,
        level: String,
        tag: String,
        message: String,
    ): LogItem {
        val tagMatch = connectionPattern.matchEntire(tag)
        val messageMatch = if (tagMatch == null) connectionPattern.matchEntire(message) else null
        val connection = tagMatch ?: messageMatch
        val cleanTag = if (tagMatch != null) tagMatch.groupValues[3] else tag
        val cleanMessage = if (messageMatch != null) messageMatch.groupValues[3] else message
        val latency = connection?.groups?.get(2)?.value?.takeIf(String::isNotEmpty)
        return LogItem(
            rawLine = rawLine,
            timestamp = timestamp,
            level = parseLogLevel(level),
            tag = cleanTag,
            message = cleanMessage,
            outboundFlow = parseOutboundFlow(cleanMessage) ?: parseDetailOutboundFlow(cleanMessage, cleanTag),
            connectionId = connection?.groups?.get(1)?.value,
            latency = latency,
            latencyMs = latency?.let(::parseLatencyMs),
        )
    }

    private fun parseLatencyMs(latency: String): Int? {
        val match = latencyPattern.matchEntire(latency) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val ms = if (match.groupValues[2].equals("s", ignoreCase = true)) value * 1_000 else value
        return ms.takeIf { it.isFinite() }?.toInt()
    }

    private fun Map<String, JsonElement>.requiredString(key: String): String =
        get(key)?.jsonPrimitive?.content ?: error("Native 日志条目缺少 $key")

    private fun parseLogLevel(levelStr: String): LogLevel {
        return when (levelStr.uppercase()) {
            "DEBUG" -> LogLevel.DEBUG
            "INFO" -> LogLevel.INFO
            "WARN", "WARNING" -> LogLevel.WARN
            "ERROR", "FATAL" -> LogLevel.ERROR
            else -> LogLevel.UNKNOWN
        }
    }

    private fun parseOutboundFlow(message: String): OutboundFlow? {
        val matcher = routingPattern.find(message)
        if (matcher != null) {
            return OutboundFlow(
                source = matcher.groupValues[1],
                target = matcher.groupValues[2],
                outbound = matcher.groupValues[3]
            )
        }
        return null
    }

    private fun parseDetailOutboundFlow(message: String, tag: String): OutboundFlow? {
        val matcher = outboundConnPattern.find(message)
        if (matcher != null) {
            val target = matcher.groupValues[1]
            val outbound = parseOutboundFromTag(tag)
            return OutboundFlow(
                source = "Local",
                target = target,
                outbound = outbound
            )
        }
        return null
    }

    private fun parseOutboundFromTag(tag: String): String {
        return try {
            val idx = tag.indexOf("outbound/")
            if (idx != -1) {
                val sub = tag.substring(idx + "outbound/".length)
                val start = sub.indexOf('[')
                val end = sub.indexOf(']')
                if (start != -1 && end != -1 && end > start) {
                    sub.substring(start + 1, end)
                } else {
                    sub
                }
            } else {
                tag
            }
        } catch (_: Exception) {
            tag
        }
    }

    private fun formatIsoTimestamp(isoStr: String): String {
        // 例：2026-05-31T18:14:00Z -> 05-31 18:14:00
        return try {
            if (isoStr.length >= 19) {
                val datePart = isoStr.substring(5, 10) // 05-31
                val timePart = isoStr.substring(11, 19) // 18:14:00
                "$datePart $timePart"
            } else {
                isoStr
            }
        } catch (_: Exception) {
            isoStr
        }
    }

    private fun formatDateTimeTimestamp(dtStr: String): String {
        // 例：2026-05-31 16:12:12 -> 05-31 16:12:12
        return try {
            if (dtStr.length >= 19) {
                dtStr.substring(5, 19)
            } else {
                dtStr
            }
        } catch (_: Exception) {
            dtStr
        }
    }
}
