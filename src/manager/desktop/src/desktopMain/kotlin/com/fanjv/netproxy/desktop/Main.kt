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
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.module.HostAvailability
import com.fanjv.netproxy.core.module.ApiConnectionState
import com.fanjv.netproxy.core.module.HostEnvironment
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val isLinux = System.getProperty("os.name") == "Linux"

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
        val environment = remember { DesktopEnvironment(scope) }
        val access = remember { HostAccessViewModel(environment, scope) }
        val parent = window
        val version = System.getProperty("netproxy.client.version", "")
        LifecycleResumeEffect(access) {
            access.refresh()
            onPauseOrDispose { }
        }
        ManagerSession(environment.api, scope) { models ->
            NetProxyApp(
                models = models,
                access = access,
                appearance = appearance,
                display = display,
                version = version,
                readConnection = environment::connection,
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
                                    environment.api.download("/diagnostics/export", mapOf("manager_version" to version), file)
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

private class DesktopEnvironment(scope: CoroutineScope) : HostEnvironment {
    private var manualConnection: ApiConnection? = null
    private var firstProbe = true
    private val store = ConnectionStore({ null }, {})
    val api = NetProxyApiClient(LocalHttpTransport(store), scope)

    suspend fun connection() = manualConnection ?: local() ?: ApiConnection(ApiConnection.Default.address, "")

    private suspend fun local() = withContext(Dispatchers.IO) { readLocalConnection() }

    override suspend fun availability(): HostAvailability {
        val wait = firstProbe
        firstProbe = false
        return try {
            manualConnection?.let { probe(it) } ?: connectLocal(wait)
        } catch (error: ModuleApiException) {
            HostAvailability(if (error.resultCode == "api.unauthorized") ApiConnectionState.UNAUTHORIZED else ApiConnectionState.UNAVAILABLE)
        }
    }

    private suspend fun probe(candidate: ApiConnection): HostAvailability =
        HostAvailability.fromInfo(if (candidate == store.read()) api.get("/info") else api.reconnect(candidate))

    private suspend fun connectLocal(wait: Boolean): HostAvailability {
        val unavailable = ModuleApiException("api.connection_failed", "无法连接本机 NetProxy 后台")
        // 仅首次连接和手动重试等待系统服务就绪，恢复窗口时不阻塞刷新。
        val attempts = if (wait) 40 else 1
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(250)
            val candidate = local() ?: return@repeat
            try {
                return probe(candidate)
            } catch (error: ModuleApiException) {
                if (error.resultCode != unavailable.resultCode) throw error
            }
        }
        throw unavailable
    }

    override suspend fun reconnect(candidate: ApiConnection): HostAvailability {
        val auto = candidate == local() || (candidate.address == ApiConnection.Default.address && candidate.secret.isEmpty())
        val availability = if (auto) connectLocal(true) else probe(candidate)
        manualConnection = candidate.takeUnless { auto }
        return availability
    }
}

private fun readLocalConnection(): ApiConnection? = runCatching {
    val file = if (isLinux) File("/run/netproxy/connection.json")
        else File(System.getenv("ProgramData") ?: return null, "NetProxy/runtime/state/connection.json")
    val bytes = file.inputStream().use { it.readNBytes(4097) }
    require(bytes.size <= 4096)
    val config = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
    val token = config.getValue("secret").jsonPrimitive.content
    require(token.isNotEmpty() && token != ApiConnection.Default.secret)
    ApiConnection("http://" + config.getValue("listen").jsonPrimitive.content, token).validate()
}.getOrNull()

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
