package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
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
    var pendingEnabled by remember { mutableStateOf<Boolean?>(null) }
    var pendingRoutes by remember { mutableStateOf<Boolean?>(null) }
    val enabled = pendingEnabled ?: (current?.enabled == true)
    val showDetails = enabled && current?.editable == true
    val status = if (showDetails && current?.enabled == true)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.userMessage()
                failed = true
                launch { snackbar.showSnackbar(message, withDismissAction = true) }
            } finally {
                pendingEnabled = null
                pendingRoutes = null
                busy = false
            }
        }
    }
    LaunchedEffect(model) { run(model::load) }
    val title = stringResource(Res.string.tailnet_title)
    SettingsList(title, back, { AppSnackbarHost(snackbar) },
        verticalArrangement = if (showDetails && status == null) CenterListNotice else Arrangement.Top) {
        if (current == null && !failed) return@SettingsList
        groupedCardSection("tailnet", { stringResource(Res.string.settings_section_general) }, buildList {
            if (current == null) {
                add(CardItem("retry") {
                    ArrowPreference(stringResource(Res.string.activity_refresh), onClick = { run(model::load) })
                })
                return@buildList
            }
            add(CardItem("enabled") {
                SwitchPreference(
                    title = stringResource(Res.string.tailnet_enable),
                    summary = if (current.editable) null else stringResource(Res.string.tailnet_custom),
                    checked = enabled, enabled = current.editable,
                    onCheckedChange = { value -> run {
                        pendingEnabled = value
                        model.change(value, false)
                    } },
                )
            })
            if (showDetails) {
                add(CardItem("routes") {
                    SwitchPreference(
                        title = stringResource(Res.string.tailnet_routes),
                        summary = stringResource(Res.string.tailnet_routes_hint),
                        checked = pendingRoutes ?: current.acceptRoutes,
                        onCheckedChange = { value -> run {
                            pendingRoutes = value
                            model.change(true, value)
                        } },
                    )
                })
                add(CardItem("hostname") {
                    ArrowPreference(title = stringResource(Res.string.tailnet_hostname),
                        summary = current.hostname.ifEmpty { stringResource(Res.string.tailnet_default_name) },
                        onClick = { if (!busy) editor = TailnetField.Hostname })
                })
            }
        }, titleTopPadding = firstSectionTitleTopPadding)
        if (!showDetails) return@SettingsList
        if (status == null) {
            item("tailnet:loading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = pageListBottomGap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InfiniteProgressIndicator(Modifier.size(20.dp))
                    Text(stringResource(Res.string.tailnet_loading), style = textStyles.body2,
                        color = colorScheme.onSurfaceVariantSummary)
                }
            }
            return@SettingsList
        }
        when (status.state) {
            "Running" -> groupedCardSection("devices", {
                status.network.ifBlank { stringResource(Res.string.tailnet_devices) }
            }, buildList {
                status.self?.let { self ->
                    add(CardItem("self") { DeviceRow(self, local = true) { device = self } })
                }
                status.peers.forEachIndexed { index, peer ->
                    add(CardItem("peer:$index") { DeviceRow(peer) { device = peer } })
                }
                if (isEmpty()) add(CardItem("empty") { BasicComponent(title = stringResource(Res.string.tailnet_empty)) })
            })
            "NeedsLogin" -> groupedCardSection("login", { stringResource(Res.string.tailnet_sign_in) }, listOf(
                CardItem("browser") {
                    if (status.authUrl.startsWith("https://login.tailscale.com/")) {
                        val error = stringResource(Res.string.tailnet_browser_error)
                        ArrowPreference(title = stringResource(Res.string.tailnet_login),
                            summary = stringResource(Res.string.tailnet_auth), enabled = !busy, onClick = {
                                try { uri.openUri(status.authUrl) } catch (_: Exception) {
                                    scope.launch { snackbar.showSnackbar(error, withDismissAction = true) }
                                }
                            })
                    } else {
                        ArrowPreference(title = stringResource(Res.string.tailnet_prepare),
                            enabled = !busy, onClick = { run { model.session(true) } })
                    }
                },
                CardItem("key") {
                    ArrowPreference(title = stringResource(Res.string.tailnet_key_login),
                        summary = if (status.keyAuth) stringResource(Res.string.tailnet_key_failed) else null,
                        enabled = !busy, onClick = { editor = TailnetField.Key })
                },
            ))
            else -> groupedCardItems("status", listOf(CardItem("state") {
                when (status.state) {
                    "ServiceStopped" -> ArrowPreference(
                        title = stringResource(Res.string.tailnet_start), summary = stringResource(Res.string.service_stopped),
                        enabled = !busy, onClick = { run(model::start) })
                    "NeedsMachineAuth" -> BasicComponent(title = stringResource(Res.string.tailnet_approval))
                    "NeedsTailnetLock" -> BasicComponent(title = stringResource(Res.string.tailnet_lock))
                    "Stopped" -> BasicComponent(title = stringResource(Res.string.tailnet_paused))
                    else -> ArrowPreference(
                        title = stringResource(Res.string.tailnet_unavailable), summary = stringResource(Res.string.activity_refresh),
                        onClick = { run(model::load) })
                }
            }), outerTopPadding = 12.dp)
        }
        if (status.state in listOf("Running", "NeedsMachineAuth", "NeedsTailnetLock")) {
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
        AppBottomSheet(true, stringResource(Res.string.tailnet_device_details), { device = null }) {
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
private fun DeviceRow(device: TailDevice, local: Boolean = false, select: () -> Unit) {
    val label = if (local) stringResource(Res.string.tailnet_self) else ""
    val state = stringResource(if (device.online) Res.string.tailnet_online else Res.string.tailnet_offline)
    ArrowPreference(title = device.title, summary = listOf(label, state, device.os, device.ips.firstOrNull().orEmpty())
        .filter(String::isNotBlank).joinToString(" · "), onClick = select)
}
