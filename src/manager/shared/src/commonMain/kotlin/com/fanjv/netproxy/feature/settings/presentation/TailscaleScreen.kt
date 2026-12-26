package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.core.editor.input.plainTextClipEntry
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.routing.model.Tailnet
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles

private enum class TailnetField { Hostname, Key }

@Composable
internal fun TailscaleScreen(model: TailscaleViewModel, back: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val current = settings
    val status = if (current?.enabled == true && current.editable)
        model.status.collectAsStateWithLifecycle(null).value else null
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val copied = stringResource(Res.string.apps_copied)
    val scope = rememberCoroutineScope()
    val snackbar = rememberAppSnackbarHostState()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<TailDevice?>(null) }
    var logout by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<TailnetField?>(null) }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                failed = false
            } catch (e: Exception) {
                val message = e.userMessage()
                failed = true
                launch { snackbar.showSnackbar(message, withDismissAction = true) }
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(model) { run(model::load) }
    val title = stringResource(Res.string.tailnet_title)
    SettingsList(title, back, { AppSnackbarHost(snackbar) }) {
        groupedCardSection("tailnet", { stringResource(Res.string.settings_section_general) }, buildList {
            if (current == null && failed) {
                add(CardItem("retry") {
                    ArrowPreference(stringResource(Res.string.activity_refresh), onClick = { run(model::load) })
                })
                return@buildList
            }
            add(CardItem("enabled") {
                SwitchPreference(
                    title = stringResource(Res.string.tailnet_enable),
                    summary = stringResource(if (current?.editable == false) Res.string.tailnet_custom else Res.string.tailnet_hint),
                    checked = current?.enabled == true, enabled = current?.editable == true && !busy,
                    onCheckedChange = { enabled -> run { model.change(enabled, false) } },
                )
            })
            if (current?.enabled == true && current.editable) {
                add(CardItem("hostname") {
                    ArrowPreference(title = stringResource(Res.string.tailnet_hostname),
                        summary = current.hostname.ifEmpty { stringResource(Res.string.tailnet_default_name) },
                        enabled = !busy, onClick = { editor = TailnetField.Hostname })
                })
                add(CardItem("routes") {
                    SwitchPreference(
                        title = stringResource(Res.string.tailnet_routes),
                        summary = stringResource(Res.string.tailnet_routes_hint),
                        checked = current.acceptRoutes, enabled = !busy,
                        onCheckedChange = { subnets -> run { model.change(true, subnets) } },
                    )
                })
            }
        }, titleTopPadding = firstSectionTitleTopPadding)
        if (current?.enabled != true || !current.editable) return@SettingsList
        val canLogin = status?.state in listOf("NeedsLogin", "Starting", "Stopped")
        groupedCardSection("local", { status?.network?.ifBlank { null } ?: stringResource(Res.string.tailnet_self) }, listOfNotNull(
            CardItem("status") {
                when {
                    status?.state == "ServiceStopped" -> ArrowPreference(
                        title = stringResource(Res.string.tailnet_start), summary = stringResource(Res.string.service_stopped),
                        enabled = !busy, onClick = { run(model::start) })
                    status?.state == "NeedsLogin" && status.authUrl.startsWith("https://login.tailscale.com/") -> {
                        val error = stringResource(Res.string.tailnet_browser_error)
                        ArrowPreference(title = stringResource(Res.string.tailnet_login),
                            summary = stringResource(Res.string.tailnet_auth), enabled = !busy, onClick = {
                                try { uri.openUri(status.authUrl) } catch (_: Exception) {
                                    scope.launch { snackbar.showSnackbar(error, withDismissAction = true) }
                                }
                            })
                    }
                    // 退出登录后内核会保持 Starting，等待主动请求新的登录链接。
                    canLogin -> ArrowPreference(
                        title = stringResource(Res.string.tailnet_prepare), enabled = !busy,
                        summary = if (status?.state == "Starting") stringResource(Res.string.tailnet_connecting) else null,
                        onClick = { run { model.session(true) } })
                    status?.self != null && status.state == "Running" -> DeviceRow(status.self) { device = status.self }
                    status?.state == "Unavailable" -> ArrowPreference(
                        title = stringResource(Res.string.tailnet_unavailable), summary = stringResource(Res.string.activity_refresh),
                        onClick = { run(model::load) })
                    else -> BasicComponent(title = stringResource(when (status?.state) {
                        "NeedsMachineAuth" -> Res.string.tailnet_approval
                        "NeedsTailnetLock" -> Res.string.tailnet_lock
                        else -> Res.string.tailnet_connecting
                    }))
                }
            },
            if (canLogin) CardItem("key") {
                ArrowPreference(title = stringResource(Res.string.tailnet_key_login),
                    summary = if (status?.state == "NeedsLogin" && status.keyAuth) stringResource(Res.string.tailnet_key_failed) else null,
                    enabled = !busy, onClick = { editor = TailnetField.Key })
            } else null,
        ))
        if (status?.state == "Running") {
            groupedCardSection("peers", { stringResource(Res.string.tailnet_devices) },
                status.peers.mapIndexed { index, peer ->
                    CardItem("peer:$index") { DeviceRow(peer) { device = peer } }
                }.ifEmpty { listOf(CardItem("empty") { BasicComponent(title = stringResource(Res.string.tailnet_empty)) }) })
        }
        if (status?.state in listOf("Running", "NeedsMachineAuth", "NeedsTailnetLock")) {
            groupedCardItems("session", listOf(CardItem("logout") {
                BasicComponent(title = stringResource(Res.string.tailnet_logout),
                    titleColor = BasicComponentDefaults.titleColor(colorScheme.error),
                    enabled = !busy, onClick = { logout = true })
            }), outerTopPadding = 12.dp)
        }
    }
    editor?.let { field ->
        if (current != null) TailnetInput(field, current.hostname, { editor = null }) { value ->
            editor = null
            run {
                when (field) {
                    TailnetField.Hostname -> model.change(true, current.acceptRoutes, value)
                    TailnetField.Key -> model.session(true, value)
                }
            }
        }
    }
    device?.let { peer ->
        AppBottomSheet(true, stringResource(Res.string.tailnet_addresses), { device = null }) {
            AppContentCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                for (address in (peer.ips + peer.dns).filter(String::isNotBlank)) {
                    BasicComponent(title = address,
                        summary = if (address == peer.dns) "MagicDNS" else if (':' in address) "IPv6" else "IPv4", onClick = {
                        device = null
                        scope.launch {
                            try {
                                clipboard.setClipEntry(plainTextClipEntry(address))
                                snackbar.showSnackbar(copied)
                            } catch (e: Exception) { snackbar.showSnackbar(e.userMessage()) }
                        }
                    })
                }
            }
        }
    }
    if (logout) AppDialog(true, stringResource(Res.string.tailnet_logout), stringResource(Res.string.tailnet_logout_hint),
        onDismissRequest = { logout = false }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppDialogButton(stringResource(Res.string.common_cancel), { logout = false }, Modifier.weight(1f))
            AppDialogButton(stringResource(Res.string.common_confirm), {
                logout = false
                run { model.session(false) }
            }, Modifier.weight(1f), role = DialogActionRole.Destructive)
        }
    }
}

@Composable
private fun TailnetInput(field: TailnetField, hostname: String, dismiss: () -> Unit, submit: (String) -> Unit) {
    val secret = field == TailnetField.Key
    var input by remember(field) { mutableStateOf(if (secret) "" else hostname) }
    val value = input.trim()
    val valid = if (secret) value.startsWith("tskey-auth-") && value.length in 12..4096 && value.none(Char::isWhitespace)
        else Tailnet.validHostname(value)
    val title = stringResource(if (secret) Res.string.tailnet_key_login else Res.string.tailnet_hostname)
    AppBottomSheet(true, title, dismiss) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTextField(value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(),
                label = if (secret) "tskey-auth-…" else stringResource(Res.string.tailnet_default_name),
                colors = dialogTextFieldColors(!valid && value.isNotEmpty()), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
            Text(stringResource(if (secret) Res.string.tailnet_key_hint else Res.string.tailnet_hostname_hint),
                style = textStyles.footnote1, color = colorScheme.onSurfaceVariantSummary)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(stringResource(Res.string.common_cancel), dismiss, Modifier.weight(1f))
                AppDialogButton(stringResource(Res.string.common_confirm), { submit(value) }, Modifier.weight(1f),
                    role = DialogActionRole.Primary, enabled = valid && (secret || value != hostname))
            }
        }
    }
}

@Composable
private fun DeviceRow(device: TailDevice, select: () -> Unit) {
    val state = stringResource(if (device.online) Res.string.tailnet_online else Res.string.tailnet_offline)
    ArrowPreference(title = device.title, summary = listOf(state, device.os, device.ips.firstOrNull().orEmpty())
        .filter(String::isNotBlank).joinToString(" · "), onClick = select)
}
