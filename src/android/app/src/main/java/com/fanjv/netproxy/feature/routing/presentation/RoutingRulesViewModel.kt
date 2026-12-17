package com.fanjv.netproxy.feature.routing.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.apps.data.AppIconCache
import com.fanjv.netproxy.feature.apps.data.AppPackageRepository
import com.fanjv.netproxy.feature.apps.presentation.AppInfoModel
import com.fanjv.netproxy.core.config.policyGroupTypes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import com.fanjv.netproxy.core.config.text
import com.fanjv.netproxy.feature.routing.model.NativeRules
import com.fanjv.netproxy.feature.routing.model.RuleDns
import com.fanjv.netproxy.feature.routing.model.RuleTarget
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.RuleInputError
import com.fanjv.netproxy.feature.routing.model.policyRule
import com.fanjv.netproxy.feature.routing.model.MAIN_CONFIG
import com.fanjv.netproxy.core.config.ConfigRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class RuleIdentity(val target: RuleTarget, val index: Int)

internal data class RuleEditor(val identity: RuleIdentity?, val session: Long, val visible: Boolean = true)

internal data class RuleDraft(
    val target: RuleTarget,
    val index: Int? = null,
    val field: RuleField? = RuleField.DomainSuffix,
    val text: String = "",
    val policyTag: String? = null,
    val insertion: Int? = null,
    val dns: RuleDns = if (index == null) RuleDns.Follow else RuleDns.Unchanged,
    val reviewInsertion: Boolean = false,
) {
    val outbound get() = policyTag ?: target.tag
}

internal data class RuleFileState(
    val document: NativeRules? = null,
    val revision: String = "",
    val requiresReload: Boolean = false,
    val invalidDocument: Boolean = false,
    val error: String = "",
) {
    val policyTargets = (document?.root?.get("outbounds") as? JsonArray).orEmpty()
        .filterIsInstance<JsonObject>().filter { it.text("type") in policyGroupTypes }
        .map { it.text("tag") }.filter(String::isNotBlank).distinct()
    val rules = document?.let { doc ->
        doc.editableIndices.map { RuleIdentity(RuleTarget.from(doc.rules[it].policyRule()!!.first), it) }
    }.orEmpty()
}

internal data class RoutingRulesState(
    val file: RuleFileState = RuleFileState(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val draft: RuleDraft? = null,
    val deleting: RuleIdentity? = null,
    val inputError: RuleInputError? = null,
    val editor: RuleEditor? = null,
) {
    val policyTargets get() = file.policyTargets
    val rules get() = file.rules
    val hasDocuments get() = file.document != null
    val isEmpty get() = rules.isEmpty() && hasDocuments && !file.requiresReload && file.error.isEmpty()
    val editable get() = hasDocuments && !isLoading && !isSaving && !file.requiresReload
    val canAdd get() = editable

    fun canSave(draft: RuleDraft) = editable && (draft.target != RuleTarget.Policy ||
        draft.policyTag in policyTargets) && (draft.index != null || ruleInsertion(draft) != null) && !dnsConflict(draft)

    fun dnsOptions(draft: RuleDraft): List<RuleDns> =
        if (draft.field?.isDomain == true) file.document?.dnsOptions(draft.index, draft.outbound).orEmpty()
        else emptyList()

    fun dnsChoice(draft: RuleDraft): RuleDns = draft.dns.takeIf { it in dnsOptions(draft) } ?: RuleDns.Unchanged

    fun dnsConflict(draft: RuleDraft): Boolean {
        val field = draft.field ?: return false
        val choice = dnsChoice(draft)
        return choice != RuleDns.Unchanged && field.inputError(draft.text) == null &&
            file.document?.canSetDns(draft.index, field.policyRule(draft.text, draft.outbound), choice) == false
    }

    fun needsInsertion(draft: RuleDraft) = draft.index == null &&
        (draft.reviewInsertion || file.document?.automaticInsertion == null)

    fun ruleInsertion(draft: RuleDraft): Int? {
        val document = file.document ?: return null
        return if (needsInsertion(draft)) draft.insertion?.takeIf { it in 0..document.rules.size }
        else document.automaticInsertion
    }

    val showPageError get() = draft == null && deleting == null && (file.error.isNotEmpty() || file.requiresReload)
}

internal class RoutingRulesViewModel(
    private val repository: ConfigRepository,
    private val packages: AppPackageRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(RoutingRulesState())
    private var editorSession = 0L
    val state = mutableState.asStateFlow()

    suspend fun installedApps(): List<AppInfoModel> {
        val snapshot = packages.snapshot()
        return withContext(Dispatchers.Default) {
            // package_name matches all profiles; use the owner entry when available.
            snapshot.users.sortedBy { it.id }.asSequence()
                .flatMap { it.apps.asSequence() }
                .distinctBy { it.packageName }
                .map { AppInfoModel(it.packageName, it.label.ifBlank { it.packageName }, iconKey = it.iconKey) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, AppInfoModel::label).thenBy(AppInfoModel::packageName))
                .toList()
        }
    }

    suspend fun loadAppIcons(keys: Collection<String>) {
        AppIconCache.loadMissing(keys, packages)
    }

    fun selectTarget(target: RuleTarget) {
        val current = state.value
        val draft = current.draft ?: return
        if (draft.index != null || current.isLoading || current.isSaving) return
        mutableState.update {
            it.copy(draft = draft.copy(target = target, policyTag = null, insertion = null, reviewInsertion = false))
        }
    }

    fun selectPolicy(tag: String) {
        val current = state.value
        val draft = current.draft ?: return
        if (draft.target != RuleTarget.Policy || current.isLoading || current.isSaving || tag !in current.policyTargets) return
        mutableState.update { it.copy(draft = draft.copy(policyTag = tag)) }
    }

    fun selectInsertion(position: Int, revision: String) {
        val current = state.value
        val draft = current.draft ?: return
        val file = current.file
        if (!current.editable || !current.needsInsertion(draft) ||
            file.revision != revision || position !in 0..file.document!!.rules.size) return
        mutableState.update { it.copy(draft = draft.copy(insertion = position)) }
    }

    fun reloadRuleDraft() {
        val current = state.value
        val draft = current.draft ?: return
        val file = current.file
        if (draft.index != null || !file.requiresReload ||
            current.isLoading || current.isSaving) return
        mutableState.update {
            it.copy(isLoading = true, draft = draft.copy(insertion = null, reviewInsertion = true))
        }
        viewModelScope.launch {
            try {
                val updated = readFile(file)
                mutableState.update { it.copy(file = updated) }
            } finally {
                mutableState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun openEditor(identity: RuleIdentity?, revision: String?, discardDraft: Boolean = false) {
        val current = state.value
        if (current.isLoading || current.isSaving || (!discardDraft && current.editor != null)) return
        val editor = RuleEditor(identity, ++editorSession)
        mutableState.update { it.copy(editor = editor, draft = null, deleting = null, inputError = null) }
        if (!discardDraft && current.editable) {
            if (identity == null) {
                add()
                return
            }
            if (revision != null && revision == current.file.revision) {
                // 卡片和编辑器使用同一快照，保存仍用该 revision 拒绝覆盖并发修改。
                edit(identity)
                return
            }
        }
        refresh(discardDraft) {
            if (state.value.editor != editor) return@refresh
            if (identity == null) add()
            else if (revision != null && state.value.file.revision == revision) edit(identity)
        }
    }

    fun refresh(discardDraft: Boolean = false) {
        if (state.value.editor == null || discardDraft) refresh(discardDraft, onLoaded = {})
    }

    private fun refresh(discardDraft: Boolean, onLoaded: () -> Unit) {
        val current = state.value
        if (current.isLoading || current.isSaving || (!discardDraft && (current.draft != null || current.deleting != null))) return
        mutableState.update { it.copy(isLoading = true, draft = null, deleting = null, inputError = null) }
        viewModelScope.launch {
            try {
                val file = readFile(current.file)
                mutableState.update { it.copy(file = file) }
            } finally {
                mutableState.update { it.copy(isLoading = false) }
            }
            onLoaded()
        }
    }

    private suspend fun readFile(fallback: RuleFileState): RuleFileState = try {
        val snapshot = repository.readSnapshot(MAIN_CONFIG)
        val document = withContext(Dispatchers.Default) {
            try {
                NativeRules.parse(snapshot.content)
            } catch (error: IllegalArgumentException) {
                null
            } catch (error: IllegalStateException) {
                null
            }
        }
        RuleFileState(document, snapshot.revision, requiresReload = document == null, invalidDocument = document == null)
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        fallback.copy(requiresReload = true, error = error.userMessage())
    }

    fun selectDns(choice: RuleDns) {
        mutableState.update { current ->
            val draft = current.draft
            if (current.editable && current.deleting == null && draft != null && choice in current.dnsOptions(draft)) {
                current.copy(draft = draft.copy(dns = choice))
            } else current
        }
    }

    fun add(editor: RuleEditor? = state.value.editor) {
        val current = state.value
        if (current.draft != null || current.deleting != null) return
        if (!current.canAdd) return
        mutableState.update { it.copy(editor = editor, draft = RuleDraft(RuleTarget.Proxy), inputError = null, file = it.file.copy(error = "")) }
    }

    fun edit(identity: RuleIdentity) {
        val current = state.value
        if (!current.editable || current.draft != null || current.deleting != null) return
        val document = current.file.document!!
        if (identity.index !in document.editableIndices) return
        val rule = document.rules[identity.index]
        val (tag, simple) = rule.policyRule() ?: return
        if (RuleTarget.from(tag) != identity.target) return
        mutableState.update { it.copy(draft = RuleDraft(identity.target, identity.index, simple.field,
            simple.values.joinToString("\n"), tag.takeIf { identity.target == RuleTarget.Policy },
            dns = if (document.pairedIndex(identity.index) != null) RuleDns.Follow else RuleDns.Unchanged),
            inputError = null, file = it.file.copy(error = "")) }
    }

    fun updateDraft(field: RuleField, text: String) {
        val current = state.value
        val draft = current.draft ?: return
        if (current.isSaving || current.deleting != null || draft.field == null) return
        if (draft.field == field && draft.text == text) return
        mutableState.update {
            val file = it.file
            it.copy(draft = draft.copy(field = field, text = text), inputError = null, file = file.copy(error = if (file.requiresReload) file.error else ""))
        }
    }

    fun requestDelete(identity: RuleIdentity) {
        val current = state.value
        if (!current.editable || identity !in current.rules) return
        mutableState.update { it.copy(
            draft = it.draft?.takeIf { draft -> draft.target == identity.target && draft.index == identity.index },
            deleting = identity, inputError = null,
            file = it.file.copy(error = "")) }
    }

    fun cancelDelete() {
        if (!state.value.isSaving) mutableState.update { it.copy(deleting = null) }
    }

    fun closeEditor(session: Long? = null) {
        if (!state.value.isSaving) mutableState.update {
            if (session != null && it.editor?.session != session) it
            else it.copy(editor = it.editor?.copy(visible = false), deleting = null)
        }
    }

    fun dismiss(session: Long? = null) {
        if (!state.value.isSaving) mutableState.update {
            if (session != null && it.editor?.let { active -> active.session == session && !active.visible } != true) it
            else it.copy(editor = null, draft = null, deleting = null, inputError = null)
        }
    }

    fun save() {
        val current = state.value
        val draft = current.draft ?: return
        val field = draft.field ?: return
        if (current.deleting != null || !current.canSave(draft)) return
        val error = field.inputError(draft.text)
        if (error != null) {
            mutableState.update { it.copy(inputError = error) }
            return
        }
        val document = requireNotNull(current.file.document)
        val rule = field.policyRule(draft.text, draft.outbound)
        apply(document.change(draft.index, rule, current.ruleInsertion(draft), current.dnsChoice(draft)))
    }

    fun delete() {
        val current = state.value
        val identity = current.deleting ?: return
        if (!current.editable) return
        val document = requireNotNull(current.file.document)
        val dnsChoice = if (document.pairedIndex(identity.index) != null) RuleDns.Follow else RuleDns.Unchanged
        apply(document.change(identity.index, null, dnsChoice = dnsChoice))
    }

    private fun apply(document: NativeRules) {
        val current = state.value
        val file = current.file
        mutableState.update { it.copy(isSaving = true, file = file.copy(error = "")) }
        viewModelScope.launch {
            try {
                val content = withContext(Dispatchers.Default) { document.content() }
                val revision = repository.apply(MAIN_CONFIG, content, file.revision)
                mutableState.update { it.copy(
                    isSaving = false, draft = if (it.editor != null) it.draft else null, deleting = null,
                    inputError = null, editor = it.editor?.copy(visible = false),
                    file = RuleFileState(document, revision)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val unchanged = if ((error as? ModuleApiException)?.resultCode == "config.conflict") false else try {
                    repository.readSnapshot(MAIN_CONFIG).revision == file.revision
                } catch (readError: Exception) {
                    if (readError is CancellationException) throw readError
                    false
                }
                // 仅确认原 revision 未变化时允许修正草稿重试，不拿新 revision 覆盖旧快照。
                mutableState.update { it.copy(isSaving = false, file = file.copy(requiresReload = !unchanged, error = error.userMessage())) }
            }
        }
    }
}
