package com.fanjv.netproxy.feature.settings.model

import com.fanjv.netproxy.core.api.ApiConnection
import kotlinx.serialization.json.*

data class ApiSettings(
    val address: String,
    val port: String,
    val secret: String,
    val origins: String,
) {
    val bindHost get() = when (val ip = address.trim()) {
        "127.0.0.1", "0.0.0.0" -> ip
        "::1", "[::1]" -> "[::1]"
        else -> null
    }
    val validPort get() = port.all { it in '0'..'9' } && port.toIntOrNull() in 1..65535
    val validSecret get() = ApiConnection.isValidSecret(secret)

    override fun toString() = "ApiSettings(address=$bindHost, port=$port)"
}

class HostApi(private val fields: JsonObject, val revision: String) {
    private val listen = fields["listen"]?.jsonPrimitive?.content ?: ApiConnection.Default.address.removePrefix("http://")
    val initial = ApiSettings(
        address = listen.substringBeforeLast(':').removeSurrounding("[", "]"),
        port = listen.substringAfterLast(':'),
        secret = fields["secret"]?.jsonPrimitive?.content ?: ApiConnection.Default.secret,
        origins = (fields["allow_origins"] as? JsonArray)?.joinToString("\n") { it.jsonPrimitive.content }.orEmpty(),
    )

    fun content(value: ApiSettings): String {
        require(value.validPort && value.validSecret)
        val api = buildJsonObject {
            fields.forEach { (key, field) -> put(key, field) }
            put("listen", "${requireNotNull(value.bindHost)}:${value.port.toInt()}")
            put("secret", value.secret)
            if (value.origins != initial.origins) putJsonArray("allow_origins") {
                value.origins.lines().map(String::trim).filter(String::isNotEmpty).distinct().forEach { add(it) }
            }
        }
        return buildJsonObject { put("api", api) }.toString()
    }

    // 监听通配符不是连接地址。远程客户端不能把设备的回环地址当作自己的地址。
    fun connectionAfterSave(current: ApiConnection, value: ApiSettings): ApiConnection? {
        val address = current.address.trimEnd('/')
        val authority = address.substringAfter("://")
        val host = if (authority.startsWith('[')) authority.substringBefore(']') + "]" else authority.substringBefore(':')
        val bind = requireNotNull(value.bindHost)
        val port = value.port.toInt()
        val next = when {
            address.startsWith("http://") && host in listOf("127.0.0.1", "[::1]", "localhost") -> "http://${if (bind == "0.0.0.0") "127.0.0.1" else bind}:$port"
            initial.bindHost == "0.0.0.0" && bind != "0.0.0.0" -> return null
            address.endsWith(":${initial.port}") -> address.substringBeforeLast(':') + ":$port"
            else -> address // 反向代理对外使用独立的端口。
        }
        return ApiConnection(next, value.secret)
    }
}
