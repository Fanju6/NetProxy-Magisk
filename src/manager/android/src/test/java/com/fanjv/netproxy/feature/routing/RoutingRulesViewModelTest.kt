package com.fanjv.netproxy.feature.routing

import com.fanjv.netproxy.core.api.*

import com.fanjv.netproxy.feature.apps.data.AppPackageRepository
import com.fanjv.netproxy.feature.routing.model.NativeRules
import com.fanjv.netproxy.feature.routing.model.RuleDns
import com.fanjv.netproxy.feature.routing.model.RuleTarget
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.policyRule
import com.fanjv.netproxy.feature.routing.presentation.RuleIdentity
import com.fanjv.netproxy.feature.routing.presentation.RuleSection
import com.fanjv.netproxy.feature.routing.presentation.RoutingRulesState
import com.fanjv.netproxy.feature.routing.presentation.RoutingRulesViewModel
import com.fanjv.netproxy.feature.routing.presentation.groupedRules
import com.fanjv.netproxy.core.config.ConfigRepository
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoutingRulesViewModelTest {
    @get:Rule val folder = TemporaryFolder()

    private class Transport : TestApiTransport() {
        var revision = "read-revision"
        var applyError: ModuleApiException? = null
        var readError: Exception? = null
        val contents = mutableMapOf<String, String>()
        val revisions = mutableMapOf<String, String>()
        val readErrors = mutableMapOf<String, Exception>()
        var gate: CountDownLatch? = null
        var readGate: CompletableDeferred<Unit>? = null
        var appsSnapshot = """{"users":[]}"""
        val entered = CompletableDeferred<Unit>()
        val calls = mutableListOf<ApiTestRequest>()

        override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
            calls += request
            if (request.path == "/apps") return apiSuccess(appsSnapshot)
            val data = when (request.method) {
                "GET" -> {
                    readGate?.await()
                    (readErrors[request.target] ?: readError)?.let { throw it }
                    val saved = contents[request.target] ?: defaultRoute
                    JsonObject(mapOf("content" to JsonPrimitive(saved),
                        "revision" to JsonPrimitive(revisions[request.target] ?: revision)))
                }
                "PUT" -> {
                    gate?.let { entered.complete(Unit); check(it.await(5, TimeUnit.SECONDS)) }
                    applyError?.let { throw it }
                    val target = request.target
                    assertEquals(revisions[target] ?: revision, request.text("revision"))
                    contents[target] = request.text("content")
                    revisions[target] = "saved-revision"
                    JsonObject(mapOf("revision" to JsonPrimitive("saved-revision")))
                }
                else -> error("Unexpected command")
            }
            return apiSuccess(data.toString())
        }
    }

    private fun model(scope: CoroutineScope, transport: Transport): RoutingRulesViewModel {
        val client = NetProxyApiClient(transport = transport)
        return RoutingRulesViewModel(ConfigRepository(client), AppPackageRepository(client), scope)
    }


    private suspend fun RoutingRulesViewModel.loaded(): RoutingRulesState = withTimeout(5_000) {
        state.first { !it.isLoading && (it.file.document != null || it.file.requiresReload) }
    }

    private suspend fun RoutingRulesViewModel.saved(): RoutingRulesState = withTimeout(5_000) {
        state.first { !it.isSaving }
    }

    @Test fun oneSnapshotAndOneRevisionForBothSections() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        assertEquals(1, vm.loaded().groupedRules().getValue(RuleSection.Address).size)
        vm.add()
        vm.updateDraft(RuleField.Domain, "example.org")
        vm.save()
        val doc = vm.saved().file.document!!
        assertEquals(0, doc.pairedIndex(1))
        assertEquals(listOf("GET", "PUT"), transport.calls.map { it.method })
        assertTrue(transport.calls.all { it.target == "singbox/config.json" })
        vm.requestDelete(RuleIdentity(RuleTarget.Proxy, 1))
        vm.delete()
        assertEquals(NativeRules.parse(defaultRoute), vm.saved().file.document)
    }

    @Test fun ruleSheetDoesNotOpenAReusedIndexAfterRevisionChanges() = runBlocking {
        val identity = RuleIdentity(RuleTarget.Direct, 0)
        val transport = Transport().apply {
            contents["singbox/config.json"] = """{"route":{"rules":[{"domain":"new.example","outbound":"direct"}]}}"""
            revisions["singbox/config.json"] = "new-revision"
        }
        val vm = model(this, transport)
        vm.openEditor(identity, "old-revision")
        val state = vm.loaded()
        assertNull(state.draft)
        assertEquals("new-revision", state.file.revision)
        vm.save()
        assertFalse(transport.calls.any { it.mutation })
    }

    @Test fun ruleSheetSavesMatchingRevisionAndCanOpenAnotherDraft() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        val identity = RuleIdentity(RuleTarget.Direct, 0)
        vm.openEditor(identity, transport.revision)
        val opened = withTimeout(5_000) { vm.state.first { it.draft != null } }
        assertEquals(identity.index, opened.draft?.index)
        assertEquals(identity.target, opened.draft?.target)
        vm.updateDraft(RuleField.DomainSuffix, "saved.example")
        vm.save()
        assertEquals(false, vm.saved().editor?.visible)
        assertEquals("saved.example", NativeRules.parse(transport.contents.getValue("singbox/config.json"))
            .rules.first().policyRule()?.second?.values?.single())
        vm.dismiss()
        vm.openEditor(identity, "saved-revision")
        val reopened = withTimeout(5_000) { vm.state.first { it.draft != null } }
        assertEquals("saved.example", reopened.draft?.text)
        assertEquals(1, transport.calls.count { it.mutation })
    }

    @Test fun editingTargetReplacesRuleInPlaceAndUpdatesFollowingDns() = runBlocking {
        val target = "singbox/config.json"
        val initial = """{"outbounds":[{"type":"selector","tag":"AI"}],
            "route":{"rules":[{"action":"sniff"},{"domain":"test.example","outbound":"direct"},{"ip_is_private":true,"outbound":"direct"}]},
            "dns":{"servers":[{"tag":"dns-proxy"},{"tag":"dns-direct"}],"rules":[{"domain":"test.example","server":"dns-direct"}]}}"""
        val transport = Transport().apply { contents[target] = initial }
        val vm = model(this, transport)
        val original = RuleIdentity(RuleTarget.Direct, 1)
        vm.openEditor(original, transport.revision)
        withTimeout(5_000) { vm.state.first { it.draft != null } }
        vm.selectTarget(RuleTarget.Policy)
        assertEquals(original, vm.state.value.editor?.identity)
        assertFalse(vm.state.value.canSave(vm.state.value.draft!!))
        vm.selectPolicy("AI")
        vm.save()
        val saved = vm.saved().file.document!!
        val before = NativeRules.parse(initial)
        assertEquals(before.rules[0], saved.rules[0])
        assertEquals(before.rules[2], saved.rules[2])
        assertEquals(3, saved.rules.size)
        assertEquals("AI", saved.rules[1].policyRule()?.first)
        assertEquals(0, saved.pairedIndex(1))
        assertEquals(listOf("GET", "PUT"), transport.calls.map { it.method })

        vm.dismiss()
        vm.openEditor(RuleIdentity(RuleTarget.Policy, 1), "saved-revision")
        vm.selectTarget(RuleTarget.Block)
        vm.save()
        val blocked = vm.saved().file.document!!
        assertEquals(JsonPrimitive("reject"), (blocked.rules[1] as JsonObject)["action"])
        assertEquals(0, blocked.pairedIndex(1))
    }

    @Test fun retargetedDraftKeepsOriginalDeleteIdentityAndIndependentDns() = runBlocking {
        val target = "singbox/config.json"
        val initial = """{"route":{"rules":[{"domain":"test.example","outbound":"direct"}]},
            "dns":{"servers":[{"tag":"dns-proxy"},{"tag":"dns-direct"}],"rules":[{"domain":"test.example","action":"reject"}]}}"""
        val transport = Transport().apply { contents[target] = initial }
        val vm = model(this, transport)
        val original = RuleIdentity(RuleTarget.Direct, 0)
        vm.openEditor(original, transport.revision)
        withTimeout(5_000) { vm.state.first { it.draft != null } }
        vm.selectTarget(RuleTarget.Proxy)
        vm.requestDelete(original)
        assertEquals(original, vm.state.value.deleting)
        vm.cancelDelete()
        assertEquals(RuleTarget.Proxy, vm.state.value.draft?.target)
        vm.save()
        val saved = vm.saved().file.document!!
        assertEquals("Proxy", saved.rules.single().policyRule()?.first)
        assertEquals(NativeRules.parse(initial).root["dns"], saved.root["dns"])
    }

    @Test fun addOpensWithDraftWithoutReadingTheLoadedConfigAgain() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val revision = vm.loaded().file.revision
        transport.readError = IllegalStateException("offline")
        repeat(2) {
            vm.openEditor(null, null)
            val opened = vm.state.value
            assertTrue(opened.editor?.visible == true)
            assertFalse(opened.isLoading)
            assertEquals(RuleField.DomainSuffix, opened.draft?.field)
            assertEquals(revision, opened.file.revision)
            vm.closeEditor()
            vm.dismiss()
        }
        assertEquals(listOf("GET"), transport.calls.map { it.method })
    }

    @Test fun reopeningSameRuleUsesListSnapshotAndIgnoresOldDismissCallback() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val list = vm.loaded()
        val rule = list.rules.single()
        transport.readGate = CompletableDeferred()
        vm.openEditor(rule, list.file.revision)
        val first = vm.state.value
        assertNotNull(first.draft)
        val firstSession = requireNotNull(first.editor).session
        vm.closeEditor(firstSession)
        vm.dismiss(firstSession)

        vm.openEditor(rule, list.file.revision)
        val second = vm.state.value
        assertNotEquals(firstSession, second.editor!!.session)
        assertFalse(second.isLoading)
        assertEquals(first.draft, second.draft)
        vm.dismiss(firstSession)
        assertEquals(second, vm.state.value)
        assertEquals(listOf("GET"), transport.calls.map { it.method })
    }

    @Test fun dnsChoicesAreVisibleBeforeTypingButNotForPortRules() = runBlocking {
        val vm = model(this, Transport())
        vm.refresh()
        vm.loaded()
        vm.openEditor(null, null)
        val state = vm.state.value
        val draft = state.draft!!
        assertEquals(RuleDns.entries, state.dnsOptions(draft))
        assertEquals(RuleDns.entries, state.dnsOptions(draft.copy(text = "bad value")))
        assertTrue(state.dnsOptions(draft.copy(field = RuleField.Port, text = "443")).isEmpty())
    }

    @Test fun conflictingDnsChoiceCannotOverwriteIndependentRuleButRouteOnlyCanSave() = runBlocking {
        val target = "singbox/config.json"
        val initial = """{"route":{},"dns":{"servers":[{"tag":"dns-direct"},{"tag":"dns-proxy"}],
            "rules":[{"domain":"test.example","server":"dns-direct"}]}}"""
        val transport = Transport().apply { contents[target] = initial }
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.openEditor(null, null)
        vm.selectDns(RuleDns.Proxy)
        vm.updateDraft(RuleField.Domain, "test.example")
        assertTrue(vm.state.value.dnsConflict(vm.state.value.draft!!))
        vm.save()
        assertFalse(transport.calls.any { it.mutation })
        vm.selectDns(RuleDns.Unchanged)
        vm.save()
        val saved = vm.saved().file.document!!
        assertEquals(NativeRules.parse(initial).root["dns"], saved.root["dns"])
        assertEquals("Proxy", saved.rules.single().policyRule()?.first)
    }

    @Test fun closingRuleSheetDuringReadDoesNotCreateAHiddenDraft() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val transport = Transport().apply { readGate = gate }
        val vm = model(this, transport)
        vm.openEditor(null, null)
        assertTrue(vm.state.value.isLoading)
        vm.closeEditor()
        assertEquals(false, vm.state.value.editor?.visible)
        vm.dismiss()
        gate.complete(Unit)
        assertNull(vm.loaded().draft)
        assertNull(vm.state.value.editor)
        assertFalse(transport.calls.any { it.mutation })
    }

    @Test fun newRuleSheetCanRetryAfterReadFailure() = runBlocking {
        val transport = Transport().apply { readError = IllegalStateException("offline") }
        val vm = model(this, transport)
        vm.openEditor(null, null)
        assertNull(vm.loaded().draft)
        transport.readError = null
        vm.openEditor(null, null, discardDraft = true)
        val reopened = withTimeout(5_000) { vm.state.first { it.draft != null } }
        assertTrue(reopened.editor?.visible == true)
        assertFalse(transport.calls.any { it.mutation })
    }

    @Test fun applicationChoicesAreReadOnDemandAndDeduplicatedByPackage() = runBlocking {
        val transport = Transport().apply {
            appsSnapshot = """{"users":[
                {"id":10,"name":"Work","revision":"a","apps":[
                    {"identifier":"com.android.chrome","label":"Chrome (work)","uid":1010022,"system":false,"version_code":1,"last_update_time":1,"icon_key":"work"},
                    {"identifier":"com.example.profile","label":"","uid":1010023,"system":false,"version_code":1,"last_update_time":1,"icon_key":""}
                ]},
                {"id":0,"name":"Owner","revision":"b","apps":[
                    {"identifier":"com.android.chrome","label":"Chrome","uid":10022,"system":false,"version_code":1,"last_update_time":1,"icon_key":"owner"},
                    {"identifier":"com.google.android.gms","label":"Google Play services","uid":10023,"system":true,"version_code":1,"last_update_time":1,"icon_key":"gms"}
                ]}
            ]}"""
        }
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Policy)
        vm.selectPolicy("AI")
        vm.updateDraft(RuleField.PackageName, "com.example.notinstalled")
        assertEquals(0, transport.calls.count { it.path == "/apps" })

        val apps = vm.installedApps()
        assertEquals(listOf("com.android.chrome", "com.example.profile", "com.google.android.gms"), apps.map { it.packageName })
        assertEquals(apps.map { it.packageName }, apps.map { it.id })
        assertEquals("owner", apps.first().iconKey)
        assertEquals("com.example.profile", apps[1].label)
        assertEquals(apps, vm.installedApps())
        assertEquals(1, transport.calls.count { it.path == "/apps" })
        assertEquals("com.example.notinstalled", vm.state.value.draft?.text)

        vm.updateDraft(RuleField.PackageName, "com.example.notinstalled\n${apps.first().packageName}")
        assertTrue(transport.calls.none { it.mutation })
        vm.save()
        vm.saved()
        val saved = transport.contents.getValue("singbox/config.json")
        val (destination, rule) = NativeRules.parse(saved).rules
            .mapNotNull { it.policyRule() }.single { it.first == "AI" }
        assertEquals("AI", destination)
        assertEquals(listOf("com.example.notinstalled", "com.android.chrome"), rule.values)
    }

    @Test fun groupRuleUsesNativeRouteRevisionAndCanBeEditedAndDeleted() = runBlocking {
        val transport = Transport()
        transport.revisions["singbox/config.json"] = "route-revision"
        val vm = model(this, transport)
        vm.refresh()
        assertEquals(listOf("AI", "Auto"), vm.loaded().policyTargets)

        vm.add()
        vm.selectTarget(RuleTarget.Policy)
        vm.updateDraft(RuleField.DomainSuffix, "example.com")
        vm.selectPolicy("direct")
        vm.save()
        assertTrue(transport.calls.none { it.method == "PUT" })
        vm.selectPolicy("AI")
        assertTrue(vm.state.value.dnsConflict(vm.state.value.draft!!))
        vm.save()
        assertTrue(transport.calls.none { it.method == "PUT" })
        vm.selectDns(RuleDns.Unchanged)
        vm.save()
        val identity = vm.saved().rules.single { it.target == RuleTarget.Policy }
        assertEquals("route-revision", transport.calls.last().text("revision"))
        assertEquals("AI", NativeRules.parse(transport.contents.getValue("singbox/config.json"))
            .rules[identity.index].policyRule()?.first)

        vm.edit(identity)
        assertEquals("AI", vm.state.value.draft!!.policyTag)
        vm.selectPolicy("Auto")
        vm.save()
        assertEquals("Auto", vm.saved().file.document!!.rules[identity.index].policyRule()?.first)
        vm.requestDelete(identity)
        vm.delete()
        assertTrue(vm.saved().rules.none { it.target == RuleTarget.Policy })
        assertEquals(NativeRules.parse(defaultRoute),
            NativeRules.parse(transport.contents.getValue("singbox/config.json")))
        assertTrue(transport.calls.filter { it.method == "PUT" }.all { it.target == "singbox/config.json" })
    }

    @Test fun newPolicyRuleRequiresAnExplicitPositionInCustomRoute() = runBlocking {
        val target = "singbox/config.json"
        val original = """{"outbounds":[{"type":"selector","tag":"AI"}],"route":{"final":"Proxy","rules":[{"ip_is_private":true,"outbound":"direct"}]}}"""
        val transport = Transport().apply { contents[target] = original }
        val vm = model(this, transport)
        vm.refresh()
        assertTrue(vm.loaded().canAdd)
        vm.add()
        vm.selectTarget(RuleTarget.Policy)
        vm.selectPolicy("AI")
        vm.updateDraft(RuleField.Domain, "example.org")
        vm.save()
        assertFalse(transport.calls.any { it.mutation })
        vm.selectInsertion(0, "stale-revision")
        assertNull(vm.state.value.draft?.insertion)
        vm.selectInsertion(2, transport.revision)
        assertNull(vm.state.value.draft?.insertion)
        vm.selectInsertion(0, transport.revision)
        vm.save()
        val document = vm.saved().file.document!!
        assertEquals("AI", document.rules[0].policyRule()?.first)
        assertEquals(NativeRules.parse(original), document.change(0, null))
        assertEquals(listOf(RuleIdentity(RuleTarget.Policy, 0)), vm.state.value.rules.filter { it.target == RuleTarget.Policy })
    }

    @Test fun insertionConflictKeepsDraftAndRequiresFreshPositionEvenOnDefaultRoute() = runBlocking {
        val target = "singbox/config.json"
        val transport = Transport().apply {
            contents[target] = """{"outbounds":[{"type":"selector","tag":"AI"}],"route":{"rules":[{"ip_is_private":true,"outbound":"direct"}]}}"""
        }
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Policy)
        vm.selectPolicy("AI")
        vm.updateDraft(RuleField.PackageName, "com.example.app")
        vm.selectInsertion(0, transport.revision)
        transport.applyError = ModuleApiException("config.conflict", "changed")
        transport.revisions[target] = "external-revision"
        transport.contents[target] = defaultRoute
        vm.save()
        assertTrue(vm.saved().file.requiresReload)
        vm.reloadRuleDraft()
        val refreshed = vm.loaded()
        val draft = refreshed.draft!!
        assertEquals("com.example.app", draft.text)
        assertEquals(RuleField.PackageName, draft.field)
        assertEquals("AI", draft.policyTag)
        assertTrue(refreshed.needsInsertion(draft))
        assertNull(draft.insertion)
        assertEquals("external-revision", refreshed.file.revision)
        vm.save()
        assertEquals(1, transport.calls.count { it.mutation })
        transport.applyError = null
        vm.selectInsertion(1, "external-revision")
        vm.save()
        assertEquals("AI", vm.saved().file.document!!.rules[1].policyRule()?.first)
        assertEquals("external-revision", transport.calls.last().text("revision"))
    }

    @Test fun conflictRetainsTargetDraftAndOriginalRevisionUntilExplicitReload() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.edit(RuleIdentity(RuleTarget.Direct, 0))
        vm.updateDraft(RuleField.DomainSuffix, "new.example")
        transport.applyError = ModuleApiException("config.conflict", "changed")
        transport.revisions["singbox/config.json"] = "external-revision"
        vm.save()
        val failed = vm.saved()
        assertTrue(failed.file.requiresReload)
        assertEquals("read-revision", failed.file.revision)
        val draft = requireNotNull(failed.draft)
        assertEquals("new.example", draft.text)
        assertEquals(RuleTarget.Direct, draft.target)
        assertFalse(failed.editable)
        val calls = transport.calls.size
        vm.updateDraft(RuleField.DomainSuffix, "corrected.example")
        vm.selectTarget(RuleTarget.Block)
        vm.save()
        vm.refresh()
        assertEquals(RuleTarget.Direct, vm.state.value.draft!!.target)
        assertEquals("changed", vm.state.value.file.error)
        assertEquals(calls, transport.calls.size)
        vm.refresh(discardDraft = true)
        assertEquals("external-revision", vm.loaded().file.revision)
        assertNull(vm.state.value.draft)
    }

    @Test fun validationFailureKeepsDraftAndAllowsCorrectionOnlyWithUnchangedTargetRevision() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Block)
        vm.updateDraft(RuleField.DomainRegex, "[")
        transport.applyError = ModuleApiException("api.internal_error", "invalid regex")
        vm.save()
        val failed = vm.saved()
        assertFalse(failed.file.requiresReload)
        assertEquals("invalid regex", failed.file.error)
        assertEquals("[", failed.draft!!.text)
        assertEquals("GET", transport.calls.last().method)
        assertEquals("singbox/config.json", transport.calls.last().target)
        transport.applyError = null
        vm.updateDraft(RuleField.DomainRegex, "^example\\.com$")
        vm.save()
        assertNull(vm.saved().draft)
    }

    @Test fun saveErrorBelongsToActiveDialogAndReturnsToPageAfterDismissal() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Direct)
        vm.updateDraft(RuleField.IpCidr, "192.168.10.0/24")
        transport.applyError = ModuleApiException("api.internal_error", "reload failed")
        vm.save()
        val failed = vm.saved()
        assertEquals("reload failed", failed.file.error)
        assertFalse(failed.showPageError)
        vm.dismiss()
        assertTrue(vm.state.value.showPageError)
        vm.requestDelete(RuleIdentity(RuleTarget.Direct, 0))
        vm.delete()
        assertFalse(vm.saved().showPageError)
        vm.dismiss()
        assertTrue(vm.state.value.showPageError)
    }

    @Test fun packageRulesSaveThroughExistingRevisionCheckedConfigurationEntry() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Direct)
        vm.updateDraft(RuleField.PackageName, "com.android.chrome\ncom.example.app")
        vm.save()
        val saved = vm.saved()
        assertNull(saved.draft)
        val rule = saved.file.document!!.rules.last().policyRule()!!.second
        assertEquals(RuleField.PackageName, rule.field)
        assertEquals(listOf("com.android.chrome", "com.example.app"), rule.values)
        assertEquals(Triple("PUT", "singbox/config.json", "read-revision"), transport.calls.last().let { Triple(it.method, it.target, it.text("revision")) })
    }

    @Test fun nonConflictFailureWithChangedRevisionCannotRetryWithNewRevision() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        vm.add()
        vm.selectTarget(RuleTarget.Block)
        vm.updateDraft(RuleField.Domain, "new.example")
        transport.applyError = ModuleApiException("api.internal_error", "failed")
        transport.revisions["singbox/config.json"] = "external-revision"
        vm.save()
        val failed = vm.saved()
        assertTrue(failed.file.requiresReload)
        assertEquals("read-revision", failed.file.revision)
        val calls = transport.calls.size
        transport.applyError = null
        vm.save()
        assertEquals(calls, transport.calls.size)
    }

    @Test fun inFlightSaveBlocksRefreshTargetChangeDuplicateWritesAndDismissal() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        vm.loaded()
        transport.gate = CountDownLatch(1)
        vm.add()
        vm.selectTarget(RuleTarget.Direct)
        vm.updateDraft(RuleField.Domain, "new.example")
        vm.save()
        try {
            withTimeout(5_000) { transport.entered.await() }
            vm.refresh(discardDraft = true)
            vm.selectTarget(RuleTarget.Block)
            vm.updateDraft(RuleField.Port, "8443")
            vm.requestDelete(RuleIdentity(RuleTarget.Proxy, 0))
            vm.dismiss()
            vm.save()
            assertEquals(RuleTarget.Direct, vm.state.value.draft!!.target)
            assertEquals("new.example", vm.state.value.draft!!.text)
            assertEquals(1, transport.calls.count { it.method == "PUT" })
            assertEquals(1, transport.calls.count { it.method == "GET" })
        } finally {
            transport.gate!!.countDown()
        }
        assertEquals("saved-revision", vm.saved().file.revision)
    }

    @Test fun failedRevisionCheckKeepsOriginalSnapshotAndDraftNonWritable() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val loaded = vm.loaded()
        vm.edit(RuleIdentity(RuleTarget.Direct, 0))
        vm.updateDraft(RuleField.Domain, "new.example")
        transport.applyError = ModuleApiException("api.internal_error", "failed")
        transport.readErrors["singbox/config.json"] = ModuleApiException("config.read_failed", "read failed")
        vm.save()
        val failed = vm.saved()
        assertTrue(failed.file.requiresReload)
        assertEquals(loaded.file.revision, failed.file.revision)
        assertEquals(loaded.file.document, failed.file.document)
        assertEquals("new.example", failed.draft!!.text)
        val calls = transport.calls.size
        vm.save()
        assertEquals(calls, transport.calls.size)
    }

    @Test fun deleteConflictRetainsIdentityAndBothSections() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val loaded = vm.loaded()
        val identity = RuleIdentity(RuleTarget.Direct, 0)
        vm.requestDelete(identity)
        transport.applyError = ModuleApiException("config.conflict", "changed")
        vm.delete()
        val failed = vm.saved()
        assertEquals(identity, failed.deleting)
        assertTrue(failed.file.requiresReload)
        assertEquals(loaded.file.revision, failed.file.revision)
        assertEquals(loaded.file.document, failed.file.document)
        val calls = transport.calls.size
        vm.delete()
        vm.refresh()
        assertEquals(calls, transport.calls.size)
    }

    @Test fun malformedDocumentCannotBeOverwritten() = runBlocking {
        val transport = Transport().apply { contents["singbox/config.json"] = "{}" }
        val vm = model(this, transport)
        vm.refresh()
        assertTrue(vm.loaded().file.invalidDocument)
        vm.add()
        assertNull(vm.state.value.draft)
        assertFalse(transport.calls.any { it.mutation })
    }

    @Test fun cancelingDeleteReturnsToExistingDraftWithoutWriting() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val loaded = vm.loaded()
        val identity = RuleIdentity(RuleTarget.Direct, 0)
        vm.edit(identity)
        vm.updateDraft(RuleField.DomainSuffix, "unsaved.example")
        vm.requestDelete(identity)
        assertEquals("unsaved.example", vm.state.value.draft?.text)
        assertEquals(identity, vm.state.value.deleting)
        vm.save()
        vm.cancelDelete()
        assertNull(vm.state.value.deleting)
        assertEquals("unsaved.example", vm.state.value.draft?.text)
        assertEquals(loaded.file, vm.state.value.file)
        assertFalse(transport.calls.any { it.method == "PUT" })
    }

    @Test fun failedRefreshRetainsDataAndBlocksAllWrites() = runBlocking {
        val transport = Transport()
        val vm = model(this, transport)
        vm.refresh()
        val loaded = vm.loaded()
        transport.readErrors["singbox/config.json"] = ModuleApiException("config.read_failed", "read failed")
        vm.refresh()
        val failed = vm.loaded()
        assertEquals(loaded.rules, failed.rules)
        assertEquals(loaded.file.document, failed.file.document)
        assertFalse(failed.editable)
        assertEquals("read failed", failed.file.error)
        assertFalse(failed.canAdd)
        vm.edit(RuleIdentity(RuleTarget.Direct, 0))
        assertNull(vm.state.value.draft)
        vm.requestDelete(RuleIdentity(RuleTarget.Direct, 0))
        assertNull(vm.state.value.deleting)
    }
}
