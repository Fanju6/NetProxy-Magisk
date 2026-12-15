package com.fanjv.netproxy.feature.settings.data

import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.feature.settings.model.ModuleAutoStartConfig
import com.fanjv.netproxy.feature.settings.model.ModuleWifiConfig
import com.fanjv.netproxy.feature.settings.model.WifiPolicySettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

private val moduleJson = Json {
    encodeDefaults = true
    explicitNulls = false
}

internal suspend fun ConfigRepository.readWifi(): ModuleWifiConfig = readSnapshot("module/wifi").let {
    val content = moduleJson.parseToJsonElement(it.content).jsonObject
    (content["wifi"] as? JsonObject)?.let { wifi ->
        wifi.requireBoolean("enabled")
        wifi.requireBoolean("proxy_on_non_wifi")
    }
    moduleJson.decodeFromJsonElement<ModuleWifiConfig>(content).copy(revision = it.revision)
}

internal suspend fun ConfigRepository.readAutoStart(): ModuleAutoStartConfig = readSnapshot("module/auto_start").let {
    val content = moduleJson.parseToJsonElement(it.content).jsonObject
    content.requireBoolean("auto_start")
    moduleJson.decodeFromJsonElement<ModuleAutoStartConfig>(content).copy(revision = it.revision)
}

private fun JsonObject.requireBoolean(key: String) {
    val value = get(key) ?: return
    // kotlinx.serialization 也接受引号布尔值，必须在类型解码前拒绝它们。
    require(value is JsonPrimitive && !value.isString && value.booleanOrNull != null) {
        "$key 必须为 JSON 布尔值"
    }
}

internal suspend fun ConfigRepository.applyWifi(wifi: WifiPolicySettings, revision: String): String =
    apply("module/wifi", moduleJson.encodeToString(ModuleWifiConfig(wifi)), revision)

internal suspend fun ConfigRepository.applyAutoStart(enabled: Boolean, revision: String): String =
    apply("module/auto_start", moduleJson.encodeToString(ModuleAutoStartConfig(enabled)), revision)
