package com.fanjv.netproxy.feature.routing.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.AppBarButton
import com.fanjv.netproxy.core.ui.component.AppBottomSheet
import com.fanjv.netproxy.core.ui.component.AppDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.AppDropdown
import com.fanjv.netproxy.core.ui.component.AppSheetMoreMenu
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.groupedCardSection
import com.fanjv.netproxy.core.ui.component.dialogTextFieldColors
import com.fanjv.netproxy.feature.routing.model.RuleTarget
import com.fanjv.netproxy.feature.routing.model.RuleDns
import com.fanjv.netproxy.core.ui.component.LocalHostAvailability
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.simpleRule
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RoutingRuleEditorSheet(
    state: RoutingRulesState,
    viewModel: RoutingRulesViewModel,
    onEditJson: () -> Unit,
) {
    val editor = state.editor ?: return
    val requested = editor.identity
    val draft = state.draft
    val identity = requested?.takeIf { draft?.index == it.index }
    val field = draft?.field
    val appProxy = LocalHostAvailability.current?.capabilities?.appProxy == true
    val fields = RuleField.entries.filter {
        field == it || when (it) {
            RuleField.PackageName -> appProxy
            RuleField.ProcessName, RuleField.ProcessPath -> !appProxy
            else -> true
        }
    }
    val values = if (draft != null && field != null) rememberTextFieldState(draft.text) else null
    LaunchedEffect(values, field, editor.visible) {
        if (values != null && field != null && editor.visible) {
            snapshotFlow { values.text.toString() }.collect { viewModel.updateDraft(field, it) }
        }
    }
    val file = state.file
    val reviewingPlacement = draft != null && draft.index == null && file.requiresReload
    val placementDocument = file.document?.takeIf { draft != null && state.needsInsertion(draft) }
    val listState = rememberLazyListState()
    var pickingApps by rememberSaveable { mutableStateOf(false) }
    var pickingPosition by rememberSaveable { mutableStateOf(false) }
    val reload = {
        when {
            reviewingPlacement -> viewModel.reloadRuleDraft()
            requested != null -> viewModel.closeEditor()
            else -> viewModel.openEditor(null, null, discardDraft = true)
        }
    }
    val rawEdit = {
        viewModel.dismiss()
        onEditJson()
    }
    LaunchedEffect(state.inputError, file.error) {
        if (state.inputError != null || file.error.isNotEmpty()) listState.scrollToItem(0)
    }

    AppBottomSheet(
        show = editor.visible,
        title = stringResource(if (requested == null) Res.string.routing_add else Res.string.routing_edit),
        onDismissRequest = { viewModel.closeEditor(editor.session) },
        allowDismiss = !state.isSaving,
        onDismissFinished = { viewModel.dismiss(editor.session) },
        startAction = {
            AppBarButton(onClick = { viewModel.closeEditor(editor.session) }, enabled = !state.isSaving) {
                Icon(MiuixIcons.Symbol.Close1.toImageVector(), stringResource(Res.string.common_cancel))
            }
        },
        endAction = identity?.let { rule ->
            {
                AppSheetMoreMenu(
                    DropdownEntry(listOf(DropdownItem(
                        text = stringResource(Res.string.routing_delete_action),
                        enabled = editor.visible && state.editable,
                        onClick = { viewModel.requestDelete(rule) },
                    ))),
                    stringResource(Res.string.more_actions),
                )
            }
        },
    ) {
        val sheetFocus = LocalFocusManager.current
        Column(Modifier.fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                if (draft == null) {
                    item("unavailable") {
                        if (state.isLoading) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                InfiniteProgressIndicator()
                            }
                        } else if (file.requiresReload) {
                            RoutingError(file, state, reload, backToList = requested != null)
                            if (file.invalidDocument && requested != null) ArrowPreference(
                                title = stringResource(Res.string.routing_raw), onClick = { rawEdit() },
                            )
                        } else {
                            ArrowPreference(
                                title = stringResource(if (requested != null) Res.string.routing_back_to_list else Res.string.inbound_reload),
                                summary = stringResource(if (requested != null) Res.string.routing_rule_changed else Res.string.routing_read_failed),
                                onClick = reload,
                            )
                        }
                    }
                    return@LazyColumn
                }
                if (file.error.isNotEmpty() || file.requiresReload) {
                    item("error") {
                        RoutingError(file, state, reload, backToList = requested != null,
                            reloadTitle = Res.string.routing_reload_position.takeIf { reviewingPlacement })
                    }
                }

                if (field != null && values != null) {
                    val enabled = state.editable && state.deleting == null
                    groupedCardSection("match", { stringResource(Res.string.routing_section_match) }, buildList {
                        add(CardItem("kind") {
                            AppDropdown(
                                title = stringResource(Res.string.routing_match),
                                items = fields.map { stringResource(it.title()) },
                                selectedIndex = fields.indexOf(field),
                                enabled = !state.isSaving,
                                onSelectedIndexChange = { viewModel.updateDraft(fields[it], values.text.toString()) },
                            )
                        })
                        if (appProxy && field == RuleField.PackageName) add(CardItem("choose_apps") {
                            val count = remember(draft.text) { field.values(draft.text).size }
                            ArrowPreference(
                                title = stringResource(Res.string.routing_pick_apps),
                                summary = if (count > 1) stringResource(Res.string.routing_values_count, count) else null,
                                enabled = !state.isSaving,
                                onClick = { sheetFocus.clearFocus(); pickingApps = true },
                            )
                        })
                        add(CardItem("values") {
                            GlassTextField(
                                state = values,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                label = stringResource(if (field == RuleField.PackageName) Res.string.routing_package_name else Res.string.routing_values),
                                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
                                enabled = !state.isSaving,
                                colors = dialogTextFieldColors(isError = state.inputError != null),
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
                                    keyboardType = if (field == RuleField.DomainKeyword || field == RuleField.ProcessPath || field == RuleField.ProcessName) KeyboardType.Text else KeyboardType.Ascii),
                            )
                            val error = state.inputError
                            Text(
                                stringResource(error?.message() ?: field.hint()), Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                color = if (error != null) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        })
                    }, titleTopPadding = 8.dp)
                    groupedCardSection("action", { stringResource(Res.string.routing_section_action) }, buildList {
                        add(CardItem("target") {
                            AppDropdown(
                                title = stringResource(Res.string.routing_type),
                                items = RuleTarget.entries.map { stringResource(it.title()) },
                                selectedIndex = draft.target.ordinal,
                                enabled = enabled,
                                onSelectedIndexChange = { viewModel.selectTarget(RuleTarget.entries[it]) },
                            )
                        })
                        if (draft.target == RuleTarget.Policy) add(CardItem("group") {
                            when {
                                state.policyTargets.isEmpty() -> BasicComponent(
                                    title = stringResource(Res.string.routing_policy_group),
                                    summary = stringResource(Res.string.routing_policy_no_groups),
                                )
                                else -> {
                                    val selected = state.policyTargets.indexOf(draft.policyTag)
                                    AppDropdown(
                                        title = stringResource(Res.string.routing_policy_group),
                                        items = listOf(draft.policyTag?.takeIf { selected < 0 }
                                            ?: stringResource(Res.string.routing_policy_choose)) + state.policyTargets,
                                        selectedIndex = selected + 1,
                                        enabled = enabled,
                                        onSelectedIndexChange = { state.policyTargets.getOrNull(it - 1)?.let(viewModel::selectPolicy) },
                                    )
                                }
                            }
                        })
                        val dnsOptions = state.dnsOptions(draft)
                        if (dnsOptions.isNotEmpty()) add(CardItem("dns") {
                            AppDropdown(
                                title = "DNS",
                                items = dnsOptions.map { stringResource(it.label()) },
                                selectedIndex = dnsOptions.indexOf(state.dnsChoice(draft)),
                                enabled = enabled,
                                onSelectedIndexChange = { viewModel.selectDns(dnsOptions[it]) },
                            )
                            if (state.dnsConflict(draft)) Text(
                                stringResource(Res.string.routing_dns_conflict),
                                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                color = MiuixTheme.colorScheme.error,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        })
                        if (placementDocument != null) add(CardItem("position") {
                            val position = draft.insertion
                            val anchor = position?.let(placementDocument.rules::getOrNull)
                            ArrowPreference(
                                title = stringResource(Res.string.routing_position),
                                summary = when {
                                    position == null -> stringResource(Res.string.routing_position_choose)
                                    anchor == null -> stringResource(Res.string.routing_position_last)
                                    else -> "${stringResource(Res.string.routing_position_before, position + 1)} · ${anchor.positionSummary()}"
                                },
                                enabled = enabled,
                                onClick = { sheetFocus.clearFocus(); pickingPosition = true },
                            )
                            position?.let(placementDocument::earlierCatchAll)?.let { index ->
                                Text(stringResource(Res.string.routing_position_shadowed, index + 1),
                                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        })
                    })
                } else {
                    groupedCardSection("advanced", { stringResource(Res.string.routing_section_advanced) }, listOf(CardItem("raw") {
                        ArrowPreference(
                            title = stringResource(Res.string.routing_raw),
                            summary = stringResource(Res.string.routing_advanced_hint),
                            enabled = !state.isSaving,
                            onClick = { rawEdit() },
                        )
                    }), titleTopPadding = 8.dp)
                }
            }
            if (draft != null && field != null && values != null) {
                AppDialogButton(
                    text = stringResource(if (state.isSaving) Res.string.routing_saving else Res.string.save_text),
                    onClick = {
                        sheetFocus.clearFocus()
                        viewModel.updateDraft(field, values.text.toString())
                        viewModel.save()
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    enabled = editor.visible && state.deleting == null && state.canSave(draft),
                    role = DialogActionRole.Primary,
                )
            }
        }
    }

    if (placementDocument != null) AppDialog(
        show = pickingPosition,
        title = stringResource(Res.string.routing_position),
        onDismissRequest = { pickingPosition = false },
    ) {
        val select: (Int) -> Unit = {
            viewModel.selectInsertion(it, file.revision)
            pickingPosition = false
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), overscrollEffect = null) {
            itemsIndexed(placementDocument.rules) { index, rule ->
                BasicComponent(
                    title = stringResource(Res.string.routing_position_before, index + 1),
                    summary = rule.positionSummary(),
                    onClick = { select(index) },
                )
            }
            item {
                BasicComponent(
                    title = stringResource(Res.string.routing_position_last),
                    onClick = { select(placementDocument.rules.size) },
                )
            }
        }
    }

    if (appProxy && field == RuleField.PackageName) AppDialog(
        show = pickingApps,
        title = stringResource(Res.string.routing_pick_apps),
        onDismissRequest = { pickingApps = false },
    ) {
        RoutingAppPicker(draft.text, viewModel, onCancel = { pickingApps = false }, onDone = {
            values?.setTextAndPlaceCursorAtEnd(it)
            viewModel.updateDraft(RuleField.PackageName, it)
            pickingApps = false
        })
    }
    val deleting = state.deleting
    AppDialog(
        show = deleting != null,
        title = stringResource(Res.string.routing_delete),
        summary = stringResource(if (deleting?.index?.let { state.file.document?.pairedIndex(it) } != null) Res.string.routing_delete_dns else Res.string.routing_delete_hint),
        onDismissRequest = viewModel::cancelDelete,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (file.error.isNotEmpty() || file.requiresReload) {
                RoutingError(file, state, reload, backToList = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(stringResource(Res.string.common_cancel), viewModel::cancelDelete,
                    Modifier.weight(1f), enabled = !state.isSaving)
                AppDialogButton(stringResource(Res.string.common_delete), viewModel::delete, Modifier.weight(1f),
                    enabled = deleting != null && state.editable, role = DialogActionRole.Destructive)
            }
        }
    }
}

private fun RuleDns.label(): org.jetbrains.compose.resources.StringResource = when (this) {
    RuleDns.Follow -> Res.string.routing_dns_follow
    RuleDns.Proxy -> Res.string.routing_dns_proxy
    RuleDns.Direct -> Res.string.routing_dns_direct
    RuleDns.Reject -> Res.string.routing_dns_reject
    RuleDns.Unchanged -> Res.string.routing_dns_unchanged
}

@Composable
private fun JsonElement.positionSummary(): String {
    val rule = this as? JsonObject ?: return stringResource(Res.string.routing_advanced)
    fun JsonElement?.labels(): String =
        (if (this is JsonArray) this else listOfNotNull(this))
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.take(2).joinToString(", ").take(46)
    val label = when {
        rule["ip_is_private"] == JsonPrimitive(true) -> stringResource(Res.string.routing_private_ip)
        else -> JsonObject(rule - setOf("action", "outbound")).simpleRule()?.values?.first()?.take(46)
            ?: rule["clash_mode"].labels().ifBlank { rule["rule_set"].labels() }
    }
    val action = rule["outbound"].labels().ifBlank { rule["action"].labels() }
    return when {
        label.isNotEmpty() && action.isNotEmpty() -> "$label → $action"
        label.isNotEmpty() -> label
        action.isNotEmpty() -> "${stringResource(Res.string.routing_advanced)} · $action"
        else -> stringResource(Res.string.routing_advanced)
    }
}
