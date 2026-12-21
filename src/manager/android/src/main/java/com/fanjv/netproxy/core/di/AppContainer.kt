package com.fanjv.netproxy.core.di

import android.content.Context
import com.fanjv.netproxy.core.api.androidConnectionStore
import com.fanjv.netproxy.core.api.LocalHttpTransport
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.module.AndroidHostEnvironment
import com.fanjv.netproxy.feature.catalog.data.NodeImportStore
import com.fanjv.netproxy.feature.logs.data.LogRepository
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.presentation.PolicyDisplayPreferences
import com.fanjv.netproxy.feature.theme.presentation.ThemePreferenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

internal class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val connections = androidConnectionStore(appContext)
    private val api = NetProxyApiClient(LocalHttpTransport(connections))
    val moduleEnvironment = AndroidHostEnvironment(api)
    val logRepository = LogRepository(api, appContext)
    val nodeImportStore = NodeImportStore(appContext)
    val appearance = ThemePreferenceStore(preferences("settings")).controls()
    val display = preferences("node_display").let { store ->
        PolicyDisplayPreferences(store::getInt) { key, value -> store.edit().putInt(key, value).apply() }
    }
    val viewModelFactory = NetProxyViewModelFactory(
        api,
        scope = MainScope(),
        delays = preferences("policy_delays").let { store ->
            PolicyDelayStore(
                { store.getString("history", null) },
                { store.edit().putString("history", it).apply() },
            )
        },
        logs = logRepository,
    )
    val serviceRepository get() = viewModelFactory.service

    suspend fun readConnection() = withContext(Dispatchers.IO) { connections.read() ?: ApiConnection.Default }

    private fun preferences(name: String) = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
}
