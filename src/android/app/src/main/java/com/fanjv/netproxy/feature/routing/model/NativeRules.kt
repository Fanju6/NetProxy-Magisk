package com.fanjv.netproxy.feature.routing.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal const val MAIN_CONFIG = "singbox/config.json"

internal enum class RuleTarget(val tag: String) {
    Proxy("Proxy"), Direct("direct"), Block("block"), Policy("route");

    companion object {
        fun from(tag: String) = entries.firstOrNull { it.tag == tag } ?: Policy
    }
}

internal enum class RuleDns {
    Follow, Proxy, Direct, Reject, Unchanged;

    fun resolve(outbound: String) = if (this != Follow) this else when (outbound) {
        "direct" -> Direct
        "block" -> Reject
        else -> Proxy
    }

    val serverTag get() = when (this) {
        Proxy -> "dns-proxy"
        Direct -> "dns-direct"
        else -> null
    }
}

internal enum class RuleField(val key: String) {
    DomainSuffix("domain_suffix"), Domain("domain"), DomainKeyword("domain_keyword"),
    DomainRegex("domain_regex"), IpCidr("ip_cidr"), Port("port"), PortRange("port_range"),
    PackageName("package_name");

    val isDomain get() = key.startsWith("domain")

    fun values(text: String): List<String> = text.lines().map(String::trim).filter(String::isNotEmpty).distinct()

    fun inputError(text: String): RuleInputError? {
        val values = values(text)
        return when {
            values.isEmpty() -> RuleInputError.Empty
            this == Port && values.any { it.toIntOrNull()?.let { port -> port in 1..65535 } != true } -> RuleInputError.Port
            this == PortRange && values.any { value ->
                val bounds = value.split(':')
                val start = bounds.getOrNull(0)?.toIntOrNull()
                val end = bounds.getOrNull(1)?.toIntOrNull()
                bounds.size != 2 || start == null || end == null || start !in 1..65535 || end !in start..65535
            } -> RuleInputError.PortRange
            this in setOf(Domain, DomainSuffix) && values.any { value ->
                value.any(Char::isWhitespace) || value.any { it in "/:@" }
            } -> RuleInputError.Domain
            this == PackageName && values.any { !packageName.matches(it) } -> RuleInputError.PackageName
            else -> null
        }
    }

    fun rule(text: String): JsonObject {
        require(inputError(text) == null)
        return JsonObject(mapOf(key to JsonArray(values(text).map {
            if (this == Port) JsonPrimitive(it.toInt()) else JsonPrimitive(it)
        })))
    }

    companion object {
        private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")
    }
}

internal enum class RuleInputError { Empty, Domain, Port, PortRange, PackageName }
internal data class SimpleRule(val field: RuleField, val values: List<String>)

internal fun JsonElement.simpleRule(): SimpleRule? {
    val rule = this as? JsonObject ?: return null
    val type = rule["type"]
    if (type != null && type != JsonPrimitive("default")) return null
    val field = RuleField.entries.singleOrNull { it.key in rule } ?: return null
    // 多条件、取反及其他原生选项必须交给 JSON 编辑器，不能简化后改变匹配语义。
    if (rule.keys.any { it != field.key && it != "type" }) return null
    val values = when (val value = rule[field.key]) {
        is JsonArray -> value
        is JsonPrimitive -> listOf(value)
        else -> return null
    }
    if (values.isEmpty()) return null
    val strings = values.map { value ->
        val primitive = value as? JsonPrimitive ?: return null
        if (field == RuleField.Port) {
            if (primitive.isString || primitive.intOrNull !in 1..65535) return null
        } else if (!primitive.isString || primitive.content.isBlank() || '\n' in primitive.content || '\r' in primitive.content) {
            return null
        }
        primitive.content
    }
    return SimpleRule(field, strings)
}

internal data class NativeRules(val root: JsonObject) {
    private val route = root.getValue("route") as JsonObject
    private val dns = root["dns"] as? JsonObject
    val rules = route["rules"] as? JsonArray ?: JsonArray(emptyList())
    private val queries = dns?.get("rules") as? JsonArray ?: JsonArray(emptyList())
    val automaticInsertion: Int? by lazy {
        val prefix = rules.takeWhile(::priorityRule)
        val rest = rules.drop(prefix.size)
        if (rest.any(::priorityRule)) return@lazy null
        val position = prefix.size + rest.takeWhile { it.policyRule() != null }.size
        position.takeIf { it == rules.size || rules[it].isSetRule() }
    }

    val editableIndices = rules.indices.filter { rules[it].policyRule() != null }

    fun earlierCatchAll(insertion: Int): Int? =
        rules.take(insertion).indexOfFirst { value ->
            val rule = value as? JsonObject ?: return@indexOfFirst false
            val action = (rule["action"] as? JsonPrimitive)?.content ?: "route"
            val modes = rule["clash_mode"].values()
            (rule["type"] == null || rule["type"] == JsonPrimitive("default")) &&
                action in setOf("route", "reject") &&
                rule.keys.all { it in setOf("type", "action", "outbound", "method", "no_drop", "clash_mode") } &&
                (modes.isEmpty() || modes.any { it !in globalModes })
        }.takeIf { it >= 0 }

    private fun dnsRule(rule: JsonObject, choice: RuleDns): JsonObject? {
        val (tag, match) = rule.policyRule() ?: return null
        val target = choice.resolve(tag)
        if (!match.field.isDomain || !hasDnsTarget(target)) return null
        val condition = JsonObject(mapOf(match.field.key to rule.getValue(match.field.key)))
        if (target == RuleDns.Reject) return JsonObject(condition + ("action" to JsonPrimitive("reject")))
        return JsonObject(condition + ("server" to JsonPrimitive(requireNotNull(target.serverTag))))
    }

    private fun hasDnsTarget(target: RuleDns): Boolean {
        if (dns == null) return false
        if (target == RuleDns.Reject) return true
        val server = target.serverTag ?: return false
        return (dns["servers"] as? JsonArray).orEmpty().any {
            (it as? JsonObject)?.get("tag") == JsonPrimitive(server)
        }
    }

    fun dnsOptions(index: Int?, outbound: String): List<RuleDns> {
        if (dns == null || (dnsInsertion == null && index?.let(::pairedIndex) == null)) return emptyList()
        val choices = RuleDns.entries.filter { hasDnsTarget(it.resolve(outbound)) }
        return if (choices.isEmpty()) emptyList() else choices + RuleDns.Unchanged
    }

    // 仅联动唯一、条件和目标均相同的简单规则，保留独立编写的 DNS 策略。
    fun pairedIndex(index: Int): Int? {
        val old = rules.getOrNull(index) as? JsonObject ?: return null
        val expected = dnsRule(old, RuleDns.Follow) ?: return null
        val match = old.policyRule()!!.second
        if (rules.count { it.matches(match) } != 1) return null
        return queries.indices.singleOrNull { queries[it].matches(match) }?.takeIf {
            val query = queries[it] as JsonObject
            query == expected || (query["action"] == JsonPrimitive("route") && JsonObject(query - "action") == expected)
        }
    }

    private fun JsonElement.matches(match: SimpleRule): Boolean {
        val rule = this as? JsonObject ?: return false
        return rule[match.field.key].values().any { (it as? JsonPrimitive)?.content in match.values } ||
            (rule["rules"] as? JsonArray).orEmpty().any { it.matches(match) }
    }

    fun canSetDns(index: Int?, rule: JsonObject, choice: RuleDns): Boolean {
        val (tag, match) = rule.policyRule() ?: return false
        if (!match.field.isDomain || !hasDnsTarget(choice.resolve(tag))) return false
        val paired = index?.let(::pairedIndex)
        if (paired == null && dnsInsertion == null) return false
        return rules.indices.none { it != index && rules[it].matches(match) } &&
            queries.indices.none { it != paired && queries[it].matches(match) }
    }

    // 无法识别自定义 DNS 的优先级时，不在其前面插入新规则。
    private val dnsInsertion: Int? by lazy {
        val prefix = queries.takeWhile(::priorityRule).size
        val position = prefix + queries.drop(prefix).takeWhile {
            it is JsonObject && JsonObject(it - setOf("server", "action")).simpleRule()?.field?.isDomain == true &&
                (it["action"] == null || it["action"] == JsonPrimitive("route") || it["action"] == JsonPrimitive("reject"))
        }.size
        position.takeIf { it == queries.size || queries[it].isSetRule() }
    }

    fun change(index: Int?, rule: JsonObject?, insertion: Int? = null, dnsChoice: RuleDns = RuleDns.Unchanged): NativeRules {
        val updated = rules.toMutableList()
        val position = index ?: requireNotNull(insertion ?: automaticInsertion)
        if (index != null) updated.removeAt(index)
        if (rule != null) {
            val old = index?.let { rules[it] as JsonObject }
            val replacement = if (old?.get("outbound") == JsonPrimitive("block") && rule["action"] == JsonPrimitive("reject"))
                JsonObject(rule - "action" + ("outbound" to JsonPrimitive("block"))) else rule
            updated.add(position, replacement)
        }
        val result = root.toMutableMap()
        result["route"] = JsonObject(route + ("rules" to JsonArray(updated)))
        if (dnsChoice != RuleDns.Unchanged) {
            val next = queries.toMutableList()
            val paired = index?.let(::pairedIndex)
            if (paired != null) next.removeAt(paired)
            if (rule != null && rule.policyRule()!!.second.field.isDomain) {
                require(canSetDns(index, rule, dnsChoice))
                val placement = paired ?: editableIndices.firstNotNullOfOrNull {
                    if (it >= position) pairedIndex(it) else null
                } ?: requireNotNull(dnsInsertion)
                next.add(placement, requireNotNull(dnsRule(rule, dnsChoice)))
            }
            result["dns"] = JsonObject(requireNotNull(dns) + ("rules" to JsonArray(next)))
        }
        return NativeRules(JsonObject(result))
    }

    fun content(): String = json.encodeToString(root)

    companion object {
        private val json = Json { prettyPrint = true; prettyPrintIndent = "  " }
        private val hijackDns = JsonPrimitive("hijack-dns")
        private val protectedActions = setOf(JsonPrimitive("sniff"), hijackDns, JsonPrimitive("bypass"))
        private val globalModes = setOf(JsonPrimitive("Direct"), JsonPrimitive("Proxy"))
        private fun priorityRule(value: JsonElement): Boolean {
            val rule = value as? JsonObject ?: return false
            return rule["action"] in protectedActions ||
                rule["clash_mode"].values().any { it in globalModes }
        }

        private fun JsonElement.isSetRule() = this is JsonObject && "rule_set" in this &&
            keys.all { it in setOf("type", "action", "outbound", "server", "rule_set") ||
                (it == "no_drop" && this["action"] == JsonPrimitive("reject")) }

        private fun JsonElement?.values(): List<JsonElement> = when (this) {
            null -> emptyList()
            is JsonArray -> this
            else -> listOf(this)
        }

        fun parse(content: String): NativeRules {
            val root = json.parseToJsonElement(content) as? JsonObject ?: error("Invalid config")
            for (key in listOf("route", "dns")) {
                if (key == "dns" && key !in root) continue
                val section = root[key] as? JsonObject ?: error("Invalid $key")
                require(section["rules"] == null || section["rules"] is JsonArray)
            }
            return NativeRules(root)
        }
    }
}

internal fun JsonElement.policyRule(): Pair<String, SimpleRule>? {
    val rule = this as? JsonObject ?: return null
    val action = rule["action"]
    val tag = when {
        action == JsonPrimitive("reject") && "outbound" !in rule -> "block"
        action == null || action == JsonPrimitive("route") ->
            (rule["outbound"] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content ?: return null
        else -> return null
    }
    val match = JsonObject(rule - setOf("action", "outbound")).simpleRule() ?: return null
    return tag to match
}

internal fun RuleField.policyRule(text: String, outbound: String): JsonObject =
    JsonObject(rule(text) + if (outbound == "block") ("action" to JsonPrimitive("reject"))
        else ("outbound" to JsonPrimitive(outbound)))
