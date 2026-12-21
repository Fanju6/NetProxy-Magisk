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
import kotlinx.coroutines.CoroutineScope

// 浏览器切换设备、桌面关闭窗口时，连同页面状态一起释放旧设备的图标缓存。
@Composable
fun ManagerSession(api: NetProxyApiClient, scope: CoroutineScope, content: @Composable (NetProxyViewModelFactory) -> Unit) {
    val models = remember { NetProxyViewModelFactory(api, scope) }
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
