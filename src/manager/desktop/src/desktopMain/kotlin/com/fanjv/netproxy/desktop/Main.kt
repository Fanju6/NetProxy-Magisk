package com.fanjv.netproxy.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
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
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.config.ReleasePackage
import com.fanjv.netproxy.core.config.downloadRelease
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.module.LocalHostEnvironment
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.feature.theme.presentation.storedTheme
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.app_name
import com.fanjv.netproxy.shared.resources.netproxy_icon_artwork
import java.awt.Desktop
import java.awt.FileDialog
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
    Window(
        onCloseRequest = ::exitApplication,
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
                installer = remember { desktopInstaller(::exitApplication) },
                windowChrome = { WindowsTitleBar(parent) },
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

private fun desktopInstaller(exit: () -> Unit): ReleaseInstaller? {
    val target = when {
        System.getProperty("os.name").startsWith("Windows") -> ReleasePackage.Windows
        File("/var/lib/dpkg/info/netproxy.list").isFile -> ReleasePackage.Debian
        File("/usr/bin/rpm").isFile -> ReleasePackage.Rpm
        else -> return null
    }
    return ReleaseInstaller(target.platform) { release, progress ->
        downloadRelease(release, target, File(System.getProperty("java.io.tmpdir")), progress) { file ->
            Desktop.getDesktop().open(file)
        }
        // 交接成功后释放安装目录中的运行库，由系统安装器请求授权。
        exit()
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
