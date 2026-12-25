package com.fanjv.netproxy.feature.inbound.data

import com.fanjv.netproxy.core.module.HostCapabilities
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.module.ServiceRepository
import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.ConfigSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

data class InboundSnapshot(
    val backend: String,
    val partitions: Map<String, ConfigSnapshot>,
    val status: ServiceStatusSnapshot?,
    val native: Map<String, JsonObject> = partitions.filterKeys { it in setOf("ebpf", "tun") }.mapValues { (key, snapshot) ->
        inboundJson.parseToJsonElement(snapshot.content).jsonObject.objectAt(key)
    }
) {
    val rootPolicy: String get() = inboundJson.parseToJsonElement(partitions.getValue("root_policy").content).jsonObject.textAt("root_policy")
}

data class InboundApplyResult(val revision: String, val status: ServiceStatusSnapshot)
class InboundSwitchConfirmationRequired : IllegalStateException()

fun ServiceStatusSnapshot.mayBeRunning(): Boolean =
    state !in setOf("stopped", "failed") || pid != null
fun ServiceStatusSnapshot.requiresBackendSwitch(backend: String): Boolean =
    mayBeRunning() && activeBackend != backend

class InboundRepository(
    private val config: ConfigRepository,
    private val service: ServiceRepository,
    private val capabilities: HostCapabilities? = null,
) {
    private val tunOnly get() = capabilities?.tunOnly == true

    suspend fun load(): InboundSnapshot {
        val sections = when {
            tunOnly -> listOf("tun")
            capabilities?.appProxy == false -> listOf("backend", "ebpf", "tun")
            else -> listOf("backend", "root_policy", "ebpf", "tun")
        }
        val partitions = sections.associateWith {
            config.readSnapshot("inbound/$it")
        }
        val backend = if (tunOnly) "tun" else inboundJson.parseToJsonElement(partitions.getValue("backend").content)
            .jsonObject.textAt("backend")
        check(backend in setOf("ebpf", "tun"))
        val status = service.status()
        return withContext(Dispatchers.Default) {
            InboundSnapshot(backend, partitions, status).also { if ("root_policy" in sections) check(it.rootPolicy in setOf("default", "include", "exclude")) }
        }
    }

    suspend fun ruleSets(): List<String> {
        if (tunOnly) return emptyList()
        val main = inboundJson.parseToJsonElement(config.read("singbox/config.json")).jsonObject
        return (main.objectAt("route")["rule_set"] as? JsonArray).orEmpty()
            .flatMap { (it as? JsonObject)?.listAt("tag").orEmpty() }.filter(String::isNotEmpty).distinct()
    }

    suspend fun requiresSwitchConfirmation(target: String, content: String): Boolean {
        if (target !in setOf("inbound", "inbound/backend")) return false
        val backend = inboundJson.parseToJsonElement(content).jsonObject.textAt("backend")
        return service.status().requiresBackendSwitch(backend)
    }

    suspend fun apply(target: String, content: String, revision: String, confirmBackendSwitch: Boolean = false): InboundApplyResult {
        require(revision.isNotBlank())
        val before = service.status()
        val requested = if (target in setOf("inbound", "inbound/backend")) {
            inboundJson.parseToJsonElement(content).jsonObject.textAt("backend")
        } else null
        if (requested != null && before.requiresBackendSwitch(requested) && !confirmBackendSwitch) {
            throw InboundSwitchConfirmationRequired()
        }
        val result = config.apply(target, content, revision)
        val after = service.status()
        val expected = requested ?: before.configuredBackend
        val selectedPartition = target == "inbound/$expected" || target == "inbound/root_policy"
        if ((requested != null && after.configuredBackend != requested) ||
            ((requested != null || selectedPartition) && before.mayBeRunning() &&
                (after.state != "ready" || after.activeBackend != expected))
        ) {
            throw ModuleApiException("inbound.not_confirmed", "入站应用结果尚未确认，请重新加载")
        }
        return InboundApplyResult(result, after)
    }

    suspend fun status() = service.status()
    suspend fun restart() = service.action("restart")
    suspend fun diagnose() = config.ebpfStatus()
}
