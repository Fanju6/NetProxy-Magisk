package com.fanjv.netproxy.feature.settings.model

import com.fanjv.netproxy.core.api.ApiConnection
import kotlinx.serialization.json.*

data class ApiSettings(
    val lan: Boolean,
    val port: String,
    val secret: String,
    val origins: String,
) {
    val validPort get() = port.all { it in '0'..'9' } && port.toIntOrNull() in 1..65535
    val validSecret get() = ApiConnection.isValidSecret(secret)

    override fun toString() = "ApiSettings(lan=$lan, port=$port)"
}

class HostApi(private val fields: JsonObject, val revision: String) {
    private val listen = fields["listen"]?.jsonPrimitive?.content ?: ApiConnection.Default.address.removePrefix("http://")
    private val loopback = if (listen.startsWith("[::1]:")) "[::1]" else "127.0.0.1"
    val initial = ApiSettings(
        lan = listen.startsWith("0.0.0.0:"),
        port = listen.substringAfterLast(':'),
        secret = fields["secret"]?.jsonPrimitive?.content ?: ApiConnection.Default.secret,
        origins = (fields["allow_origins"] as? JsonArray)?.joinToString("\n") { it.jsonPrimitive.content }.orEmpty(),
    )

    fun content(value: ApiSettings): String {
        require(value.validPort && value.validSecret)
        val api = buildJsonObject {
            fields.forEach { (key, field) -> put(key, field) }
            val bind = if (value.lan) "0.0.0.0" else loopback
            put("listen", "$bind:${value.port.toInt()}")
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
        val port = value.port.toInt()
        val next = when {
            address.startsWith("http://") && host in listOf("127.0.0.1", "[::1]", "localhost") -> "http://${if (value.lan) "127.0.0.1" else loopback}:$port"
            initial.lan && !value.lan -> return null
            address.endsWith(":${initial.port}") -> address.substringBeforeLast(':') + ":$port"
            else -> address // 反向代理对外使用独立的端口。
        }
        return ApiConnection(next, value.secret)
    }
}
