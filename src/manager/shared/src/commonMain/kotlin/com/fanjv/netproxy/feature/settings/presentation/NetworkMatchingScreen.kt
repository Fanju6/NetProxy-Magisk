package com.fanjv.netproxy.feature.settings.presentation

import com.fanjv.netproxy.core.ui.component.LocalHostAvailability
import top.yukonga.miuix.kmp.icon.symbol.Wlan
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private data class WifiEditor(val original: String?)

@Composable
fun NetworkMatchingScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ready = state.hasLoaded && !state.requiresReload
    val wifi = state.wifi
    val whitelist = wifi.mode == "whitelist"
    val commitOnLeave = rememberCommitOnLeave(viewModel::requestWifiFlush)
    val leave: () -> Unit = { commitOnLeave(onBack) }
    val scroll = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val backdrop = rememberBlurBackdrop()
    var editor by remember { mutableStateOf<WifiEditor?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    fun openEditor(original: String? = null) {
        editor = WifiEditor(original)
        showEditor = true
    }

    PlatformBackHandler(!showEditor && (state.hasPendingWifi || state.isSaving || state.requiresReload)) { leave() }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    val entries = listOf(
        DropdownEntry(items = listOf(
            DropdownItem(
                text = stringResource(Res.string.proxy_mode_on), enabled = ready, selected = ready && wifi.enabled,
                onClick = { viewModel.setWifiEnabled(true) },
            ),
            DropdownItem(
                text = stringResource(Res.string.proxy_mode_off), enabled = ready, selected = ready && !wifi.enabled,
                onClick = { viewModel.setWifiEnabled(false) },
            ),
        )),
        DropdownEntry(items = listOf(
            DropdownItem(text = stringResource(Res.string.settings), enabled = ready, children = listOf(
                DropdownItem(
                    text = stringResource(Res.string.wifi_ssid_mode_blacklist), selected = !whitelist,
                    onClick = { viewModel.setWifiSsidMode("blacklist") },
                ),
                DropdownItem(
                    text = stringResource(Res.string.wifi_ssid_mode_whitelist), selected = whitelist,
                    onClick = { viewModel.setWifiSsidMode("whitelist") },
                ),
                DropdownItem(
                    text = stringResource(Res.string.proxy_on_non_wifi), selected = wifi.proxyOnNonWifi,
                    onClick = { viewModel.setProxyOnNonWifi(!wifi.proxyOnNonWifi) },
                ),
            )),
        )),
        DropdownEntry(items = listOf(
            DropdownItem(
                text = stringResource(Res.string.wifi_add),
                enabled = ready,
                onClick = { openEditor() },
            ),
        )),
    )
    ManagerMenu(entries, stringResource(Res.string.more_actions)) { moreButton ->
        val layoutDirection = LocalLayoutDirection.current
        Scaffold(topBar = {
            BlurredBar(backdrop) {
                AppTopAppBar(
                    title = stringResource(Res.string.network_matching),
                    scrollBehavior = scroll,
                    contentOffset = { if (listState.canScrollBackward) -1f else scroll.state.heightOffset },
                    navigationIcon = { BackIconButton(onClick = leave) },
                    actions = { moreButton() },
                )
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().scrollEndHaptic()
                        .appBarOverscroll(scroll).nestedScroll(scroll.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        start = padding.calculateStartPadding(layoutDirection),
                        end = padding.calculateEndPadding(layoutDirection),
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
                    overscrollEffect = null,
                ) {
                    when {
                        !state.hasLoaded -> item("status") {
                            ContentStatus(
                                PaddingValues(0.dp), stringResource(Res.string.network_read_failed),
                                loading = state.error.isBlank(), modifier = Modifier.fillParentMaxHeight(),
                            )
                        }
                        else -> {
                            if (state.error.isNotBlank()) item("error") {
                                Text(state.error, Modifier.padding(14.dp), color = MiuixTheme.colorScheme.error)
                            }
                            if (state.requiresReload) item("reload") {
                                TextButton(stringResource(Res.string.routing_reload_draft), onClick = viewModel::discardWifiAndReload)
                            }
                            if (wifi.ssids.isEmpty() && state.error.isBlank() && !state.requiresReload) item("empty") {
                                Column(
                                    Modifier.fillParentMaxHeight().fillMaxWidth().padding(horizontal = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                                ) {
                                    Text(
                                        stringResource(Res.string.wifi_empty_title),
                                        style = MiuixTheme.textStyles.body1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        stringResource(Res.string.wifi_empty_hint),
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            if (wifi.ssids.isNotEmpty()) item("list-title") {
                                SmallTitle(
                                    stringResource(if (whitelist) Res.string.wifi_whitelist_title else Res.string.wifi_blacklist_title),
                                    insideMargin = PaddingValues(start = 26.dp, top = firstSectionTitleTopPadding, end = 26.dp, bottom = 8.dp),
                                )
                            }
                            items(wifi.ssids, key = { "ssid:$it" }) { name ->
                                AppContentCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
                                    ArrowPreference(
                                        title = name,
                                        enabled = ready,
                                        holdDownState = showEditor && editor?.original == name,
                                        startAction = {
                                            Icon(MiuixIcons.Symbol.Wlan.toImageVector(), null, Modifier.padding(end = 12.dp))
                                        },
                                        onClick = { openEditor(name) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    editor?.let { editing ->
        AppDialog(
            show = showEditor,
            title = stringResource(if (editing.original == null) Res.string.wifi_add else Res.string.wifi_edit),
            insideMargin = DpSize(0.dp, 24.dp),
            onDismissRequest = { showEditor = false },
            onDismissFinished = { editor = null },
        ) {
            val save: (List<String>) -> Unit = {
                viewModel.setWifiSsids(it)
                showEditor = false
            }
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(if (maxHeight < 360.dp) 8.dp else 12.dp)) {
                    if (editing.original == null) {
                        AddWifiNames(
                            current = wifi.ssids, ready = ready, loadCandidates = if (LocalHostAvailability.current?.platform in listOf("android", "windows")) viewModel::savedWifiNetworks else null,
                            onDismiss = { showEditor = false }, onSave = save,
                        )
                    } else {
                        EditWifiName(
                            original = editing.original, current = wifi.ssids, ready = ready,
                            onDismiss = { showEditor = false }, onSave = save,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.AddWifiNames(
    current: List<String>,
    ready: Boolean,
    loadCandidates: (suspend () -> List<String>)?,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var candidates by remember { mutableStateOf<Result<List<String>>?>(null) }

    LaunchedEffect(Unit) {
        candidates = try {
            Result.success(loadCandidates?.invoke().orEmpty())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    LaunchedEffect(query) { listState.scrollToItem(0) }

    val configured = remember(current) { current.toSet() }
    val available = remember(candidates, configured) { candidates?.getOrNull().orEmpty().toSet() - configured }
    val choices = remember(available, selected, query) {
        (available + selected).filter { it.contains(query, ignoreCase = true) }
    }
    // 搜索词只筛选列表，用户勾选手动输入项后才会写入该名称。
    val manualName = query.takeIf { it.isNotEmpty() && it !in configured && it !in available && it !in selected }

    fun toggle(name: String, checked: Boolean) {
        selected = if (checked) selected + name else selected - name
    }

    GlassTextField(
        value = query,
        onValueChange = { query = it },
        label = stringResource(Res.string.wifi_search),
        colors = dialogTextFieldColors(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { query = "" }) {
                    Icon(MiuixIcons.Symbol.Close1.toImageVector(), stringResource(Res.string.wifi_search_clear))
                }
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
        overscrollEffect = null,
    ) {
        when {
            candidates == null -> item("loading") {
                Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
            candidates?.isFailure == true -> item("failure") {
                WifiDialogMessage(stringResource(Res.string.wifi_saved_failed))
            }
            choices.isEmpty() -> item("empty") {
                WifiDialogMessage(stringResource(
                    if (query.isEmpty()) Res.string.wifi_saved_empty else Res.string.wifi_search_empty,
                ))
            }
        }
        items(choices, key = { "ssid:$it" }) { name ->
            CheckboxPreference(
                title = name,
                summary = if (name in available) null else stringResource(Res.string.wifi_add_manual),
                checked = name in selected,
                enabled = ready,
                insideMargin = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                onCheckedChange = { toggle(name, it) },
            )
        }
        if (manualName != null) {
            if (validWifiName(manualName)) item("manual") {
                CheckboxPreference(
                    title = manualName,
                    summary = stringResource(Res.string.wifi_add_manual),
                    checked = false,
                    enabled = ready,
                    insideMargin = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    onCheckedChange = { toggle(manualName, it) },
                )
            } else item("invalid") {
                WifiDialogMessage(stringResource(Res.string.wifi_invalid_name), error = true)
            }
        }
    }
    WifiDialogActions(
        confirm = if (selected.isEmpty()) stringResource(Res.string.common_add)
            else stringResource(Res.string.wifi_add_selected, selected.size),
        enabled = ready && selected.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = { onSave((current + selected).distinct()) },
    )
}

@Composable
private fun EditWifiName(
    original: String,
    current: List<String>,
    ready: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var name by remember(original) { mutableStateOf(original) }
    val invalid = name.isNotEmpty() && !validWifiName(name)
    GlassTextField(
        value = name,
        onValueChange = { name = it },
        label = stringResource(Res.string.wifi_name),
        colors = dialogTextFieldColors(invalid),
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    )
    if (invalid) WifiDialogMessage(stringResource(Res.string.wifi_invalid_name), error = true)
    AppDialogButton(
        stringResource(Res.string.common_delete),
        role = DialogActionRole.Destructive,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        enabled = ready,
        onClick = { onSave(current - original) },
    )
    WifiDialogActions(
        confirm = stringResource(Res.string.save_text),
        enabled = ready && name.isNotEmpty() && !invalid,
        onDismiss = onDismiss,
        onConfirm = { onSave(current.map { if (it == original) name else it }.distinct()) },
    )
}

@Composable
private fun WifiDialogMessage(message: String, error: Boolean = false) {
    Text(
        message,
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        style = MiuixTheme.textStyles.footnote1,
        color = if (error) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
private fun WifiDialogActions(confirm: String, enabled: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = onDismiss)
        AppDialogButton(
            confirm, modifier = Modifier.weight(1f), enabled = enabled,
            role = DialogActionRole.Primary, onClick = onConfirm,
        )
    }
}

private fun validWifiName(name: String): Boolean = name.encodeToByteArray().size in 1..32 && name.none { it.isISOControl() }
