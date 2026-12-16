package com.fanjv.netproxy.feature.proxy.data

import com.fanjv.netproxy.core.config.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal const val AUTO_POLICY_TAG = "Auto"

internal data class PolicyGroupDraft(
    val tag: String = "",
    val type: String = "selector",
    val outbounds: List<String> = emptyList(),
    val providers: List<String> = emptyList(),
    val useAll: Boolean = false,
    val defaultMember: String = "",
    val include: String = "",
    val exclude: String = "",
    val testUrl: String = "",
    val testInterval: String = "",
    val addAuto: Boolean = false,
) {
    val hasMembers: Boolean get() = outbounds.isNotEmpty() || providers.isNotEmpty() || useAll || addAuto

    fun withDefault(member: String, current: Set<String>): PolicyGroupDraft {
        val add = member.isNotEmpty() && member != defaultMember && member !in current
        return copy(defaultMember = member, outbounds = if (add) outbounds + member else outbounds)
    }

    companion object {
        fun from(group: JsonObject) = PolicyGroupDraft(
            tag = group.text("tag"),
            type = group.text("type"),
            outbounds = group.names("outbounds"),
            providers = group.names("providers"),
            useAll = (group["use_all_providers"] as? JsonPrimitive)?.booleanOrNull == true,
            defaultMember = group.text("default"),
            include = group.text("include"),
            exclude = group.text("exclude"),
            testUrl = group.text("url"),
            testInterval = group.text("interval"),
        )
    }
}

internal data class PolicyGroupDocument(
    val outbounds: List<JsonObject>,
    val revision: String,
    val originalTag: String?,
    val memberTags: List<String>,
    val providerChoices: List<String>,
    val endpoints: List<JsonObject> = emptyList(),
) {
    private val index = originalTag?.let { tag ->
        outbounds.indexOfFirst { it.text("tag") == tag }.also { require(it >= 0) }
    }
    private val original = index?.let(outbounds::get)
    val initial = original?.let(PolicyGroupDraft::from) ?: PolicyGroupDraft()
    val typeChoices = when (initial.type) {
        "selector", "urltest" -> listOf("selector", "urltest")
        "loadbalance" -> listOf("selector", "urltest", "loadbalance")
        else -> emptyList()
    }
    val canAddAuto: Boolean get() = originalTag == "Proxy" && initial.type == "selector" &&
        (initial.outbounds.isNotEmpty() || initial.defaultMember.isNotBlank()) &&
        AUTO_POLICY_TAG !in memberTags && AUTO_POLICY_TAG !in initial.outbounds &&
        outbounds.any { it.text("tag") == "block" && it.text("type") == "block" }

    // 从当前组反向查找所有依赖它的出站；引用其中任意一个都会成环。
    private val dependents by lazy {
        buildMap<String, MutableList<String>> {
            for (item in outbounds + endpoints) {
                val owner = item.text("tag")
                for (target in item.names("outbounds") + item.names("detour")) {
                    getOrPut(target) { mutableListOf() }.add(owner)
                }
            }
        }
    }

    fun blockedMembers(tag: String): Set<String> = buildSet {
        val pending = ArrayDeque<String>()
        pending.add(tag)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (add(current)) pending.addAll(dependents[current].orEmpty())
        }
    }

    // 快照中只有动态成员可以补充草稿，不能把已移除的显式出站带回来。
    fun currentMembers(draft: PolicyGroupDraft, groups: List<PolicyGroup>): Set<String> = buildSet {
        addAll(draft.outbounds)
        if (draft.addAuto) add(AUTO_POLICY_TAG)
        if (draft.useAll == initial.useAll && (draft.useAll || draft.providers == initial.providers) &&
            draft.include == initial.include && draft.exclude == initial.exclude) {
            groups.find { it.tag == originalTag }?.items?.forEach {
                if (it.tag !in initial.outbounds) add(it.tag)
            }
        }
    }

    fun updated(draft: PolicyGroupDraft): String {
        val tag = originalTag ?: draft.tag.trim()
        require(tag.isNotBlank() && draft.hasMembers && draft.outbounds.none(blockedMembers(tag)::contains))
        require(draft.type in typeChoices)
        require(originalTag == null || draft.tag == originalTag)
        require(index != null || tag !in memberTags)
        require(!draft.addAuto || (draft.type == "selector" && canAddAuto))
        val fields = original.orEmpty().toMutableMap()
        fields["tag"] = JsonPrimitive(tag)
        fields["type"] = JsonPrimitive(draft.type)
        if (draft.type != initial.type) {
            // Remove only options known to be incompatible with the target core type.
            when (draft.type) {
                "selector" -> listOf("url", "interval", "idle_timeout", "tolerance", "fallback", "ttl", "strategy")
                "urltest" -> listOf("default", "ttl", "strategy")
                else -> emptyList()
            }.forEach(fields::remove)
        }
        fun updateText(key: String, value: String, previous: String) {
            if (value != previous) {
                if (value.isBlank()) fields.remove(key) else fields[key] = JsonPrimitive(value)
            }
        }
        fun updateNames(key: String, value: List<String>, previous: List<String>) {
            if (value != previous) {
                if (value.isEmpty()) fields.remove(key) else fields[key] = JsonArray(value.map(::JsonPrimitive))
            }
        }
        val members = if (draft.addAuto) (draft.outbounds + AUTO_POLICY_TAG).distinct() else draft.outbounds
        updateNames("outbounds", members, initial.outbounds)
        updateNames("providers", draft.providers, initial.providers)
        if (draft.useAll != initial.useAll) {
            if (draft.useAll) fields["use_all_providers"] = JsonPrimitive(true) else fields.remove("use_all_providers")
        }
        if (draft.type == "selector") updateText("default", draft.defaultMember, initial.defaultMember)
        if (draft.type == "urltest") {
            updateText("url", draft.testUrl, initial.testUrl)
            updateText("interval", draft.testInterval, initial.testInterval)
        }
        updateText("include", draft.include, initial.include)
        updateText("exclude", draft.exclude, initial.exclude)
        val updated = outbounds.toMutableList()
        if (index == null) updated.add(JsonObject(fields)) else updated[index] = JsonObject(fields)
        if (draft.addAuto) updated.add(JsonObject(mapOf(
            "type" to JsonPrimitive("urltest"),
            "tag" to JsonPrimitive(AUTO_POLICY_TAG),
            "outbounds" to JsonArray(listOf(JsonPrimitive("block"))),
            "use_all_providers" to JsonPrimitive(true),
        )))
        return JsonObject(mapOf("outbounds" to JsonArray(updated))).toString()
    }
}

private fun JsonObject.names(key: String): List<String> = when (val field = get(key)) {
    is JsonArray -> field.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    is JsonPrimitive -> listOfNotNull(field.contentOrNull)
    else -> emptyList()
}
