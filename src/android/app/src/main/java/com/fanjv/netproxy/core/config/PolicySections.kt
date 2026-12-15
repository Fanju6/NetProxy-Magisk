package com.fanjv.netproxy.core.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

internal val policyGroupTypes = setOf("selector", "urltest", "loadbalance")

internal fun parsePolicySection(content: String, key: String): List<JsonObject> =
    when (val value = Json.parseToJsonElement(content).jsonObject[key]) {
        null, JsonNull -> emptyList()
        else -> value.jsonArray.map(JsonElement::jsonObject)
    }

internal fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
