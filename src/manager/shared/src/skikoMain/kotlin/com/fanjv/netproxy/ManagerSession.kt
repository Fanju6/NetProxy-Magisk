package com.fanjv.netproxy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.di.NetProxyViewModelFactory
import com.fanjv.netproxy.feature.apps.data.AppIconCache
import com.fanjv.netproxy.core.api.ModuleDownloadTarget
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.logs.presentation.LogReportActions
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.log_saved
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

// 浏览器切换设备、桌面关闭窗口时，连同页面状态一起释放旧设备的图标缓存。
@Composable
fun ManagerSession(
    api: NetProxyApiClient,
    scope: CoroutineScope,
    delays: PolicyDelayStore? = null,
    content: @Composable (NetProxyViewModelFactory) -> Unit,
) {
    val models = remember { NetProxyViewModelFactory(api, scope, delays = delays) }
    val owner = remember { object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    } }
    DisposableEffect(owner) {
        onDispose {
            owner.viewModelStore.clear()
            AppIconCache.clear()
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { content(models) }
}

@Composable
fun NetProxyViewModelFactory.reportActions(
    scope: CoroutineScope,
    version: String,
    feedback: (String, Boolean) -> Unit,
    destination: (String) -> ModuleDownloadTarget?,
): LogReportActions {
    val saved = stringResource(Res.string.log_saved)
    return LogReportActions(save = {
        destination("NetProxy_Logs.tar.gz")?.let { file ->
            scope.launch {
                try {
                    logs.downloadReport(file, version)
                    feedback(saved, false)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    feedback(error.userMessage(), true)
                }
            }
        }
    })
}
