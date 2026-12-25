package com.fanjv.netproxy.feature.inbound.presentation

import com.fanjv.netproxy.core.ui.component.PlatformBackHandler
import com.fanjv.netproxy.core.ui.component.platformUiActions
import com.fanjv.netproxy.core.ui.component.platformSystemLabel
import org.jetbrains.compose.resources.StringResource
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.dialogTextFieldColors
import top.yukonga.miuix.kmp.glass.GlassTextField
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.feature.inbound.data.*
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.layerBackdrop
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import com.fanjv.netproxy.core.ui.component.AppDropdown as OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private enum class InputKind { Text, List, Ports, Number, Duration, Cidr, RuleSet, Interface, Mac }
private data class FieldEdit(
    val path: String,
    val label: String,
    val value: String,
    val kind: InputKind = InputKind.List,
    val excludeKey: String? = null,
    val mode: String = "all",
    val backend: String = "",
    val revision: String? = null,
    val values: List<String> = emptyList()
)

@Composable
fun InboundSettingsScreen(
    onBack: () -> Unit,
    bottomPadding: Dp = 0.dp,
    viewModel: InboundViewModel
) {
    val capabilities = LocalHostAvailability.current?.capabilities
    val tunOnly = capabilities?.tunOnly == true
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val platform = platformUiActions()
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    var editing by remember { mutableStateOf<FieldEdit?>(null) }
    var showField by remember { mutableStateOf(false) }
    var showDraft by remember { mutableStateOf(false) }
    var reviewingDraft by remember { mutableStateOf<InboundDraft?>(null) }
    var applyingField by remember { mutableStateOf<String?>(null) }
    val enabled = state.hasConfiguration
    LaunchedEffect(state.applyingField) {
        applyingField = null
        if (state.applyingField != null) {
            delay(1_000)
            applyingField = state.applyingField
        }
    }
    val commitOnLeave = rememberCommitOnLeave(viewModel::requestFlush)
    val commitAction = rememberCommitAction(viewModel::flush)
    val leave: () -> Unit = { commitOnLeave(onBack) }
    PlatformBackHandler(enabled = !showField && state.pendingBackend == null && !showDraft &&
        (state.hasPendingChanges || state.isSaving)) { leave() }
    fun openField(field: FieldEdit) {
        if (!state.editable) return
        editing = field.copy(backend = state.backend, revision = state.snapshot?.partitions?.get(state.backend)?.revision)
        showField = true
    }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    TopBarMoreMenu(
        contentDescription = stringResource(Res.string.more_actions),
        actions = listOfNotNull(
            TopBarMenuAction(stringResource(Res.string.restart_core), enabled = state.editable, onClick = viewModel::restart),
            if (tunOnly) null else TopBarMenuAction(stringResource(Res.string.ebpf_diagnostics), enabled = state.hasConfiguration && !state.isDiagnosing, onClick = viewModel::diagnose),
            TopBarMenuAction(stringResource(Res.string.inbound_full_json), enabled = state.editable,
                onClick = { commitAction { navigator.push(Route.JsonEdit("inbound")) } })
        ),
    ) { moreButton ->
    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(Res.string.inbound_settings),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = { BackIconButton(onClick = leave) },
                    actions = {
                        if (applyingField == "restart") {
                            CircularProgressIndicator(Modifier.padding(end = 8.dp), size = 20.dp, strokeWidth = 2.dp)
                        }
                        moreButton()
                    }
                )
            }
        },
    ) { padding ->
        Box(Modifier.then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            if (state.snapshot == null && !state.hasPendingChanges) {
                ContentStatus(padding, stringResource(Res.string.inbound_read_failed), loading = state.isInitialLoading)
            } else LazyColumn(
                modifier = Modifier.fillMaxHeight().scrollEndHaptic().overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection).padding(horizontal = 12.dp),
                contentPadding = padding,
                overscrollEffect = null
            ) {
                if (state.error.isNotBlank() || state.errorCode.isNotBlank()) item("error") {
                    val error = when (state.errorCode) {
                        "config.conflict" -> stringResource(Res.string.inbound_conflict)
                        "inbound.not_confirmed" -> stringResource(Res.string.inbound_apply_unconfirmed)
                        "inbound.restart_required" -> stringResource(Res.string.inbound_restart_required)
                        else -> state.error
                    }
                    Text(
                        error,
                        modifier = Modifier.padding(14.dp),
                        color = colorScheme.error
                    )
                }
                if (state.requiresReload) {
                    item("reload") { TextButton(stringResource(
                        if (state.hasPendingChanges) Res.string.routing_reload_draft else Res.string.inbound_reload),
                        onClick = viewModel::discardAndReload) }
                }
                if (state.canReviewDraft) groupedCardItems("draft", listOf(
                    CardItem("review") {
                        ArrowPreference(title = stringResource(Res.string.inbound_draft),
                            summary = stringResource(Res.string.inbound_draft_hint), onClick = {
                                reviewingDraft = state.draftForReview()
                                showDraft = true
                            })
                    }
                ))
                if (state.snapshot != null) {
                    groupedCardSection("general", { stringResource(Res.string.inbound_general) }, (listOfNotNull(
                        CardItem("backend") {
                            if (tunOnly) BasicComponent(title = stringResource(Res.string.inbound_backend), summary = "TUN")
                            else OverlayDropdownPreference(
                                title = stringResource(Res.string.inbound_backend),
                                items = listOf("eBPF", "TUN"),
                                selectedIndex = if (state.backend == "tun") 1 else 0,
                                enabled = enabled,
                                onSelectedIndexChange = { viewModel.requestBackend(if (it == 1) "tun" else "ebpf") }
                            )
                        },
                        if (capabilities?.appProxy != true) null else CardItem("root_policy") {
                            val policies = listOf("default", "include", "exclude")
                            OverlayDropdownPreference(
                                title = stringResource(Res.string.inbound_root_processes),
                                items = listOf(stringResource(Res.string.inbound_root_default),
                                    stringResource(Res.string.inbound_root_include), stringResource(Res.string.inbound_root_exclude)),
                                selectedIndex = policies.indexOf(state.snapshot!!.rootPolicy),
                                enabled = enabled,
                                onSelectedIndexChange = { viewModel.setRootPolicy(policies[it]) }
                            )
                        },
                        if (capabilities?.appProxy != true && capabilities?.processProxy != true) null else CardItem("apps") {
                            ArrowPreference(
                                title = stringResource(Res.string.proxy_apps),
                                summary = when {
                                    LocalHostAvailability.current?.platform == "linux" -> stringResource(Res.string.linux_apps_hint)
                                    capabilities.processProxy -> stringResource(Res.string.desktop_apps_hint)
                                    else -> null
                                },
                                enabled = enabled,
                                onClick = { if (state.editable) commitAction { navigator.push(Route.Apps) } }
                            )
                        }
                    ) + if (state.snapshot?.status?.requiresBackendSwitch(state.backend) == true) listOf(
                        CardItem("apply_backend") {
                            ArrowPreference(
                                title = stringResource(Res.string.inbound_apply_backend),
                                summary = stringResource(Res.string.inbound_restart_required),
                                enabled = enabled,
                                onClick = { viewModel.requestBackend(state.backend) }
                            )
                        }
                    ) else emptyList()).withProgress(applyingField), titleTopPadding = firstSectionTitleTopPadding)
                    if (!tunOnly && state.backend == "ebpf") {
                        ebpfForm(state.native, enabled, applyingField, viewModel, ::openField)
                    } else {
                        tunForm(state.native, enabled, applyingField, capabilities?.tunFields, viewModel, ::openField)
                    }
                    if (state.choicesError) item("choices_error") {
                        Text(stringResource(Res.string.inbound_choices_failed), Modifier.padding(14.dp))
                    }
                }
                item { Spacer(Modifier.height(80.dp + bottomPadding)) }
            }
        }
    }
    }
    editing?.let { field ->
        FieldDialog(field, state, show = showField, canSave = state.editable,
            onDismiss = { showField = false }, onDismissFinished = { editing = null }, onSave = { value, entries, mode ->
            if (field.excludeKey != null) viewModel.setFilter(field.path, field.excludeKey, mode, entries, field.backend, field.revision)
            else {
                val jsonValue = when (field.kind) {
                    InputKind.Text -> value.takeIf(String::isNotBlank)?.let(::JsonPrimitive)
                    InputKind.Number -> value.takeIf(String::isNotBlank)?.toLong()?.let(::JsonPrimitive)
                    InputKind.Duration -> value.takeIf(String::isNotBlank)?.let {
                        it.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it)
                    }
                    InputKind.Ports -> JsonArray(entries.map { JsonPrimitive(it.toInt()) })
                    else -> stringArray(entries)
                }
                viewModel.setField(field.path, jsonValue, field.backend, field.revision)
            }
            showField = false
        })
    }
    reviewingDraft?.let { draft ->
        val title = stringResource(Res.string.inbound_draft)
        OverlayDialog(show = showDraft, title = title, summary = stringResource(Res.string.inbound_draft_hint),
            onDismissRequest = { showDraft = false }) {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectionContainer {
                    Text(draft.snapshot.content, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
                }
                AppDialogButton(platformSystemLabel("copy"), onClick = {
                    scope.launch { platform.copy(title, draft.snapshot.content) }
                })
                AppDialogButton(stringResource(Res.string.json_discard_changes), role = DialogActionRole.Destructive, onClick = {
                    viewModel.discardDraft()
                    showDraft = false
                })
                AppDialogButton(platformSystemLabel("ok"), modifier = Modifier.fillMaxWidth(),
                    role = DialogActionRole.Primary, onClick = { showDraft = false })
            }
        }
    }
    OverlayDialog(show = state.pendingBackend != null,
        title = stringResource(Res.string.inbound_switch_title), summary = stringResource(Res.string.inbound_switch_warning),
        onDismissRequest = viewModel::cancelBackendSwitch) {
        DialogButtons(viewModel::cancelBackendSwitch, confirmLabel = stringResource(Res.string.common_confirm),
            confirm = viewModel::confirmBackendSwitch)
    }
    OverlayDialog(show = state.diagnostic != null, title = stringResource(Res.string.ebpf_diagnostics),
        onDismissRequest = viewModel::dismissDiagnostic) {
        Column {
            Text(
                state.diagnostic.orEmpty(),
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                style = MiuixTheme.textStyles.body2
            )
            AppDialogButton(platformSystemLabel("ok"), modifier = Modifier.fillMaxWidth(),
                role = DialogActionRole.Primary, onClick = viewModel::dismissDiagnostic)
        }
    }
}

private fun LazyListScope.ebpfForm(
    native: JsonObject, enabled: Boolean, applyingField: String?,
    vm: InboundViewModel, edit: (FieldEdit) -> Unit
) {
    val local = native.objectAt("local")
    val shared = native.objectAt("shared")
    groupedCardSection("ebpf_core", { stringResource(Res.string.ebpf_core_settings) }, listOf(
        CardItem("paths") {
            val selected = if (local.flagAt("enabled") && shared.flagAt("enabled")) 2 else if (shared.flagAt("enabled")) 1 else 0
            OverlayDropdownPreference(
                title = stringResource(Res.string.ebpf_data_paths),
                items = listOf(stringResource(Res.string.ebpf_data_paths_local), stringResource(Res.string.ebpf_data_paths_shared), stringResource(Res.string.ebpf_data_paths_both)),
                selectedIndex = selected, enabled = enabled,
                onSelectedIndexChange = { vm.setDataPaths(listOf("local", "shared", "both")[it]) }
            )
        },
        CardItem("network") {
            val networks = native.listAt("network")
            OverlayDropdownPreference(
                title = stringResource(Res.string.ebpf_network),
                items = listOf(stringResource(Res.string.ebpf_network_all), stringResource(Res.string.ebpf_network_tcp), stringResource(Res.string.ebpf_network_udp)),
                selectedIndex = if (networks == listOf("tcp")) 1 else if (networks == listOf("udp")) 2 else 0,
                enabled = enabled,
                onSelectedIndexChange = { vm.setField("network", if (it == 0) null else JsonPrimitive(if (it == 1) "tcp" else "udp")) }
            )
        }
    ).withProgress(applyingField))
    for ((path, part, title) in listOf(Triple("local", local, Res.string.ebpf_local_settings), Triple("shared", shared, Res.string.ebpf_shared_settings))) {
        val isLocal = path == "local"
        val items = mutableListOf(
            CardItem("$path.data_plane") {
                NativeDropdown(Res.string.ebpf_data_plane, part.ebpfDataPlane(),
                    if (isLocal) LOCAL_EBPF_DATA_PLANES else SHARED_EBPF_DATA_PLANES,
                    listOf(Res.string.ebpf_data_plane_socket_assign,
                        if (isLocal) Res.string.ebpf_data_plane_cgroup else Res.string.ebpf_data_plane_packet_rewrite), enabled) {
                    vm.setEbpfDataPlane(path, it)
                }
            },
            CardItem("$path.dns_mode") {
                NativeDropdown(if (isLocal) Res.string.ebpf_local_dns_mode else Res.string.ebpf_shared_dns_mode,
                    part.ebpfDnsMode(), listOf("hijack", "respect_policy", "off"),
                    listOf(Res.string.ebpf_dns_mode_hijack, Res.string.ebpf_dns_mode_respect_policy, Res.string.ebpf_dns_mode_off), enabled) {
                    vm.setField("$path.dns_mode", JsonPrimitive(it))
                }
            },
            toggleItem("$path.ipv6", if (isLocal) Res.string.ebpf_local_ipv6 else Res.string.ebpf_shared_ipv6,
                part.flagAt("ipv6", true), enabled) { vm.setField("$path.ipv6", JsonPrimitive(it)) },
            toggleItem("$path.bypass_private_address", Res.string.ebpf_bypass_private_address, part.flagAt("bypass_private_address", true), enabled) {
                vm.setField("$path.bypass_private_address", JsonPrimitive(it))
            },
            textItem("$path.bypass_port", if (isLocal) Res.string.ebpf_local_bypass_ports else Res.string.ebpf_shared_bypass_ports, part, enabled, InputKind.Ports, edit),
            textItem("$path.bypass_port_range", if (isLocal) Res.string.ebpf_local_bypass_port_ranges else Res.string.ebpf_shared_bypass_port_ranges, part, enabled, InputKind.List, edit),
            textItem("$path.bypass_rule_set", Res.string.ebpf_bypass_rule_sets, part, enabled, InputKind.RuleSet, edit)
        )
        if (!isLocal) items += listOf(
            textItem("shared.interface", Res.string.ebpf_shared_interfaces, part, enabled, InputKind.Interface, edit),
            textItem("shared.include_source_cidr", Res.string.ebpf_shared_include_source_cidrs, part, enabled, InputKind.Cidr, edit),
            textItem("shared.exclude_source_cidr", Res.string.ebpf_shared_exclude_source_cidrs, part, enabled, InputKind.Cidr, edit),
            textItem("shared.include_mac_address", Res.string.ebpf_shared_include_mac_addresses, part, enabled, InputKind.Mac, edit),
            textItem("shared.exclude_mac_address", Res.string.ebpf_shared_exclude_mac_addresses, part, enabled, InputKind.Mac, edit)
        )
        groupedCardSection("ebpf_$path", { stringResource(title) }, items.withProgress(applyingField))
    }
    groupedCardSection("ebpf_advanced", { stringResource(Res.string.inbound_advanced) }, listOf(
        CardItem("shared.allow_default_upstream_interface") {
            SwitchPreference(title = stringResource(Res.string.ebpf_shared_default_interface),
                summary = stringResource(Res.string.ebpf_shared_default_interface_hint),
                checked = shared.flagAt("allow_default_upstream_interface"), enabled = enabled,
                onCheckedChange = { vm.setField("shared.allow_default_upstream_interface", JsonPrimitive(it)) })
        }
    ).withProgress(applyingField))
}

private fun LazyListScope.tunForm(
    native: JsonObject, enabled: Boolean, applyingField: String?, fields: Set<String>?,
    vm: InboundViewModel, edit: (FieldEdit) -> Unit
) {
    fun supported(item: CardItem) = fields == null || (if (item.key == "ipv6") "address" else item.key) in fields
    groupedCardSection("tun", { stringResource(Res.string.tun_settings) }, listOf(
        CardItem("dns_mode") {
            NativeDropdown(Res.string.tun_dns, native.tunDnsMode(),
                listOf("hijack", "disabled", "native"),
                listOf(Res.string.ebpf_dns_mode_hijack, Res.string.tun_dns_disabled, Res.string.tun_dns_native),
                enabled, selectableCount = 2) { vm.setField("dns_mode", JsonPrimitive(it)) }
        },
        CardItem("ipv6") {
            SwitchPreference(title = stringResource(Res.string.tun_ipv6), summary = stringResource(Res.string.tun_ipv6_hint),
                checked = native.listAt("address").any { ':' in it }, enabled = enabled, onCheckedChange = vm::setTunIpv6)
        },
        filterItem("include_interface", "exclude_interface", Res.string.tun_interfaces, native, enabled, InputKind.Interface, edit),
        textItem("route_exclude_address", Res.string.tun_exclude_addresses, native, enabled, InputKind.Cidr, edit),
        textItem("route_exclude_address_set", Res.string.tun_exclude_rule_sets, native, enabled, InputKind.RuleSet, edit),
        CardItem("auto_redirect") {
            SwitchPreference(title = stringResource(Res.string.tun_auto_redirect),
                summary = stringResource(Res.string.tun_auto_redirect_hint),
                checked = native.flagAt("auto_redirect"), enabled = enabled,
                onCheckedChange = { vm.setField("auto_redirect", JsonPrimitive(it)) })
        },
        CardItem("strict_route") {
            SwitchPreference(title = stringResource(Res.string.tun_strict_route), summary = stringResource(Res.string.tun_strict_route_hint),
                checked = native.flagAt("strict_route"), enabled = enabled,
                onCheckedChange = { vm.setField("strict_route", JsonPrimitive(it)) })
        }
    ).filter(::supported).withProgress(applyingField))
    groupedCardSection("tun_advanced", { stringResource(Res.string.inbound_advanced) }, listOf(
        textItem("address", Res.string.tun_address, native, enabled, InputKind.Cidr, edit),
        textItem("interface_name", Res.string.tun_interface_name, native, enabled, InputKind.Text, edit),
        textItem("mtu", Res.string.tun_mtu, native, enabled, InputKind.Number, edit),
        textItem("udp_timeout", Res.string.tun_udp_timeout, native, enabled, InputKind.Duration, edit),
        textItem("route_address", Res.string.tun_route_address, native, enabled, InputKind.Cidr, edit),
        textItem("route_address_set", Res.string.tun_route_rule_sets, native, enabled, InputKind.RuleSet, edit),
        filterItem("include_mac_address", "exclude_mac_address", Res.string.tun_mac, native, enabled, InputKind.Mac, edit)
    ).filter(::supported).withProgress(applyingField))
}

private fun List<CardItem>.withProgress(applyingField: String?) = map { preference ->
    CardItem(preference.key) {
        Box {
            Column(content = preference.content)
            if (applyingField == preference.key) {
                val description = stringResource(Res.string.inbound_applying)
                LinearProgressIndicator(
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp)
                        .semantics { stateDescription = description },
                    height = 2.dp
                )
            }
        }
    }
}

private fun toggleItem(key: String, title: StringResource, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) =
    CardItem(key) { SwitchPreference(title = stringResource(title), checked = checked, enabled = enabled, onCheckedChange = change) }
private fun textItem(path: String, title: StringResource, native: JsonObject, enabled: Boolean, kind: InputKind, edit: (FieldEdit) -> Unit) =
    CardItem(path) {
        val label = stringResource(title)
        val scalar = kind in setOf(InputKind.Text, InputKind.Number, InputKind.Duration)
        val values = if (scalar) emptyList() else native.listAt(path.substringAfterLast('.'))
        val value = if (scalar) native.textAt(path.substringAfterLast('.')) else values.joinToString("\n")
        ArrowPreference(label, summary = value.ifBlank { stringResource(Res.string.not_set) }, enabled = enabled,
            onClick = { edit(FieldEdit(path, label, value, kind, values = values)) })
    }

private fun filterItem(include: String, exclude: String, title: StringResource, native: JsonObject, enabled: Boolean, kind: InputKind, edit: (FieldEdit) -> Unit) =
    CardItem(include) {
        val mode = native.filterMode(include, exclude)
        val values = native.listAt(if (mode == "exclude") exclude else include)
        val value = values.joinToString("\n")
        val label = stringResource(title)
        val summary = when (mode) {
            "include" -> stringResource(Res.string.inbound_filter_include)
            "exclude" -> stringResource(Res.string.inbound_filter_exclude)
            else -> stringResource(Res.string.inbound_filter_all)
        }
        ArrowPreference(label, summary = listOf(summary, value).filter(String::isNotBlank).joinToString(": "),
            enabled = enabled, onClick = { edit(FieldEdit(include, label, value, kind, exclude, mode, values = values)) })
    }

@Composable
private fun NativeDropdown(
    title: StringResource, value: String, values: List<String>, labels: List<StringResource>, enabled: Boolean,
    selectableCount: Int = values.size, change: (String) -> Unit
) {
    val visibleValues = values.take(selectableCount).let { if (value in it) it else it + value }
    OverlayDropdownPreference(
        title = stringResource(title),
        items = visibleValues.map { candidate -> labels.getOrNull(values.indexOf(candidate))?.let { stringResource(it) } ?: candidate },
        selectedIndex = visibleValues.indexOf(value).coerceAtLeast(0), enabled = enabled,
        onSelectedIndexChange = { if (it < selectableCount) change(visibleValues[it]) }
    )
}

@Composable
private fun FieldDialog(field: FieldEdit, state: InboundUiState, show: Boolean, canSave: Boolean,
    onDismiss: () -> Unit, onDismissFinished: () -> Unit, onSave: (String, List<String>, String) -> Unit) {
    var value by remember(field) { mutableStateOf(field.value) }
    var listInput by remember(field) { mutableStateOf(InboundListInput(field.values)) }
    val isList = field.kind !in setOf(InputKind.Text, InputKind.Number, InputKind.Duration)
    var mode by remember(field) { mutableStateOf(field.mode) }
    var invalid by remember(field) { mutableStateOf(false) }
    val candidates = when (field.kind) {
        InputKind.Interface -> LocalHostAvailability.current?.interfaces.orEmpty()
        InputKind.RuleSet -> state.ruleSets
        else -> emptyList()
    }
    val hint = when {
        field.path.endsWith("bypass_port_range") -> Res.string.settings_hint_port_ranges
        field.path.endsWith("bypass_rule_set") -> Res.string.settings_hint_rule_sets
        else -> when (field.kind) {
            InputKind.Cidr -> Res.string.settings_hint_cidrs
            InputKind.Mac -> Res.string.settings_hint_macs
            InputKind.Interface -> Res.string.settings_hint_interfaces
            InputKind.RuleSet -> Res.string.settings_hint_rule_sets
            InputKind.Ports -> Res.string.settings_hint_ports
            InputKind.Duration -> Res.string.tun_udp_timeout_hint
            else -> Res.string.value_label
        }
    }
    OverlayDialog(show = show, title = stringResource(Res.string.modify_label, field.label),
        insideMargin = DpSize(0.dp, 24.dp),
        onDismissRequest = onDismiss, onDismissFinished = onDismissFinished) {
        BoxWithConstraints(Modifier.heightIn(max = 520.dp)) {
            val compact = maxHeight < 360.dp
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                if (field.excludeKey != null) {
                    OverlayDropdownPreference(
                        title = stringResource(Res.string.inbound_filter_mode),
                        items = listOf(stringResource(Res.string.inbound_filter_all), stringResource(Res.string.inbound_filter_include), stringResource(Res.string.inbound_filter_exclude)),
                        selectedIndex = listOf("all", "include", "exclude").indexOf(mode),
                        insideMargin = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                        onSelectedIndexChange = { mode = listOf("all", "include", "exclude")[it] }
                    )
                }
                GlassTextField(colors = dialogTextFieldColors(invalid), value = if (isList) listInput.text else value, onValueChange = {
                    if (isList) listInput = listInput.withText(it) else value = it
                    invalid = false
                },
                    label = stringResource(Res.string.value_label),
                    singleLine = !isList,
                    maxLines = if (!isList) 1 else if (compact || candidates.isNotEmpty()) 3 else 6,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
                if (hint != Res.string.value_label) {
                    val help = stringResource(hint) + if (field.kind == InputKind.RuleSet) "\n" + stringResource(Res.string.tun_rule_set_hint) else ""
                    Text(help, Modifier.padding(horizontal = 24.dp),
                        style = MiuixTheme.textStyles.footnote2, color = colorScheme.onSurfaceVariantSummary)
                }
                if (candidates.isNotEmpty()) LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(candidates, key = { it }, contentType = { "candidate" }) { candidate ->
                        CheckboxPreference(
                            title = candidate, checked = candidate in listInput.values,
                            checkboxLocation = CheckboxLocation.End,
                            insideMargin = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            onCheckedChange = { checked ->
                                listInput = listInput.withSelection(candidate, checked)
                                invalid = false
                            }
                        )
                    }
                }
                if (invalid) Text(stringResource(Res.string.inbound_invalid_value), Modifier.padding(horizontal = 24.dp), color = colorScheme.error)
                DialogButtons(onDismiss, enabled = canSave, modifier = Modifier.padding(horizontal = 24.dp),
                    confirmLabel = stringResource(Res.string.save_text)) {
                    val entries = listInput.entries().let { values ->
                        if (field.kind in setOf(InputKind.Ports, InputKind.Cidr, InputKind.Mac) || field.path.endsWith("bypass_port_range")) {
                            values.map(String::trim).filter(String::isNotEmpty).distinct()
                        } else values
                    }
                    val scalarValue = value.trim()
                    invalid = when {
                        field.excludeKey != null && mode != "all" && entries.isEmpty() -> true
                        field.kind == InputKind.Number -> scalarValue.isNotBlank() && scalarValue.toLongOrNull()?.let { it in 0..4294967295L } != true
                        field.kind == InputKind.Ports -> entries.any { it.toIntOrNull()?.let { number -> number in 0..65535 } != true }
                        field.kind == InputKind.RuleSet && !state.choicesError -> entries.any { it !in state.ruleSets }
                        else -> false
                    }
                    if (!invalid) onSave(scalarValue, entries, mode)
                }
            }
        }
    }
}

@Composable
private fun DialogButtons(cancel: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier,
    confirmLabel: String, confirm: () -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppDialogButton(platformSystemLabel("cancel"), onClick = cancel, modifier = Modifier.weight(1f))
        AppDialogButton(confirmLabel, onClick = confirm, modifier = Modifier.weight(1f),
            enabled = enabled, role = DialogActionRole.Primary)
    }
}
