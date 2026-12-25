package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.yukonga.miuix.kmp.preference.SwitchPreference
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.config.OfficialRelease
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference

private data class ResetRequest(val target: String, val title: String, val revision: String)

@Composable
internal fun ModuleSettingsScreen(
    viewModel: SettingsViewModel,
    back: () -> Unit,
    installer: ReleaseInstaller?,
    connect: () -> Unit,
) {
    val host = LocalHostAvailability.current
    val snackbar = rememberAppSnackbarHostState()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf<ResetRequest?>(null) }
    val localInstaller = installer?.takeIf { it.platform == host?.platform }
    var release by remember(host?.build, host?.platform) { mutableStateOf<OfficialRelease?>(null) }
    var checking by remember { mutableStateOf(false) }
    var offer by remember(host?.build, host?.platform) { mutableStateOf(false) }
    val restored = stringResource(Res.string.module_restored)
    val ready = !busy && host?.available == true
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val autoStart = host?.available == true && host.capabilities?.autoStart == true
    var api by remember { mutableStateOf<SettingsViewModel.HostApi?>(null) }
    LaunchedEffect(autoStart) { if (autoStart) viewModel.refresh(includeWifi = false) }
    LaunchedEffect(settings.error) {
        if (settings.error.isNotBlank()) snackbar.showSnackbar(settings.error, withDismissAction = true)
    }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                launch { snackbar.showSnackbar(e.userMessage(), withDismissAction = true) }
            } finally {
                busy = false
            }
        }
    }

    SettingsList(stringResource(Res.string.module_management), back, { AppSnackbarHost(snackbar) }) {
        groupedCardSection("host", { stringResource(Res.string.settings_section_general) }, listOfNotNull(
            if (!autoStart) null else CardItem("autoStart") {
                SwitchPreference(title = stringResource(Res.string.auto_start),
                    summary = stringResource(Res.string.auto_start_summary), checked = settings.autoStartEnabled,
                    enabled = ready && settings.hasLoaded && !settings.isSaving && !settings.isLoading,
                    onCheckedChange = viewModel::setAutoStartEnabled)
            },
            CardItem("connect") {
                ArrowPreference(title = stringResource(Res.string.module_api_connection), enabled = !busy, onClick = connect)
            },
            CardItem("api") {
                ArrowPreference(title = stringResource(Res.string.host_api), enabled = ready,
                    onClick = { run { api = viewModel.readApi() } })
            },
            CardItem("check") {
                val current = host?.build
                val latest = release
                ArrowPreference(
                    title = stringResource(Res.string.module_latest),
                    summary = when {
                        checking -> stringResource(Res.string.module_checking)
                        latest == null -> host?.version?.takeIf { it.isNotBlank() }
                        current == null -> latest.tag
                        current >= latest.build -> stringResource(Res.string.module_current)
                        else -> stringResource(Res.string.module_available, latest.tag)
                    },
                    enabled = ready, onClick = {
                        run {
                            checking = true
                            try {
                                val update = viewModel.latestRelease()
                                release = update
                                offer = localInstaller != null && current != null && update.build > current
                            } finally {
                                checking = false
                            }
                        }
                    },
                )
            },
            CardItem("releases") {
                ArrowPreference(title = stringResource(Res.string.module_releases),
                    onClick = { uri.openUri("https://github.com/NetProxy-Project/NetProxy/releases/latest") })
            }
        ), titleTopPadding = firstSectionTitleTopPadding)

        groupedCardSection("restore", { stringResource(Res.string.module_restore) }, listOf(
            "singbox/config.json" to Res.string.singbox_main_config,
            "inbound" to Res.string.inbound_settings,
            "netproxy/wifi" to Res.string.network_matching,
        ).map { (target, label) ->
            CardItem(target) {
                val title = stringResource(label)
                ArrowPreference(title = title, enabled = ready, onClick = {
                    run { request = ResetRequest(target, title, viewModel.resetRevision(target)) }
                })
            }
        })
    }
    val update = release
    if (offer && update != null && localInstaller != null) {
        ReleaseDialog(update, localInstaller) { message ->
            offer = false
            if (message != null) scope.launch { snackbar.showSnackbar(message, withDismissAction = true) }
        }
    }
    api?.let { previous ->
        ApiConnectionDialog(true, { previous.connection() }, { viewModel.saveApi(previous, it) },
            editHost = true, onDismiss = { api = null })
    }
    request?.let { pending ->
        AppDialog(true, title = stringResource(Res.string.module_restore), onDismissRequest = { request = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.module_reset_confirm, pending.title))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = { request = null })
                    AppDialogButton(stringResource(Res.string.common_confirm), modifier = Modifier.weight(1f),
                        role = DialogActionRole.Destructive, enabled = ready, onClick = {
                            request = null
                            run {
                                if (viewModel.reset(pending.target, pending.revision)) scope.launch { snackbar.showSnackbar(restored) }
                            }
                        })
                }
            }
        }
    }
}

@Composable
private fun ReleaseDialog(release: OfficialRelease, installer: ReleaseInstaller, dismiss: (String?) -> Unit) {
    val android = installer.platform == "android"
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    val saved = stringResource(Res.string.module_saved)
    val failed = stringResource(Res.string.module_update_failed)
    if (downloading) {
        LaunchedEffect(release) {
            try {
                installer.install(release) { progress = it }
                dismiss(if (android) saved else null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                dismiss(failed)
            }
        }
    }
    AppDialog(true, title = stringResource(Res.string.module_available, release.tag),
        summary = stringResource(if (android) Res.string.module_install_android else Res.string.module_install_desktop),
        onDismissRequest = { dismiss(null) }) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (downloading) {
                LinearProgressIndicator(progress = { progress / 100f })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f),
                    onClick = { dismiss(null) })
                AppDialogButton(
                    if (downloading) "$progress%" else stringResource(
                        if (android) Res.string.dashboard_download else Res.string.common_update
                    ),
                    modifier = Modifier.weight(1f), role = DialogActionRole.Primary, enabled = !downloading,
                    onClick = { downloading = true },
                )
            }
        }
    }
}
