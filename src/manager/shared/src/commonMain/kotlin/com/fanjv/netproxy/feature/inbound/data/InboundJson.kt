package com.fanjv.netproxy.feature.inbound.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

val inboundJson = Json { prettyPrint = true }
const val DEFAULT_TUN_IPV6 = "fdfe:dcba:9876::1/126"
val LOCAL_EBPF_DATA_PLANES = listOf("socket_assign", "cgroup")
val SHARED_EBPF_DATA_PLANES = listOf("socket_assign", "packet_rewrite")

fun JsonObject.objectAt(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())
fun JsonObject.textAt(key: String, default: String = ""): String =
    (this[key] as? JsonPrimitive)?.contentOrNull ?: default
fun JsonObject.flagAt(key: String, default: Boolean = false): Boolean =
    (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
fun JsonObject.ebpfDnsMode(): String = textAt("dns_mode").ifBlank { "respect_policy" }
fun JsonObject.ebpfDataPlane(): String = textAt("data_plane").ifEmpty { "socket_assign" }
fun JsonObject.tunDnsMode(): String = textAt("dns_mode").ifEmpty { "hijack" }
fun JsonObject.listAt(key: String): List<String> = when (val value = this[key]) {
    is JsonArray -> value.map { (it as JsonPrimitive).content }
    is JsonPrimitive -> listOfNotNull(value.contentOrNull).filter(String::isNotBlank)
    else -> emptyList()
}
fun JsonObject.withFields(vararg fields: Pair<String, JsonElement?>): JsonObject =
    JsonObject(toMutableMap().apply {
        fields.forEach { (key, value) -> if (value == null) remove(key) else put(key, value) }
    })

fun JsonObject.withPath(path: List<String>, value: JsonElement?): JsonObject {
    require(path.isNotEmpty())
    return if (path.size == 1) withFields(path.first() to value)
    else withFields(path.first() to objectAt(path.first()).withPath(path.drop(1), value))
}

fun JsonObject.withEbpfDataPlane(path: String, value: String): JsonObject {
    require(path in setOf("local", "shared"))
    require(value in if (path == "local") LOCAL_EBPF_DATA_PLANES else SHARED_EBPF_DATA_PLANES)
    val updated = withPath(listOf(path, "data_plane"), JsonPrimitive(value))
    return if (path == "local" && value == "socket_assign") updated.withPath(listOf(path, "cgroup_path"), null)
    else updated
}

fun stringArray(values: List<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

fun JsonObject.withTunIpv6(enabled: Boolean): JsonObject {
    val addresses = listAt("address")
    return withFields("address" to stringArray(
        if (enabled) {
            if (addresses.any { ':' in it }) addresses else addresses + DEFAULT_TUN_IPV6
        } else addresses.filterNot { ':' in it }
    ))
}

fun JsonObject.withFilter(includeKey: String, excludeKey: String, mode: String, values: List<String>): JsonObject {
    require(mode in setOf("all", "include", "exclude"))
    return withFields(
        includeKey to if (mode == "include") stringArray(values) else null,
        excludeKey to if (mode == "exclude") stringArray(values) else null
    )
}

fun JsonObject.filterMode(includeKey: String, excludeKey: String): String = when {
    listAt(includeKey).isNotEmpty() -> "include"
    listAt(excludeKey).isNotEmpty() -> "exclude"
    else -> "all"
}
