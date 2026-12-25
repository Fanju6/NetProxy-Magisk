package com.fanjv.netproxy.core.di

import android.content.Context
import androidx.core.content.edit
import com.fanjv.netproxy.core.api.androidConnectionStore
import com.fanjv.netproxy.core.api.LocalHttpTransport
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.module.LocalHostEnvironment
import com.fanjv.netproxy.core.module.ServiceRepository
import com.fanjv.netproxy.feature.logs.data.LogRepository
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.feature.theme.presentation.storedTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

internal class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val connections = androidConnectionStore(appContext)
    private val api = NetProxyApiClient(LocalHttpTransport(connections))
    val serviceRepository = ServiceRepository(api)

    // 系统可单独唤起磁贴，界面依赖等到打开管理器再创建。
    val moduleEnvironment by lazy { LocalHostEnvironment(api) }
    val logRepository by lazy { LogRepository(api, appContext) }
    val appearance by lazy {
        val store = preferences("settings")
        storedTheme(store.getString("appearance", null)) { store.edit { putString("appearance", it) } }
    }
    val display by lazy {
        val store = preferences("node_display")
        PolicyDisplayPreferences(store::getInt) { key, value -> store.edit { putInt(key, value) } }
    }
    val viewModelFactory by lazy {
        val store = preferences("policy_delays")
        NetProxyViewModelFactory(
            api, scope = MainScope(), service = serviceRepository, logs = logRepository,
            delays = PolicyDelayStore(
                { store.getString("history", null) },
                { store.edit { putString("history", it) } },
            ),
        )
    }

    suspend fun readConnection() = withContext(Dispatchers.IO) { connections.read() ?: ApiConnection.Default }

    private fun preferences(name: String) = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
}
