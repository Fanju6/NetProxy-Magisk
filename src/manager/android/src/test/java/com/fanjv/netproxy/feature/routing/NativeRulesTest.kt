package com.fanjv.netproxy.feature.routing

import com.fanjv.netproxy.feature.routing.model.NativeRules
import com.fanjv.netproxy.feature.routing.model.RuleDns
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.RuleInputError
import com.fanjv.netproxy.feature.routing.model.SimpleRule
import com.fanjv.netproxy.feature.routing.model.policyRule
import com.fanjv.netproxy.feature.routing.model.simpleRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class NativeRulesTest {
    @Test fun desktopProcessRulesKeepPathsAndDoNotAddDnsRules() {
        val doc = NativeRules.parse(File("../../defaults/config/singbox/config.json").readText())
        for ((field, value) in listOf(RuleField.ProcessName to "firefox.exe",
            RuleField.ProcessPath to """C:\Program Files\Example\app.exe""",
            RuleField.ProcessPath to "/usr/bin/firefox")) {
            val rule = field.policyRule(value, "direct")
            val added = doc.change(null, rule)
            val index = checkNotNull(doc.automaticInsertion)
            assertEquals(rule, added.rules[index])
            assertNull(added.pairedIndex(index))
            assertEquals(doc, added.change(index, null))
        }
    }

    @Test fun factoryPriorityAndNativeDomainPairRoundTrip() {
        val doc = NativeRules.parse(File("../../defaults/config/singbox/config.json").readText())
        assertEquals(4, doc.automaticInsertion)
        val rule = RuleField.DomainSuffix.policyRule("example.org", "direct")
        val added = doc.change(null, rule, dnsChoice = RuleDns.Follow)
        assertEquals(2, added.pairedIndex(4))
        assertEquals("direct", added.rules[4].policyRule()?.first)
        assertEquals(doc, added.change(4, null, dnsChoice = RuleDns.Follow))
        val duplicate = added.change(null, rule)
        assertNull(duplicate.pairedIndex(4))
        assertFalse(duplicate.canSetDns(4, rule, RuleDns.Follow))
        val updated = added.change(4, RuleField.Domain.policyRule("other.test", "block"), dnsChoice = RuleDns.Follow)
        assertEquals(2, updated.pairedIndex(4))
        assertEquals(doc, updated.change(4, null, dnsChoice = RuleDns.Follow))
        val cidr = updated.change(4, RuleField.IpCidr.policyRule("192.0.2.0/24", "Proxy"), dnsChoice = RuleDns.Follow)
        assertEquals(doc.root["dns"], cidr.root["dns"])
    }

    @Test fun customDnsAndConflictingDomainsRemainIndependent() {
        val rule = RuleField.Domain.policyRule("example.org", "AI")
        for (query in listOf(
            """{"domain":"example.org","server":"dns-direct"}""",
            """{"type":"logical","mode":"and","rules":[{"domain":"example.org"}],"server":"dns-proxy"}""",
            """{"action":"evaluate","server":"dns-proxy"}""",
        )) {
            val doc = NativeRules.parse("""{"route":{"rules":[]},"dns":{"servers":[{"tag":"dns-proxy"}],"rules":[$query]}}""")
            assertFalse(doc.canSetDns(null, rule, RuleDns.Follow))
            val edited = doc.change(null, rule)
            assertNull(edited.pairedIndex(0))
            assertEquals(doc.root["dns"], edited.root["dns"])
        }
    }

    @Test fun explicitDnsChoicesWriteNativeRulesIndependentlyOfRoute() {
        val doc = NativeRules.parse(defaultRoute)
        val route = RuleField.Domain.policyRule("test.example", "AI")
        for ((choice, action) in listOf(
            RuleDns.Follow to """"server":"dns-proxy"""",
            RuleDns.Proxy to """"server":"dns-proxy"""",
            RuleDns.Direct to """"server":"dns-direct"""",
            RuleDns.Reject to """"action":"reject"""",
        )) {
            val next = doc.change(null, route, dnsChoice = choice)
            assertEquals("AI", next.rules.last().policyRule()?.first)
            assertEquals(
                Json.parseToJsonElement("""[{"domain":["test.example"],$action}]"""),
                (next.root["dns"] as kotlinx.serialization.json.JsonObject)["rules"],
            )
        }
        assertEquals(doc.root["dns"], doc.change(null, route).root["dns"])
    }

    @Test fun unrecognizedDnsTargetsAndUnsafePlacementAreNotOffered() {
        val partial = NativeRules.parse("""{"route":{},"dns":{"servers":[{"tag":"dns-direct"}]}}""")
        assertEquals(listOf(RuleDns.Direct, RuleDns.Reject, RuleDns.Unchanged), partial.dnsOptions(null, "AI"))
        val custom = NativeRules.parse("""{"route":{},"dns":{"rules":[{"action":"evaluate","server":"custom"}]}}""")
        assertTrue(custom.dnsOptions(null, "direct").isEmpty())
        assertTrue(NativeRules.parse("""{"route":{}}""").dnsOptions(null, "direct").isEmpty())
    }

    @Test fun customRouteNeedsPositionAndPreservesAdvancedRules() {
        val doc = NativeRules.parse("""{"other":1,"route":{"rules":[{"domain":"a","port":443,"outbound":"AI"},{"outbound":"direct"}]}}""")
        assertNull(doc.automaticInsertion)
        assertEquals(1, doc.earlierCatchAll(2))
        val rule = RuleField.Port.policyRule("443", "AI")
        assertThrows(IllegalArgumentException::class.java) { doc.change(null, rule) }
        val edited = doc.change(null, rule, 1)
        assertEquals(listOf(1), edited.editableIndices)
        assertEquals(doc, edited.change(1, null))
    }

    @Test fun simpleRulesAcceptScalarAndArrayWithoutFlatteningAdvancedConditions() {
        for (source in listOf("""{"domain":"example.com"}""", """{"type":"default","domain":["example.com"]}""")) {
            assertEquals(listOf("example.com"), Json.parseToJsonElement(source).simpleRule()!!.values)
        }
        assertEquals(RuleField.Port, Json.parseToJsonElement("""{"port":443}""").simpleRule()!!.field)
        for (source in listOf(
            """{"domain":"example.com","port":443}""",
            """{"domain":"example.com","invert":true}""",
            """{"domain":"example.com","domain_match_strategy":"prefer_ip"}""",
            """{"type":"logical","mode":"or","rules":[{"domain":"example.com"}]}""",
            """{"port":"443"}""", """{"domain":[]}""", """{"domain":[null]}""", "{}",
            """{"domain_regex":"first\nsecond"}""",
        )) assertNull(source, Json.parseToJsonElement(source).simpleRule())
    }

    @Test fun inputIsLineBasedAndPortsAreJsonNumbers() {
        val regex = "^a{1,3}\\.example$\n^b\\.example$"
        assertEquals(listOf("^a{1,3}\\.example$", "^b\\.example$"), RuleField.DomainRegex.values(regex))
        assertEquals(listOf("example.com", "second.example"), RuleField.DomainSuffix.values(" example.com\r\n\nsecond.example\nexample.com "))
        assertEquals(JsonArray(listOf(JsonPrimitive(443), JsonPrimitive(8443))), RuleField.Port.rule("443\n8443")["port"])
    }

    @Test fun ipAndPackageRulesRoundTripWithoutChangingTheirMatchFields() {
        for ((field, input) in listOf(
            RuleField.IpCidr to "192.168.10.0/24\n2001:db8::/32",
            RuleField.PackageName to "com.android.chrome\nandroid\ncom.example.app_2",
        )) {
            assertNull(field.inputError(input))
            val rule = field.rule(input)
            assertEquals(setOf(field.key), rule.keys)
            assertEquals(SimpleRule(field, input.lines()), rule.simpleRule())
            val document = NativeRules.parse("""{"route":{"rules":[]}}""")
                .change(null, field.policyRule(input, "direct"))
            assertEquals(document, NativeRules.parse(document.content()))
        }
        for (input in listOf("0:com.android.chrome", "com.example app", "https://example.com", "com..example", "com.2example", ".com.example")) {
            assertEquals(RuleInputError.PackageName, RuleField.PackageName.inputError(input))
        }
        assertEquals(RuleInputError.Empty, RuleField.PackageName.inputError(""))
        assertThrows(IllegalArgumentException::class.java) { RuleField.PackageName.rule("0:com.android.chrome") }
    }

    @Test fun invalidInputCannotBecomeAnUnconditionalRule() {
        assertEquals(RuleInputError.Empty, RuleField.DomainSuffix.inputError("\n "))
        assertEquals(RuleInputError.Domain, RuleField.Domain.inputError("https://example.com/path"))
        assertEquals(RuleInputError.Port, RuleField.Port.inputError("0\n443"))
        assertEquals(RuleInputError.Port, RuleField.Port.inputError("65536"))
        for (input in listOf("9000:8000", "1:65536", "8000-9000", "1:2:3", ":443")) {
            assertEquals(RuleInputError.PortRange, RuleField.PortRange.inputError(input))
        }
        assertNull(RuleField.PortRange.inputError("1:65535"))
        assertThrows(IllegalArgumentException::class.java) { RuleField.Domain.rule("") }
        for (source in listOf("{}", "null", "[]", """{"version":1,"rules":null}""", """{"version":99,"rules":[]}""")) {
            assertTrue(runCatching { NativeRules.parse(source) }.isFailure)
        }
    }
}

internal val defaultRoute = """
    {"outbounds":[{"type":"selector","tag":"AI"},{"type":"urltest","tag":"Auto"}],
    "dns":{"servers":[{"tag":"dns-direct"},{"tag":"dns-proxy"}],"rules":[]},
    "route":{"rules":[{"domain_suffix":"example.com","outbound":"direct"}]}}
""".trimIndent()
