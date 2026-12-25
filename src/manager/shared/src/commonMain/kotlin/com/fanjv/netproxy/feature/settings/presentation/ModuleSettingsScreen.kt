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
import com.fanjv.netproxy.core.config.ManagerPreferences
import com.fanjv.netproxy.core.config.OfficialRelease
import com.fanjv.netproxy.core.config.UpdateChannel
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.feature.settings.model.HostApi
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference

private data class ResetRequest(val target: String?, val title: String, val revision: String)

@Composable
internal fun ModuleSettingsScreen(
    viewModel: SettingsViewModel,
    back: () -> Unit,
    preferences: ManagerPreferences,
    installer: ReleaseInstaller?,
    address: String,
    readConnection: suspend () -> ApiConnection,
    disconnect: () -> Unit,
    reconnect: suspend (ApiConnection) -> Unit,
    connect: (ApiConnection?) -> Unit,
) {
    val host = LocalHostAvailability.current
    val snackbar = rememberAppSnackbarHostState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var request by remember(address) { mutableStateOf<ResetRequest?>(null) }
    val localInstaller = installer?.takeIf { it.platform == host?.platform }
    var channel by remember(preferences) { mutableStateOf(preferences.updateChannel) }
    val currentBuild = host?.takeIf { it.available }?.build
    var offer by remember(address, host?.build, host?.platform, channel) { mutableStateOf<OfficialRelease?>(null) }
    var checking by remember(address, currentBuild, host?.platform, channel) { mutableStateOf(false) }
    val restored = stringResource(Res.string.module_restored)
    val clearAll = stringResource(Res.string.module_clear_all)
    val cleared = stringResource(Res.string.module_cleared)
    val ready = !busy && host?.available == true
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val autoStart = host?.available == true && host.capabilities?.autoStart == true
    var api by remember { mutableStateOf<HostApi?>(null) }
    LaunchedEffect(autoStart) { if (autoStart) viewModel.refresh(includeWifi = false) }
    LaunchedEffect(settings.error) {
        if (settings.error.isNotBlank()) snackbar.showSnackbar(settings.error, withDismissAction = true)
    }

    if (checking && currentBuild != null) {
        val upToDate = stringResource(Res.string.module_current)
        LaunchedEffect(Unit) {
            try {
                val update = viewModel.latestRelease(channel)
                if (update.build > currentBuild) offer = update
                else scope.launch { snackbar.showSnackbar(upToDate) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                scope.launch { snackbar.showSnackbar(e.userMessage(), withDismissAction = true) }
            } finally {
                checking = false
            }
        }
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
        if (autoStart) groupedCardSection("host", { stringResource(Res.string.settings_section_general) }, listOf(
            CardItem("autoStart") {
                SwitchPreference(title = stringResource(Res.string.auto_start),
                    summary = stringResource(Res.string.auto_start_summary), checked = settings.autoStartEnabled,
                    enabled = ready && settings.hasLoaded && !settings.isSaving && !settings.isLoading,
                    onCheckedChange = viewModel::setAutoStartEnabled)
            },
        ), titleTopPadding = firstSectionTitleTopPadding)

        groupedCardSection("api", { stringResource(Res.string.api_management) }, listOf(
            CardItem("connect") {
                ArrowPreference(title = stringResource(Res.string.module_api_connection), summary = address,
                    enabled = !busy, onClick = { checking = false; connect(null) })
            },
            CardItem("server") {
                ArrowPreference(title = stringResource(Res.string.host_api), summary = stringResource(Res.string.host_api_summary),
                    enabled = ready, onClick = { run { api = viewModel.readApi() } })
            },
        ), titleTopPadding = if (autoStart) 20.dp else firstSectionTitleTopPadding)

        groupedCardSection("updates", { stringResource(Res.string.module_updates) }, listOf(
            CardItem("channel") {
                AppDropdown(
                    title = stringResource(Res.string.module_channel),
                    items = listOf(stringResource(Res.string.module_stable), stringResource(Res.string.module_nightly)),
                    selectedIndex = channel.ordinal, enabled = !busy,
                    onSelectedIndexChange = {
                        channel = UpdateChannel.entries[it]
                        preferences.updateChannel = channel
                    },
                )
            },
            CardItem("check") {
                ArrowPreference(
                    title = stringResource(Res.string.module_latest),
                    summary = if (checking) stringResource(Res.string.module_checking) else null,
                    enabled = currentBuild != null, onClick = { checking = true },
                )
            },
        ))

        groupedCardSection("restore", { stringResource(Res.string.module_reset) }, listOf(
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
        } + CardItem("clearAll") {
            BasicComponent(
                title = clearAll,
                titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.error),
                enabled = ready && address.isNotBlank() && !settings.isSaving,
                onClick = { run { request = ResetRequest(null, clearAll, viewModel.resetInstance()) } },
            )
        })
    }
    api?.let { original ->
        ApiSettingsSheet(original, save = { value ->
            val current = readConnection()
            val next = original.connectionAfterSave(current, value)
            viewModel.saveApi(original, value)
            if (next != null && confirmConnection(next, reconnect)) null else next ?: current
        }, onDismiss = { retry ->
            api = null
            if (retry != null) connect(retry)
        })
    }
    if (!busy && api == null && request == null) offer?.let { update ->
        ReleaseDialog(update, localInstaller) { message ->
            offer = null
            if (message != null) scope.launch { snackbar.showSnackbar(message, withDismissAction = true) }
        }
    }
    request?.let { pending ->
        val all = pending.target == null
        AppDialog(true, title = if (all) clearAll else stringResource(Res.string.module_restore), onDismissRequest = { request = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (all) stringResource(Res.string.module_clear_confirm, address, ApiConnection.Default.address.removePrefix("http://"))
                    else stringResource(Res.string.module_reset_confirm, pending.title))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = { request = null })
                    AppDialogButton(stringResource(if (all) Res.string.module_clear else Res.string.common_confirm), modifier = Modifier.weight(1f),
                        role = DialogActionRole.Destructive, enabled = ready, onClick = {
                            request = null
                            run {
                                if (pending.target != null) {
                                    if (viewModel.reset(pending.target, pending.revision)) scope.launch { snackbar.showSnackbar(restored) }
                                } else {
                                    val current = readConnection()
                                    viewModel.clearData(pending.revision)
                                    if (current.isLoopback && confirmConnection(ApiConnection.Default, reconnect)) {
                                        viewModel.refresh(includeWifi = false)
                                        scope.launch { snackbar.showSnackbar(cleared) }
                                    } else {
                                        disconnect()
                                        connect(if (current.isLoopback) ApiConnection.Default else current.copy(secret = ""))
                                    }
                                }
                            }
                        })
                }
            }
        }
    }
}

@Composable
private fun ReleaseDialog(release: OfficialRelease, installer: ReleaseInstaller?, dismiss: (String?) -> Unit) {
    val uri = LocalUriHandler.current
    val android = installer?.platform == "android"
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    val saved = stringResource(Res.string.module_saved)
    val failed = stringResource(Res.string.module_update_failed)
    val openFailed = stringResource(Res.string.module_installer_failed)
    if (downloading && installer != null) {
        LaunchedEffect(release) {
            try {
                installer.install(release) { progress = it }
                dismiss(if (android) saved else null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                dismiss(if (!android && progress == 100) openFailed else failed)
            }
        }
    }
    AppDialog(true, title = stringResource(Res.string.module_available, release.displayVersion),
        summary = stringResource(when {
            installer == null -> Res.string.module_open_release
            android -> Res.string.module_install_android
            else -> Res.string.module_install_desktop
        }),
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
                        if (installer == null || android) Res.string.dashboard_download else Res.string.common_update
                    ),
                    modifier = Modifier.weight(1f), role = DialogActionRole.Primary, enabled = !downloading,
                    onClick = {
                        if (installer != null) downloading = true
                        else {
                            val opened = runCatching {
                                uri.openUri("https://github.com/NetProxy-Project/NetProxy/releases/${release.channel.page}")
                            }
                            dismiss(if (opened.isFailure) failed else null)
                        }
                    },
                )
            }
        }
    }
}
