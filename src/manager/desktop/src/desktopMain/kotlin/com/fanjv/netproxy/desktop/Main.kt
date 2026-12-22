package com.fanjv.netproxy.desktop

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
import com.fanjv.netproxy.RefreshOnResume
import com.fanjv.netproxy.reportActions
import com.fanjv.netproxy.feature.catalog.data.readNodeFile
import com.fanjv.netproxy.NetProxyApp
import com.fanjv.netproxy.core.api.ConnectionStore
import com.fanjv.netproxy.core.api.LocalHttpTransport
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.module.LocalHostEnvironment
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.feature.theme.presentation.storedTheme
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.app_name
import com.fanjv.netproxy.shared.resources.netproxy_icon_artwork
import com.fanjv.netproxy.shared.resources.tray_exit
import com.fanjv.netproxy.shared.resources.tray_show
import java.awt.FileDialog
import java.awt.SystemTray
import java.io.File
import java.util.prefs.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

fun main() = application {
    val screen = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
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
            storedTheme(preferences.get("appearance", null)) { preferences.put("appearance", it) }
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
        val version = remember { System.getProperty("netproxy.client.version", "") }
        access.RefreshOnResume(keepActiveInBackground = true)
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
                            nodes.importFile(group) { readNodeFile(file::inputStream) }
                        }
                    }
                },
                reportActions = { feedback ->
                    models.reportActions(scope, version, feedback) { pickFile(parent, FileDialog.SAVE, it) }
                },
                keepActiveInBackground = true,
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
