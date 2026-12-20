package com.fanjv.netproxy.core.di

import android.content.Context
import com.fanjv.netproxy.core.api.ConnectionStore
import com.fanjv.netproxy.core.api.LocalHttpTransport
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleConnection
import com.fanjv.netproxy.core.module.AndroidModuleEnvironment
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
    private val connections = ConnectionStore(appContext)
    private val api = ModuleApiClient(LocalHttpTransport(connections))
    val moduleEnvironment = AndroidModuleEnvironment(appContext, api)
    val logRepository = LogRepository(api, appContext)
    val nodeImportStore = NodeImportStore(appContext)
    val appearance = ThemePreferenceStore(preferences("settings")).controls()
    val display = preferences("node_display").let { store ->
        PolicyDisplayPreferences(store::getInt) { key, value -> store.edit().putInt(key, value).apply() }
    }
    val viewModelFactory = NetProxyViewModelFactory(
        api,
        scope = MainScope(),
        localAddresses = moduleEnvironment.localAddresses,
        delays = preferences("policy_delays").let { store ->
            PolicyDelayStore(
                { store.getString("history", null) },
                { store.edit().putString("history", it).apply() },
            )
        },
        logs = logRepository,
    )
    val serviceRepository get() = viewModelFactory.service

    suspend fun readConnection() = withContext(Dispatchers.IO) { connections.read() ?: ModuleConnection.Default }

    private fun preferences(name: String) = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
}
