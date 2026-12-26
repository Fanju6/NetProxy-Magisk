package com.fanjv.netproxy.core.di

import com.fanjv.netproxy.core.module.HostCapabilities
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.ConfigurationWrites
import com.fanjv.netproxy.core.module.ServiceRepository
import com.fanjv.netproxy.feature.activity.data.ActivityRepository
import com.fanjv.netproxy.feature.activity.presentation.RequestsViewModel
import com.fanjv.netproxy.feature.activity.presentation.UsageViewModel
import com.fanjv.netproxy.feature.apps.data.AppPackageRepository
import com.fanjv.netproxy.feature.apps.data.AppPolicyRepository
import com.fanjv.netproxy.feature.apps.presentation.AppsViewModel
import com.fanjv.netproxy.feature.catalog.data.NodeRepository
import com.fanjv.netproxy.feature.catalog.data.SubscriptionRepository
import com.fanjv.netproxy.feature.catalog.presentation.nodes.CatalogNodesViewModel
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionDetailsViewModel
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionEditorViewModel
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionsViewModel
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardViewModel
import com.fanjv.netproxy.feature.inbound.data.InboundRepository
import com.fanjv.netproxy.feature.inbound.presentation.InboundViewModel
import com.fanjv.netproxy.feature.kernel.presentation.SingBoxConfigViewModel
import com.fanjv.netproxy.feature.logs.data.ModuleLogRepository
import com.fanjv.netproxy.feature.logs.presentation.LogsViewModel
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.data.PolicyRepository
import com.fanjv.netproxy.feature.proxy.presentation.PolicyGroupEditorViewModel
import com.fanjv.netproxy.feature.proxy.presentation.PolicyViewModel
import com.fanjv.netproxy.feature.routing.presentation.RoutingRulesViewModel
import com.fanjv.netproxy.feature.settings.presentation.TailscaleViewModel
import com.fanjv.netproxy.feature.settings.presentation.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** 每个连接会话共享仓库；由导航条目惰性创建并持有各自的 ViewModel。 */
class NetProxyViewModelFactory(
    private val api: NetProxyApiClient,
    scope: CoroutineScope,
    private val delays: PolicyDelayStore? = null,
    internal val logs: ModuleLogRepository = ModuleLogRepository(api),
    val service: ServiceRepository = ServiceRepository(api),
) {
    private val failures = Channel<Exception>(Channel.CONFLATED)
    internal val saveFailures = failures.receiveAsFlow()
    private val writes = ConfigurationWrites(scope) { failures.trySend(it) }
    private val config = ConfigRepository(api, awaitPendingWrites = writes::await)
    private val nodes = NodeRepository(api)
    private val subscriptions = SubscriptionRepository(api)
    private val policy = PolicyRepository(api, config)
    private val activity = ActivityRepository(api, config)
    private val packages = AppPackageRepository(api)

    internal fun dashboard() = CatalogDashboardViewModel(service)
    internal fun nodes() = CatalogNodesViewModel(nodes)
    internal fun policy() = PolicyViewModel(policy, delayStore = delays)
    internal fun policyEditor() = PolicyGroupEditorViewModel(policy)
    internal fun subscriptions() = SubscriptionsViewModel(subscriptions)
    internal fun details() = SubscriptionDetailsViewModel(subscriptions, nodes)
    internal fun subscriptionEditor() = SubscriptionEditorViewModel(subscriptions)
    internal fun apps(desktop: Boolean) = AppsViewModel(AppPolicyRepository(config), packages, writes = writes, desktop = desktop)
    internal fun settings() = SettingsViewModel(config, writes = writes)
    internal fun tailscale() = TailscaleViewModel(api, config, service)
    private fun inboundRepository(capabilities: HostCapabilities?) = InboundRepository(config, service, capabilities)
    internal fun inbound(capabilities: HostCapabilities?) = InboundViewModel(inboundRepository(capabilities), writes = writes)
    internal fun rules() = RoutingRulesViewModel(config, packages)
    internal fun kernel(capabilities: HostCapabilities?) = SingBoxConfigViewModel(config, service, inboundRepository(capabilities))
    internal fun requests() = RequestsViewModel(activity)
    internal fun usage() = UsageViewModel(activity)
    internal fun logs() = LogsViewModel(logs)
}
