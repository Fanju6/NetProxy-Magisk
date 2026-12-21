@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeViewport
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.fanjv.netproxy.NetProxyApp
import com.fanjv.netproxy.core.api.BrowserModuleTransport
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ModuleConnection
import com.fanjv.netproxy.core.api.ModuleDownloadTarget
import com.fanjv.netproxy.core.di.NetProxyViewModelFactory
import com.fanjv.netproxy.core.module.ModuleAccessViewModel
import com.fanjv.netproxy.core.module.ModuleAvailability
import com.fanjv.netproxy.core.module.ModuleConnectionState
import com.fanjv.netproxy.core.module.ModuleEnvironment
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.apps.data.AppIconCache
import com.fanjv.netproxy.feature.logs.presentation.LogReportActions
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.web.resources.Res as WebRes
import com.fanjv.netproxy.web.resources.netproxy_ui
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(
        viewportContainerId = "netproxy",
        configure = { enableBrowserWindowInsets = true },
    ) {
        val appearance = remember { browserThemeControls() }
        val display = remember { PolicyDisplayPreferences(::readPolicyPreference, ::writePolicyPreference) }
        val environment = remember { BrowserModuleEnvironment() }
        val scope = rememberCoroutineScope()
        val access = remember { ModuleAccessViewModel(environment, scope) }
        // 可见的内嵌 WebView 可能要等用户触摸才获得焦点。
        LifecycleStartEffect(access) {
            access.refresh()
            onStopOrDispose { }
        }

        // 切换设备时整体释放旧会话。旧请求即使延迟完成，也只持有原设备的传输对象。
        val transport = environment.transport
        key(transport) {
            val session = rememberCoroutineScope()
            val api = remember { ModuleApiClient(transport, session) }
            val models = remember { NetProxyViewModelFactory(api, session) }
            val owner = remember { object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            } }
            DisposableEffect(owner) {
                onDispose {
                    owner.viewModelStore.clear()
                    AppIconCache.clear()
                }
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                NetProxyApp(
                    models = models,
                    access = access,
                    appearance = appearance,
                    display = display,
                    version = clientVersion(),
                    readConnection = { environment.connection },
                    filePicker = { nodes ->
                        { group -> chooseNodeFile { file -> nodes.importFile(group) { readNodeFile(file) } } }
                    },
                    reportActions = { browserReportActions(api, it) },
                    textStyles = browserTextStyles(),
                    remote = true,
                )
            }
        }
    }
}

private class BrowserModuleEnvironment : ModuleEnvironment {
    var transport by mutableStateOf(BrowserModuleTransport())
        private set
    var connection = ModuleConnection.Default.let { default ->
        runCatching { default.copy(address = readApiAddress() ?: default.address).validate() }.getOrDefault(default)
    }
        private set

    override suspend fun availability(): ModuleAvailability = try {
        ModuleAvailability.fromInfo(transport.reconnect(connection))
    } catch (error: ModuleApiException) {
        ModuleAvailability(if (error.resultCode == "api.unauthorized") ModuleConnectionState.UNAUTHORIZED else ModuleConnectionState.UNAVAILABLE)
    }

    override suspend fun reconnect(candidate: ModuleConnection): ModuleAvailability {
        val next = if (candidate == connection) transport else BrowserModuleTransport()
        val availability = ModuleAvailability.fromInfo(next.reconnect(candidate))
        connection = candidate
        transport = next
        saveApiAddress(connection.address)
        return availability
    }
}

@Composable
private fun browserReportActions(api: ModuleApiClient, feedback: (String, Boolean) -> Unit): LogReportActions {
    val scope = rememberCoroutineScope()
    val saved = stringResource(Res.string.log_saved)
    return LogReportActions(save = {
        scope.launch {
            try {
                api.download("/diagnostics/export", emptyMap(), ModuleDownloadTarget("NetProxy_Logs.tar.gz"))
                feedback(saved, false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                feedback(error.userMessage(), true)
            }
        }
    })
}

@Composable
private fun browserTextStyles(): top.yukonga.miuix.kmp.theme.TextStyles {
    val family = FontFamily(Font(WebRes.font.netproxy_ui))
    return MiuixTheme.textStyles.run {
        copy(
            main = main.copy(fontFamily = family),
            paragraph = paragraph.copy(fontFamily = family),
            body1 = body1.copy(fontFamily = family),
            body2 = body2.copy(fontFamily = family),
            button = button.copy(fontFamily = family),
            footnote1 = footnote1.copy(fontFamily = family),
            footnote2 = footnote2.copy(fontFamily = family),
            headline1 = headline1.copy(fontFamily = family),
            headline2 = headline2.copy(fontFamily = family),
            subtitle = subtitle.copy(fontFamily = family),
            title1 = title1.copy(fontFamily = family),
            title2 = title2.copy(fontFamily = family),
            title3 = title3.copy(fontFamily = family),
            title4 = title4.copy(fontFamily = family),
        )
    }
}

@JsFun("""() => { try { return localStorage.getItem('netproxy-api-address'); } catch (_) { return null; } }""")
private external fun readApiAddress(): String?

@JsFun("""(address) => { try { localStorage.setItem('netproxy-api-address', address); } catch (_) {} }""")
private external fun saveApiAddress(address: String)

@JsFun("""(key, fallback) => {
    try {
        const value = localStorage.getItem('netproxy-node-display-' + key);
        return value === null || !Number.isInteger(Number(value)) ? fallback : Number(value);
    } catch (_) { return fallback; }
}""")
private external fun readPolicyPreference(key: String, fallback: Int): Int

@JsFun("""(key, value) => { try { localStorage.setItem('netproxy-node-display-' + key, String(value)); } catch (_) {} }""")
private external fun writePolicyPreference(key: String, value: Int)

@JsFun("""() => document.querySelector('meta[name="netproxy-version"]')?.content ?? ''""")
private external fun clientVersion(): String
