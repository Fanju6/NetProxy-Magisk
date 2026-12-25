package com.fanjv.netproxy.feature.proxy.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyGroupDraft
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import com.fanjv.netproxy.core.ui.component.PlatformBackHandler
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.AdaptiveTopAppBar
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.groupedCardSection
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.resolve
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import com.fanjv.netproxy.core.ui.component.AppBarButton as IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.toImageVector
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import com.fanjv.netproxy.core.ui.component.AppDropdown as OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private enum class PolicyPicker(val title: StringResource) {
    Members(Res.string.policy_group_members),
    Providers(Res.string.policy_group_providers),
    Default(Res.string.policy_group_default),
}

@Composable
fun PolicyGroupEditorScreen(
    tag: String?,
    onBack: () -> Unit,
    viewModel: PolicyGroupEditorViewModel,
) {
    val state by viewModel.editor.collectAsStateWithLifecycle()
    LaunchedEffect(tag) { viewModel.openEditor(tag) }
    LaunchedEffect(state?.saved) { if (state?.saved == true) onBack() }

    val draft = state?.draft
    val document = state?.document
    val editing = tag != null
    val saving = state?.saving == true
    val enabled = !saving && state?.conflict != true
    val error = state?.error?.resolve().orEmpty()
    val change = viewModel::changeGroupDraft
    val scroll = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val focus = LocalFocusManager.current
    var picker by rememberSaveable { mutableStateOf<PolicyPicker?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    PlatformBackHandler(saving) { }

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(if (editing) Res.string.policy_edit_group else Res.string.policy_add_group),
                    scrollBehavior = scroll,
                    navigationIcon = { BackIconButton { if (!saving) onBack() } },
                    actions = {
                        IconButton(
                            enabled = state?.canSave == true,
                            onClick = {
                                focus.clearFocus()
                                viewModel.saveEditor()
                            },
                        ) {
                            if (saving) InfiniteProgressIndicator(Modifier.size(20.dp))
                            else Icon(MiuixIcons.Symbol.Ok.toImageVector(), stringResource(Res.string.save_text), tint = colorScheme.onSurface)
                        }
                    },
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().imePadding().scrollEndHaptic().overScrollVertical()
                    .nestedScroll(scroll.nestedScrollConnection).padding(horizontal = 12.dp),
                contentPadding = padding,
                overscrollEffect = null,
            ) {
                if (state?.loading != false) {
                    item("progress") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            InfiniteProgressIndicator()
                        }
                    }
                }
                if (error.isNotBlank()) {
                    item("error") {
                        Text(error, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), color = colorScheme.error)
                    }
                }
                if (draft == null || document == null) return@LazyColumn

                groupedCardSection("basics", { stringResource(Res.string.basic_settings) }, buildList {
                    if (editing) {
                        add(CardItem("name") {
                            BasicComponent(title = stringResource(Res.string.policy_group_name), summary = draft.tag)
                        })
                    } else {
                        add(CardItem("name") {
                            PolicyField(Res.string.policy_group_name, draft.tag, enabled, first = true) { value ->
                                change { it.copy(tag = value) }
                            }
                            if (draft.tag.trim() in document.memberTags) {
                                Text(
                                    stringResource(Res.string.policy_group_duplicate),
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                    color = colorScheme.error,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                            }
                        })
                    }
                    add(CardItem("type") {
                        val types = document.typeChoices
                        OverlayDropdownPreference(
                            title = stringResource(Res.string.policy_group_type),
                            items = types.map { policyTypeLabel(it) },
                            selectedIndex = types.indexOf(draft.type).coerceAtLeast(0),
                            enabled = enabled,
                            onSelectedIndexChange = { index ->
                                val type = types[index]
                                change { it.copy(type = type, addAuto = it.addAuto && type == "selector") }
                            },
                        )
                    })
                }, titleTopPadding = 12.dp)

                groupedCardSection("sources", { stringResource(Res.string.policy_group_sources) }, buildList {
                    if (draft.type == "selector" && document.canAddAuto) add(CardItem("add_auto") {
                        SwitchPreference(
                            title = stringResource(Res.string.policy_add_auto),
                            summary = stringResource(Res.string.policy_add_auto_summary),
                            checked = draft.addAuto,
                            enabled = enabled,
                            onCheckedChange = { value -> change { it.copy(addAuto = value) } },
                        )
                    })
                    add(CardItem("members") {
                        PolicyPickerPreference(PolicyPicker.Members, draft.outbounds.size, enabled) {
                            focus.clearFocus()
                            picker = PolicyPicker.Members
                        }
                    })
                    add(CardItem("all_providers") {
                        SwitchPreference(
                            title = stringResource(Res.string.policy_group_all_providers),
                            checked = draft.useAll,
                            enabled = enabled,
                            onCheckedChange = { value -> change { it.copy(useAll = value) } },
                        )
                    })
                    if (!draft.useAll) add(CardItem("providers") {
                        PolicyPickerPreference(PolicyPicker.Providers, draft.providers.size, enabled) {
                            focus.clearFocus()
                            picker = PolicyPicker.Providers
                        }
                    })
                })

                if (draft.type == "selector") {
                    groupedCardSection("behavior", { stringResource(Res.string.policy_group_behavior) }, listOf(CardItem("default") {
                        ArrowPreference(
                            title = stringResource(Res.string.policy_group_default),
                            summary = draft.defaultMember.ifEmpty { stringResource(Res.string.policy_group_default_auto) },
                            enabled = enabled,
                            onClick = {
                                focus.clearFocus()
                                viewModel.retryGroups()
                                picker = PolicyPicker.Default
                            },
                        )
                    }))
                } else if (draft.type == "urltest") {
                    groupedCardSection("behavior", { stringResource(Res.string.policy_group_behavior) }, listOf(
                        CardItem("url") {
                            PolicyField(Res.string.policy_group_test_url, draft.testUrl, enabled, first = true) { value ->
                                change { it.copy(testUrl = value.trim()) }
                            }
                        },
                        CardItem("interval") {
                            PolicyField(Res.string.policy_group_test_interval, draft.testInterval, enabled) { value ->
                                change { it.copy(testInterval = value.trim()) }
                            }
                        },
                    ))
                }

                if (draft.useAll || draft.providers.isNotEmpty() || draft.include.isNotEmpty() || draft.exclude.isNotEmpty()) {
                    groupedCardSection("advanced", { stringResource(Res.string.inbound_advanced) }, buildList {
                        add(CardItem("filters") {
                            BasicComponent(
                                title = stringResource(Res.string.policy_group_filters),
                                endActions = {
                                    Icon(
                                        if (advanced) MiuixIcons.Symbol.ExpandLess.toImageVector() else MiuixIcons.Symbol.ExpandMore1.toImageVector(),
                                        contentDescription = null,
                                        tint = colorScheme.onSurfaceVariantActions,
                                    )
                                },
                                onClick = { advanced = !advanced },
                            )
                        })
                        if (advanced) {
                            add(CardItem("include") {
                                PolicyField(Res.string.policy_group_include, draft.include, enabled) { value ->
                                    change { it.copy(include = value) }
                                }
                            })
                            add(CardItem("exclude") {
                                PolicyField(Res.string.policy_group_exclude, draft.exclude, enabled) { value ->
                                    change { it.copy(exclude = value) }
                                }
                            })
                        }
                    })
                }
                item("bottom") { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (draft != null && document != null) picker?.let { kind ->
        val members = kind == PolicyPicker.Members
        val blocked = remember(document, draft.tag) { document.blockedMembers(tag ?: draft.tag.trim()) }
        if (kind == PolicyPicker.Default) {
            val groups = state?.groups
            if (groups == null) {
                OverlayDialog(show = true, title = stringResource(Res.string.policy_group_default),
                    onDismissRequest = { picker = null }) {
                    val failure = state?.groupsError
                    if (failure == null) InfiniteProgressIndicator()
                    else Text(failure.resolve(), color = colorScheme.error)
                }
                return@let
            }
            DefaultMemberDialog(
                currentTag = tag ?: draft.tag.trim(),
                draft = draft,
                blocked = blocked,
                groups = groups,
                currentMembers = { document.currentMembers(draft, it) },
                onDismiss = { picker = null },
                onApply = { updated ->
                    change { updated }
                    picker = null
                },
            )
            return@let
        }
        PolicyChoicesDialog(
            kind = kind,
            selected = if (members) draft.outbounds else draft.providers,
            choices = if (members) document.memberTags.filterNot(blocked::contains) else document.providerChoices,
            onDismiss = { picker = null },
            onApply = { next ->
                if (members) change { current ->
                    current.copy(
                        outbounds = next,
                        defaultMember = current.defaultMember.takeUnless { it in current.outbounds && it !in next }.orEmpty(),
                    )
                } else change { it.copy(providers = next) }
                picker = null
            },
        )
    }
}

@Composable
private fun PolicyField(
    label: StringResource, value: String, enabled: Boolean, first: Boolean = false, onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = if (first) 12.dp else 0.dp, end = 12.dp, bottom = 12.dp),
    )
}

@Composable
private fun PolicyPickerPreference(kind: PolicyPicker, count: Int, enabled: Boolean, onClick: () -> Unit) {
    ArrowPreference(
        title = stringResource(kind.title),
        summary = if (count == 0) stringResource(Res.string.policy_group_no_sources)
            else stringResource(Res.string.policy_group_selected_count, count),
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun PolicyChoicesDialog(
    kind: PolicyPicker,
    selected: List<String>,
    choices: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>) -> Unit,
) {
    var checked by rememberSaveable(kind, selected) { mutableStateOf(ArrayList(selected)) }
    val entries = (choices + selected).distinct()
    OverlayDialog(show = true, title = stringResource(kind.title), onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (entries.isEmpty()) {
                Text(stringResource(Res.string.policy_group_no_choices), color = colorScheme.onSurfaceVariantSummary)
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp).weight(1f, fill = false), overscrollEffect = null) {
                    items(entries, key = { it }) { choice ->
                        CheckboxPreference(
                            title = choice,
                            checked = choice in checked,
                            insideMargin = PaddingValues(vertical = 12.dp),
                            onCheckedChange = { value ->
                                checked = ArrayList(if (value) checked + choice else checked - choice)
                            },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = onDismiss)
                AppDialogButton(
                    stringResource(Res.string.common_done), modifier = Modifier.weight(1f),
                    role = DialogActionRole.Primary, onClick = { onApply(checked) },
                )
            }
        }
    }
}

@Composable
private fun DefaultMemberDialog(
    currentTag: String,
    draft: PolicyGroupDraft,
    blocked: Set<String>,
    groups: List<PolicyGroup>,
    currentMembers: (List<PolicyGroup>) -> Set<String>,
    onDismiss: () -> Unit,
    onApply: (PolicyGroupDraft) -> Unit,
) {
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var choice by rememberSaveable(source) { mutableStateOf(draft.defaultMember) }
    val current = remember(groups) { currentMembers(groups) }
    val others = remember(groups) { groups.filterNot { it.tag == currentTag } }
    val group = others.find { it.tag == source }
    val entries = remember(group, current) {
        val members = group?.items?.map { it.tag } ?: current.toList()
        (listOf("") + members).distinct().filterNot { it.isNotEmpty() && it in blocked }
    }
    val updated = draft.withDefault(choice, current)
    OverlayDialog(show = true, title = stringResource(Res.string.policy_group_default), onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OverlayDropdownPreference(
                title = stringResource(Res.string.routing_policy_group),
                items = listOf(currentTag.ifEmpty { stringResource(Res.string.policy_current_group) }) + others.map { it.tag },
                selectedIndex = others.indexOf(group) + 1,
                enabled = others.isNotEmpty(),
                insideMargin = PaddingValues(0.dp),
                onSelectedIndexChange = { source = others.getOrNull(it - 1)?.tag },
            )
            key(group?.tag) {
                LazyColumn(Modifier.heightIn(max = 360.dp).weight(1f, fill = false), overscrollEffect = null) {
                    items(entries, key = { it }) { member ->
                        BasicComponent(
                            title = member.ifEmpty { stringResource(Res.string.policy_group_default_auto) },
                            insideMargin = PaddingValues(vertical = 12.dp),
                            onClick = { choice = member },
                            endActions = {
                                if (choice == member) Icon(MiuixIcons.Symbol.Ok.toImageVector(), null, tint = colorScheme.primary)
                            },
                        )
                    }
                }
            }
            if (updated.outbounds != draft.outbounds) Text(stringResource(Res.string.policy_default_add_member), color = colorScheme.onSurfaceVariantSummary)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = onDismiss)
                AppDialogButton(stringResource(Res.string.common_confirm), modifier = Modifier.weight(1f),
                    role = DialogActionRole.Primary, onClick = { onApply(updated) })
            }
        }
    }
}

@Composable
private fun policyTypeLabel(type: String): String = when (type) {
    "selector" -> stringResource(Res.string.policy_type_selector)
    "urltest" -> stringResource(Res.string.policy_type_urltest)
    "loadbalance" -> stringResource(Res.string.policy_type_loadbalance)
    else -> type
}
