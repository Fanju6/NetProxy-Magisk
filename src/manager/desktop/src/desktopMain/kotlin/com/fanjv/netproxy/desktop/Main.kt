package com.fanjv.netproxy.desktop

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fanjv.netproxy.ManagerSession
import com.fanjv.netproxy.NetProxyApp
import com.fanjv.netproxy.core.api.ConnectionStore
import com.fanjv.netproxy.core.api.LocalHttpTransport
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.module.LocalHostEnvironment
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.logs.presentation.LogReportActions
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.feature.theme.presentation.ThemeControls
import com.fanjv.netproxy.feature.theme.presentation.ThemeUiState
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.app_name
import com.fanjv.netproxy.shared.resources.log_saved
import com.fanjv.netproxy.shared.resources.netproxy_icon_artwork
import com.fanjv.netproxy.shared.resources.tray_exit
import com.fanjv.netproxy.shared.resources.tray_panel
import com.fanjv.netproxy.shared.resources.tray_show
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.SystemTray
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.util.prefs.Preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

fun main() = application {
    val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val state = rememberWindowState(width = minOf(1060, screen.width).dp, height = minOf(760, screen.height).dp)
    val title = stringResource(Res.string.app_name)
    val icon = painterResource(Res.drawable.netproxy_icon_artwork)
    val hasTray = remember { SystemTray.isSupported() }
    var visible by remember { mutableStateOf(true) }
    if (hasTray) {
        val restore = { visible = true }
        LaunchedEffect(state.isMinimized) {
            if (state.isMinimized) {
                // 部分窗口管理器会在重新显示时还原隐藏前的最小化标记。
                visible = false
                state.isMinimized = false
            }
        }
        Tray(icon = icon, tooltip = title, onAction = restore) {
            Item(stringResource(Res.string.tray_show), onClick = restore)
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Item(stringResource(Res.string.tray_panel), onClick = {
                    try {
                        Desktop.getDesktop().browse(URI("https://www.netproxy.store/panel/"))
                    } catch (_: java.io.IOException) {
                        restore()
                    }
                })
            }
            Separator()
            Item(stringResource(Res.string.tray_exit), onClick = ::exitApplication)
        }
    }
    Window(
        onCloseRequest = { if (hasTray) visible = false else exitApplication() },
        visible = visible,
        state = state,
        title = title,
        icon = icon,
    ) {
        val preferences = remember { Preferences.userRoot().node("NetProxy/desktop") }
        val appearance = remember {
            ThemeControls(runCatching {
                Json.decodeFromString<ThemeUiState>(preferences.get("appearance", "{}"))
            }.getOrDefault(ThemeUiState())) { preferences.put("appearance", Json.encodeToString(it)) }
        }
        val display = remember { PolicyDisplayPreferences(preferences::getInt, preferences::putInt) }
        val scope = rememberCoroutineScope()
        val connections = remember {
            ConnectionStore(
                readContent = { preferences.get("apiConnection", null) },
                persistContent = { preferences.put("apiConnection", it); preferences.flush() },
            )
        }
        val api = remember { NetProxyApiClient(LocalHttpTransport(connections), scope) }
        val access = remember { HostAccessViewModel(LocalHostEnvironment(api), scope) }
        val parent = window
        val version = System.getProperty("netproxy.client.version", "")
        LifecycleResumeEffect(access) {
            access.refresh()
            onPauseOrDispose { }
        }
        ManagerSession(api, scope) { models ->
            NetProxyApp(
                models = models,
                access = access,
                appearance = appearance,
                display = display,
                version = version,
                readConnection = { withContext(Dispatchers.IO) { connections.read() ?: ApiConnection.Default } },
                filePicker = { nodes ->
                    { group ->
                        pickFile(parent, FileDialog.LOAD)?.let { file ->
                            nodes.importFile(group) { withContext(Dispatchers.IO) { readNodeFile(file) } }
                        }
                    }
                },
                reportActions = { feedback ->
                    val saved = stringResource(Res.string.log_saved)
                    LogReportActions(save = {
                        pickFile(parent, FileDialog.SAVE, "NetProxy_Logs.tar.gz")?.let { file ->
                            scope.launch {
                                try {
                                    api.download("/diagnostics/export", mapOf("manager_version" to version), file)
                                    feedback(saved, false)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    feedback(error.userMessage(), true)
                                }
                            }
                        }
                    })
                },
            )
        }
    }
}

private fun pickFile(parent: java.awt.Frame, mode: Int, suggested: String? = null): File? {
    val dialog = FileDialog(parent, "", mode)
    return try {
        dialog.file = suggested
        dialog.isVisible = true
        dialog.files.firstOrNull()
    } finally {
        dialog.dispose()
    }
}

private fun readNodeFile(file: File): String {
    val limit = 32 * 1024 * 1024
    val bytes = file.inputStream().use { it.readNBytes(limit + 1) }
    require(bytes.size <= limit)
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
}
