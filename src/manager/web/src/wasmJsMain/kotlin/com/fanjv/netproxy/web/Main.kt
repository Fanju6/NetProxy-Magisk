@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeViewport
import androidx.lifecycle.compose.LifecycleStartEffect
import com.fanjv.netproxy.ManagerSession
import com.fanjv.netproxy.reportActions
import com.fanjv.netproxy.feature.theme.presentation.storedTheme
import com.fanjv.netproxy.NetProxyApp
import com.fanjv.netproxy.core.api.BrowserModuleTransport
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.api.ModuleDownloadTarget
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.module.HostAvailability
import com.fanjv.netproxy.core.module.HostEnvironment
import com.fanjv.netproxy.core.config.ManagerPreferences
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.service_status
import com.fanjv.netproxy.web.resources.Res as WebRes
import com.fanjv.netproxy.web.resources.netproxy_ui
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.awaitPendingResourceStateLoads
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
fun main() {
    ComposeViewport(
        viewportContainerId = "netproxy",
        configure = { enableBrowserWindowInsets = true },
    ) {
        val version = remember { clientVersion() }
        val appearance = remember { storedTheme(readPreference("appearance")) { writePreference("appearance", it) } }
        val preferences = remember { ManagerPreferences(
            { key, fallback -> readPreference("node-display-$key")?.toIntOrNull() ?: fallback },
            { key, value -> writePreference("node-display-$key", value.toString()) },
        ) }
        val environment = remember { BrowserHostEnvironment() }
        val scope = rememberCoroutineScope()
        val access = remember { HostAccessViewModel(environment, scope) }
        // 可见的内嵌 WebView 可能要等用户触摸才获得焦点。
        LifecycleStartEffect(access) {
            access.refresh()
            onStopOrDispose { }
        }

        // 首次排版前优先使用内置字体。资源失败或加载过慢时仍能打开管理器。
        val textStyles = browserTextStyles()
        var resourcesReady by remember { mutableStateOf(false) }
        if (!resourcesReady) {
            // 让 Compose 按当前语言读取首屏词条，复用同一份文案文件。
            stringResource(Res.string.service_status)
            LaunchedEffect(Unit) {
                withTimeoutOrNull(1_000) { awaitPendingResourceStateLoads() }
                resourcesReady = true
            }
            return@ComposeViewport
        }

        // 切换设备时整体释放旧会话。旧请求即使延迟完成，也只持有原设备的传输对象。
        val transport = environment.transport
        key(transport) {
            val session = rememberCoroutineScope()
            val api = remember { NetProxyApiClient(transport, session) }
            ManagerSession(api, session) { models ->
                NetProxyApp(
                    models = models,
                    access = access,
                    appearance = appearance,
                    preferences = preferences,
                    version = version,
                    readConnection = { environment.connection },
                    filePicker = { nodes ->
                        { group -> chooseNodeFile { file -> nodes.importFile(group) { readNodeFile(file) } } }
                    },
                    reportActions = { models.reportActions(session, version, it, ::ModuleDownloadTarget) },
                    textStyles = textStyles,
                    remote = true,
                )
            }
        }
    }
}

private class BrowserHostEnvironment : HostEnvironment {
    var transport by mutableStateOf(BrowserModuleTransport())
        private set
    var connection = ApiConnection.Default.let { default ->
        runCatching { default.copy(address = readPreference("api-address") ?: default.address).validate() }.getOrDefault(default)
    }
        private set

    override suspend fun availability() = HostAvailability.fromInfo(transport.reconnect(connection))

    override suspend fun reconnect(candidate: ApiConnection): HostAvailability {
        val next = if (candidate == connection) transport else BrowserModuleTransport()
        val availability = HostAvailability.fromInfo(next.reconnect(candidate))
        connection = candidate
        transport = next
        writePreference("api-address", connection.address)
        return availability
    }
}

@Composable
private fun browserTextStyles(): top.yukonga.miuix.kmp.theme.TextStyles {
    val font = Font(WebRes.font.netproxy_ui)
    val styles = MiuixTheme.textStyles
    return remember(styles, font) {
        val family = FontFamily(font)
        styles.copy(
            main = styles.main.copy(fontFamily = family),
            paragraph = styles.paragraph.copy(fontFamily = family),
            body1 = styles.body1.copy(fontFamily = family),
            body2 = styles.body2.copy(fontFamily = family),
            button = styles.button.copy(fontFamily = family),
            footnote1 = styles.footnote1.copy(fontFamily = family),
            footnote2 = styles.footnote2.copy(fontFamily = family),
            headline1 = styles.headline1.copy(fontFamily = family),
            headline2 = styles.headline2.copy(fontFamily = family),
            subtitle = styles.subtitle.copy(fontFamily = family),
            title1 = styles.title1.copy(fontFamily = family),
            title2 = styles.title2.copy(fontFamily = family),
            title3 = styles.title3.copy(fontFamily = family),
            title4 = styles.title4.copy(fontFamily = family),
        )
    }
}

@JsFun("""(key) => { try { return localStorage.getItem('netproxy-' + key); } catch (_) { return null; } }""")
private external fun readPreference(key: String): String?

@JsFun("""(key, value) => { try { localStorage.setItem('netproxy-' + key, value); } catch (_) {} }""")
private external fun writePreference(key: String, value: String)

@JsFun("""() => document.querySelector('meta[name="netproxy-version"]')?.content ?? ''""")
private external fun clientVersion(): String
