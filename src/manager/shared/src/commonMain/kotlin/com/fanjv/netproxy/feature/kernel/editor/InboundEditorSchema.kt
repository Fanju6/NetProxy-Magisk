package com.fanjv.netproxy.feature.kernel.editor

import com.fanjv.netproxy.core.module.HostCapabilities

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

fun editorSchema(root: JsonObject, documentId: String, capabilities: HostCapabilities? = null): JsonObject {
    if (documentId != "inbound" && !documentId.startsWith("inbound/")) return root
    val definitions = root.getValue("\$defs").jsonObject
    val variants = definitions.getValue("Inbound").jsonObject.getValue("oneOf") as JsonArray
    fun nativeReference(type: String): JsonObject {
        val index = variants.indexOfFirst {
            it.jsonObject["properties"]?.jsonObject?.get("type")?.jsonObject?.get("const") == JsonPrimitive(type)
        }
        check(index >= 0) { "内置 Schema 缺少 $type 入站" }
        val allowed = capabilities?.tunFields
        val native = if (type == "tun" && allowed != null) {
            val variant = variants[index].jsonObject
            val fields = variant.getValue("properties").jsonObject.filterKeys { it in allowed }
            JsonObject(variant + ("properties" to JsonObject(fields)))
        } else buildJsonObject { put("\$ref", "#/\$defs/Inbound/oneOf/$index") }
        return buildJsonObject {
            put("allOf", JsonArray(listOf(
                native,
                buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("tag", buildJsonObject { put("const", "netproxy-in") })
                        if (type == "tun") {
                            put("auto_route", buildJsonObject { put("const", true) })
                            if (capabilities?.tunAutoRedirect != false) put("auto_redirect", buildJsonObject { put("const", true) })
                        }
                    })
                    val required = buildList {
                        add("type")
                        add("tag")
                        if (type == "tun") {
                            add("auto_route")
                            add("address")
                            if (capabilities?.tunAutoRedirect != false) add("auto_redirect")
                        }
                    }
                    put("required", JsonArray(required.map(::JsonPrimitive)))
                }
            )))
        }
    }
    val properties = buildJsonObject {
        put("backend", buildJsonObject {
            put("type", "string")
            put("enum", JsonArray((capabilities?.inboundBackends ?: listOf("ebpf", "tun")).map(::JsonPrimitive)))
        })
        put("root_policy", buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(listOf("default", "include", "exclude").map(::JsonPrimitive)))
        })
        put("app", buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("enabled", buildJsonObject { put("type", "boolean") })
                put("mode", buildJsonObject {
                    put("type", "string")
                    put("enum", JsonArray(listOf("blacklist", "whitelist").map(::JsonPrimitive)))
                })
                for (field in listOf("proxy_apps", "bypass_apps")) put(field, buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject {
                        put("type", "string")
                        put("pattern", "^[0-9]+:[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$")
                    })
                })
            })
            put("required", JsonArray(listOf("enabled", "mode", "proxy_apps", "bypass_apps").map(::JsonPrimitive)))
            put("additionalProperties", false)
        })
        put("ebpf", nativeReference("ebpf"))
        put("tun", nativeReference("tun"))
    }
    val fields = when {
        documentId != "inbound" -> listOf(documentId.substringAfter('/'))
        capabilities?.tunOnly == true -> listOf("backend", "tun")
        capabilities?.appProxy == false -> listOf("backend", "ebpf", "tun")
        else -> properties.keys.toList()
    }
    require(fields.all { it in properties })
    return buildJsonObject {
        put("\$defs", definitions)
        put("type", "object")
        put("properties", JsonObject(properties.filterKeys { it in fields }))
        put("required", JsonArray(fields.map(::JsonPrimitive)))
        put("additionalProperties", false)
    }
}
