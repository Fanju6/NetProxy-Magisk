package com.fanjv.netproxy.feature.proxy.data

import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.parsePolicySection
import com.fanjv.netproxy.core.config.policyGroupTypes
import com.fanjv.netproxy.core.config.text
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class PolicySnapshot(
    val groups: List<PolicyGroup>,
    val live: Boolean,
    @SerialName("core_started_at_millis") val coreIdentity: Long,
    @SerialName("config_revision") val configRevision: String = "",
    @SerialName("can_select_offline") val canSelectOffline: Boolean = false,
)

@Serializable
data class PolicyGroup(
    val tag: String,
    val type: String,
    val selectable: Boolean,
    val items: List<PolicyMember>,
    val selected: String = "",
    @SerialName("configured_default") val configuredDefault: String = "",
    @SerialName("unavailable_providers") val unavailableProviders: List<String> = emptyList()
)

@Serializable
data class PolicyMember(
    val tag: String,
    val type: String,
    @SerialName("url_test_delay") val delay: Int = 0,
    @SerialName("url_test_time") val delayTime: Long = 0,
    @Transient val runtimeAvailable: Boolean = false,
    @SerialName("display_name") val name: String = "",
) {
    val supportsDelay: Boolean get() = type != "block"
}

fun PolicySnapshot.withRuntime(
    runtime: PolicySnapshot?,
    displayDelay: (String, PolicyMember) -> Int = { _, member -> member.delay.coerceAtLeast(0) },
): PolicySnapshot {
    if (runtime == null || !runtime.live || runtime.coreIdentity <= 0) return this
    val liveGroups = runtime.groups.associateBy { it.tag }
    return copy(
        live = true,
        canSelectOffline = false,
        coreIdentity = runtime.coreIdentity,
        groups = groups.map { configured ->
            val live = liveGroups[configured.tag]?.takeIf { it.type.equals(configured.type, ignoreCase = true) }
                ?: return@map configured
            // 顺序一致时直接按位置配对，只有成员增删或乱序才需要索引。
            val members by lazy(LazyThreadSafetyMode.NONE) { live.items.associateBy { it.tag } }
            var selected = ""
            val items = configured.items.mapIndexed { index, member ->
                val active = live.items.getOrNull(index)?.takeIf { it.tag == member.tag } ?: members[member.tag]
                if (active != null && active.tag == live.selected) selected = active.tag
                member.copy(
                    delay = if (active != null && active.supportsDelay) displayDelay(configured.tag, active) else 0,
                    runtimeAvailable = active != null,
                )
            }
            configured.copy(
                selectable = live.selectable,
                selected = selected,
                items = items,
            )
        },
    )
}

class PolicyRepository(
    private val client: NetProxyApiClient,
    private val config: ConfigRepository = ConfigRepository(client),
) {
    suspend fun openEditor(tag: String?): PolicyGroupDocument = groupDocument(tag, null)

    private suspend fun catalogGroups() = client.read<List<CatalogGroupSummary>>("/catalog/groups")

    private suspend fun groupDocument(tag: String?, resources: List<CatalogGroupSummary>?): PolicyGroupDocument = coroutineScope {
        // 候选项只供展示；写入仍使用出站分区的 revision，由模块校验最新引用。
        val catalog = async { resources ?: catalogGroups() }
        val endpoints = async { parsePolicySection(config.read("singbox/endpoints"), "endpoints") }
        val nativeProviders = async {
            parsePolicySection(config.read("singbox/providers"), "providers").map { it.text("tag") }
        }
        val snapshot = config.readSnapshot("singbox/outbounds")
        val outbounds = parsePolicySection(snapshot.content, "outbounds")
        val endpointItems = endpoints.await()
        PolicyGroupDocument(
            outbounds, snapshot.revision, tag,
            (outbounds + endpointItems).map { it.text("tag") }.filter(String::isNotBlank).distinct(),
            (nativeProviders.await() + catalog.await().filter { it.nodeCount > 0 }.map { it.runtimeTag })
                .filter(String::isNotBlank).distinct(),
            endpoints = endpointItems,
        )
    }

    suspend fun saveGroup(document: PolicyGroupDocument, draft: PolicyGroupDraft) {
        config.apply("singbox/outbounds", document.updated(draft), document.revision)
    }

    suspend fun createSubscriptionGroups(suffix: String): Int {
        val resources = catalogGroups()
        val providers = resources.filter { it.type == "subscription" && it.nodeCount > 0 }
            .map { it.runtimeTag }.filter(String::isNotBlank).distinct()
        if (providers.isEmpty()) return 0

        val document = groupDocument(null, resources)
        val dedicatedProviders = document.outbounds.map(PolicyGroupDraft::from).mapNotNull {
            if (it.type == "selector" && !it.useAll && it.outbounds.isEmpty()) it.providers.singleOrNull() else null
        }.toSet()
        val providerTags = (document.providerChoices + resources.map { it.runtimeTag }).filter(String::isNotBlank).toSet()
        val reserved = (document.memberTags + providerTags + "Compatible").toMutableSet()
        val additions = providers.filterNot(dedicatedProviders::contains).map { provider ->
            val base = "$provider ($suffix)"
            var tag = base
            var number = 2
            while (tag in reserved) tag = "$base (${number++})"
            reserved.add(tag)
            buildJsonObject {
                put("type", "selector")
                put("tag", tag)
                put("providers", JsonArray(listOf(JsonPrimitive(provider))))
            }
        }
        if (additions.isNotEmpty()) writeOutbounds(document.outbounds + additions, document.revision)
        return additions.size
    }

    suspend fun deleteGroup(tag: String, type: String) {
        val snapshot = config.readSnapshot("singbox/outbounds")
        val outbounds = parsePolicySection(snapshot.content, "outbounds")
        val group = outbounds.singleOrNull { it.text("tag") == tag } ?: return
        require(group.text("type") == type && type in policyGroupTypes)
        writeOutbounds(outbounds.filterNot { it === group }, snapshot.revision)
    }

    private suspend fun writeOutbounds(outbounds: List<JsonObject>, revision: String) {
        val content = buildJsonObject { put("outbounds", JsonArray(outbounds)) }
        config.apply("singbox/outbounds", content.toString(), revision)
    }
    suspend fun snapshot(): PolicySnapshot = client.read<PolicySnapshot>("/policy-groups", mapOf("source" to "config"))
        .also { check(!it.live && it.coreIdentity == 0L) }

    suspend fun runtimeSnapshot(): PolicySnapshot = client.read("/policy-groups")

    // 运行帧只提供状态；停服帧由模块直接读取持久配置，包含完整成员。
    fun changes() = client.observe(setOf("groups")).map { result ->
        result.mapCatching { it.getValue("groups").decode<PolicySnapshot>() }
    }

    suspend fun select(identity: Long, group: String, member: String): PolicySnapshot =
        client.json.decodeFromJsonElement(PolicySnapshot.serializer(),
            client.post("/policy-groups/select", buildJsonObject {
                put("core_started_at_millis", identity)
                put("group_tag", group)
                put("member_tag", member)
            }).data)

    suspend fun delay(identity: Long, group: String) {
        client.post("/policy-groups/delay", buildJsonObject {
            put("core_started_at_millis", identity)
            put("group_tag", group)
        })
    }
}
