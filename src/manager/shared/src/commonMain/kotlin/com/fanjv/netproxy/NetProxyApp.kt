package com.fanjv.netproxy

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.config.ReleaseInstaller
import com.fanjv.netproxy.core.di.NetProxyViewModelFactory
import com.fanjv.netproxy.core.module.HostAccessViewModel
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.core.ui.component.LocalManagerBackdrop
import com.fanjv.netproxy.core.ui.component.LocalManagerWindow
import com.fanjv.netproxy.core.ui.component.LocalHostAvailability
import com.fanjv.netproxy.core.ui.component.LocalPrimaryTitleAlpha
import com.fanjv.netproxy.core.ui.component.ManagerPageFrame
import com.fanjv.netproxy.core.ui.component.ManagerReadablePane
import com.fanjv.netproxy.core.ui.component.ManagerWindowLayout
import com.fanjv.netproxy.core.ui.component.WindowChrome
import com.fanjv.netproxy.core.ui.component.ApiConnectionDialog
import com.fanjv.netproxy.core.ui.component.HostPage
import com.fanjv.netproxy.core.ui.component.managerWindow
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.theme.AppThemeDefaults
import com.fanjv.netproxy.core.ui.theme.NetProxyTheme
import com.fanjv.netproxy.feature.about.presentation.AboutScreenActions
import com.fanjv.netproxy.feature.about.presentation.AboutScreenMiuix
import com.fanjv.netproxy.feature.apps.presentation.AppsScreen
import com.fanjv.netproxy.feature.catalog.presentation.nodes.CatalogNodesViewModel
import com.fanjv.netproxy.feature.catalog.presentation.nodes.edit.SingBoxNodeEditScreen
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionDetailsScreen
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionEditorScreen
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionsScreen
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardContent
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardViewModel
import com.fanjv.netproxy.feature.inbound.presentation.InboundSettingsScreen
import com.fanjv.netproxy.feature.kernel.editor.SingBoxJsonEditScreen
import com.fanjv.netproxy.feature.kernel.presentation.SingBoxKernelSettingsScreen
import com.fanjv.netproxy.feature.logs.presentation.LogReportActions
import com.fanjv.netproxy.feature.activity.presentation.RequestsScreen
import com.fanjv.netproxy.feature.activity.presentation.UsageScreen
import com.fanjv.netproxy.feature.logs.presentation.LogsScreen
import com.fanjv.netproxy.core.config.ManagerPreferences
import com.fanjv.netproxy.feature.proxy.presentation.PolicyGroupEditorScreen
import com.fanjv.netproxy.feature.proxy.presentation.PolicyScreen
import com.fanjv.netproxy.feature.routing.presentation.RoutingRulesScreen
import com.fanjv.netproxy.feature.settings.presentation.AdvancedSettingsScreen
import com.fanjv.netproxy.feature.settings.presentation.NetworkMatchingScreen
import com.fanjv.netproxy.feature.settings.presentation.TailscaleScreen
import com.fanjv.netproxy.feature.settings.presentation.SettingsScreen
import com.fanjv.netproxy.feature.settings.presentation.ModuleSettingsScreen
import com.fanjv.netproxy.feature.theme.presentation.ThemeControls
import com.fanjv.netproxy.feature.theme.presentation.ThemeSettingsScreen
import com.fanjv.netproxy.navigation.AppDestination
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.MainPagerState
import com.fanjv.netproxy.navigation.Navigator
import com.fanjv.netproxy.navigation.ManagerHomePager
import com.fanjv.netproxy.navigation.Route
import com.fanjv.netproxy.navigation.SidebarExitHandler
import com.fanjv.netproxy.navigation.mainDestinations
import com.fanjv.netproxy.navigation.rememberManagerPager
import com.fanjv.netproxy.navigation.rememberNavigator
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Composable
fun HostAccessViewModel.RefreshOnResume(keepActiveInBackground: Boolean = false) {
    if (keepActiveInBackground) {
        LifecycleStartEffect(this) {
            refresh()
            onStopOrDispose { }
        }
    } else {
        LifecycleResumeEffect(this) {
            refresh()
            onPauseOrDispose { }
        }
    }
}

@Composable
fun NetProxyApp(
    models: NetProxyViewModelFactory,
    access: HostAccessViewModel,
    appearance: ThemeControls,
    preferences: ManagerPreferences,
    version: String,
    readConnection: suspend () -> ApiConnection,
    filePicker: @Composable (CatalogNodesViewModel) -> (String) -> Unit,
    reportActions: @Composable ((String, Boolean) -> Unit) -> LogReportActions,
    textStyles: TextStyles = MiuixTheme.textStyles,
    remote: Boolean = false,
    keepActiveInBackground: Boolean = false,
    installer: ReleaseInstaller? = null,
    windowChrome: @Composable () -> WindowChrome? = { null },
) {
    val theme by appearance.state.collectAsStateWithLifecycle()
    val system = LocalDensity.current
    val layout = managerWindow()
    val density = remember(system, theme.pageScale) { Density(system.density * theme.pageScale, system.fontScale) }
    val availability by access.state.collectAsStateWithLifecycle()
    var reconnect by rememberSaveable { mutableStateOf(false) }
    var pendingConnection by remember { mutableStateOf<ApiConnection?>(null) }
    var firstProbe by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(availability) {
        if (firstProbe && availability != null) {
            firstProbe = false
            reconnect = availability?.available == false
        }
    }
    CompositionLocalProvider(
        LocalDensity provides density,
        LocalManagerWindow provides layout,
        LocalHostAvailability provides availability,
    ) {
        NetProxyTheme(
            miuixMonet = theme.miuixMonet,
            keyColor = theme.keyColor,
            paletteStyle = ThemePaletteStyle.entries.firstOrNull { it.name == theme.colorStyle } ?: AppThemeDefaults.paletteStyle,
            colorSpec = ThemeColorSpec.entries.firstOrNull { it.name == theme.colorSpec } ?: AppThemeDefaults.colorSpec,
            textStyles = textStyles,
        ) {
            val chrome = windowChrome()
            val capabilities = availability?.capabilities
            val navigator = rememberNavigator(Route.Main)
            val backdrop = rememberBlurBackdrop()
            val nodes = viewModel { models.nodes() }
            val pages = mainDestinations(availability?.available == true)
            val pager = rememberManagerPager(pages)
            val back: () -> Unit = { navigator.pop() }
            CompositionLocalProvider(LocalNavigator provides navigator, LocalManagerBackdrop provides backdrop) {
                val snackbar = rememberAppSnackbarHostState()
                val failed = stringResource(Res.string.json_save_failed)
                LaunchedEffect(models, failed) {
                    models.saveFailures.collect { snackbar.showSnackbar("$failed: ${it.userMessage()}", withDismissAction = true) }
                }
                Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }) {
                    ManagerWindowLayout(pages, pager, navigator, availability != null, chrome = chrome) { titleAlpha ->
                        NavDisplay(
                            modifier = Modifier.fillMaxSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop)),
                            backStack = navigator.backStack,
                            onBack = back,
                        ) {
                            entry<Route.Main> {
                                CompositionLocalProvider(LocalPrimaryTitleAlpha provides titleAlpha) {
                                    ManagerPageFrame(primary = true) {
                                        ManagerHome(models, nodes, pages, pager, preferences, filePicker, remote, keepActiveInBackground) { reconnect = true }
                                    }
                                }
                            }
                            entry<Route.PolicyGroupEdit> { route ->
                                val title = if (route.tag == null) Res.string.policy_add_group else Res.string.policy_edit_group
                                HostPage(title, Res.string.nodes_read_failed, back) {
                                    val editor = viewModel { models.policyEditor() }
                                    EditRoute(navigator, route, busy = { editor.editor.value?.saving == true }) { close ->
                                        PolicyGroupEditorScreen(route.tag, onBack = close, viewModel = editor)
                                    }
                                }
                            }
                            entry<Route.SubscriptionDetails> { route ->
                                HostPage(Res.string.resource_details, Res.string.subscriptions_read_failed, back) {
                                    SubscriptionDetailsScreen(route.id, onBack = back, viewModel = viewModel { models.details() })
                                }
                            }
                            entry<Route.SubscriptionEdit> { route ->
                                HostPage(Res.string.subscriptions, Res.string.subscriptions_read_failed, back) {
                                    val editor = viewModel { models.subscriptionEditor() }
                                    EditRoute(navigator, route, busy = { editor.state.value.saving }) { close ->
                                        SubscriptionEditorScreen(route.id, onBack = close, viewModel = editor)
                                    }
                                }
                            }
                            entry<Route.NodeEdit> { route ->
                                HostPage(Res.string.node_edit, Res.string.nodes_read_failed, back) {
                                    EditRoute(navigator, route, busy = { nodes.state.value.operation.isNotEmpty() }) { close ->
                                        SingBoxNodeEditScreen(viewModel = nodes, nodeRef = route.nodeRef, onBack = close)
                                    }
                                }
                            }
                            entry<Route.AdvancedSettings> {
                                ManagerPageFrame {
                                    ManagerReadablePane { AdvancedSettingsScreen(back) }
                                }
                            }
                            entry<Route.KernelSettings> {
                                HostPage(Res.string.kernel_settings, Res.string.singbox_documents_load_failed, back) {
                                    SingBoxKernelSettingsScreen(viewModel = viewModel(key = "kernel-$capabilities") { models.kernel(capabilities) }, onBack = back)
                                }
                            }
                            entry<Route.JsonEdit> { route ->
                                HostPage(Res.string.kernel_settings, Res.string.singbox_documents_load_failed, back, Dp.Infinity) {
                                    SingBoxJsonEditScreen(viewModel = viewModel(key = "kernel-$capabilities") { models.kernel(capabilities) }, route = route,
                                        onBack = { navigator.popIfCurrent(route) })
                                }
                            }
                            entry<Route.ModuleSettings> {
                                ManagerPageFrame {
                                    ManagerReadablePane {
                                        var address by remember { mutableStateOf("") }
                                        LaunchedEffect(reconnect, availability) {
                                            if (!reconnect) address = readConnection().address
                                        }
                                        ModuleSettingsScreen(viewModel { models.settings() }, back, preferences, installer,
                                            address, readConnection, access::disconnect, reconnect = {
                                                access.reconnect(it)
                                                address = it.address
                                            }) { candidate ->
                                            pendingConnection = candidate
                                            reconnect = true
                                        }
                                    }
                                }
                            }
                            entry<Route.NetworkMatching> {
                                HostPage(Res.string.network_matching, Res.string.network_read_failed, back) {
                                    NetworkMatchingScreen(viewModel = viewModel { models.settings() }, onBack = back)
                                }
                            }
                            entry<Route.Tailscale> {
                                HostPage(Res.string.tailnet_title, Res.string.tailnet_unavailable, back) {
                                    TailscaleScreen(viewModel { models.tailscale() }, back)
                                }
                            }
                            entry<Route.InboundSettings> {
                                HostPage(Res.string.inbound_settings, Res.string.inbound_read_failed, back) {
                                    InboundSettingsScreen(onBack = back,
                                        viewModel = viewModel(key = "inbound-$capabilities") { models.inbound(capabilities) })
                                }
                            }
                            entry<Route.Apps> {
                                HostPage(Res.string.proxy_apps, Res.string.apps_read_failed, back) {
                                    AppsScreen(onBack = back, viewModel = viewModel(key = "apps-$capabilities") {
                                        models.apps(capabilities?.processProxy == true)
                                    })
                                }
                            }
                            entry<Route.RoutingRules> {
                                HostPage(Res.string.routing_rules, Res.string.routing_read_failed, back) {
                                    RoutingRulesScreen(onBack = back, viewModel = viewModel { models.rules() })
                                }
                            }
                            entry<Route.ThemeSettings> {
                                ManagerPageFrame {
                                    ManagerReadablePane { ThemeSettingsScreen(viewModel = appearance) }
                                }
                            }
                            entry<Route.Requests> {
                                HostPage(Res.string.activity_requests, Res.string.activity_failed, back, 1120.dp) {
                                    RequestsScreen(viewModel { models.requests() }, back)
                                }
                            }
                            entry<Route.Usage> {
                                HostPage(Res.string.activity_usage, Res.string.activity_failed, back) {
                                    UsageScreen(viewModel { models.usage() }, back)
                                }
                            }
                            entry<Route.Logs> {
                                HostPage(Res.string.logs, Res.string.logs_read_failed, back, 1120.dp) {
                                    LogsScreen(viewModel = viewModel { models.logs() }, onBack = back, reportActions = reportActions)
                                }
                            }
                            entry<Route.About> {
                                AboutScreenMiuix(versionName = version, actions = AboutScreenActions(
                                    dropUnlessResumed { navigator.pop() }, LocalUriHandler.current::openUri,
                                ))
                            }
                        }
                    }
                    val notice = when {
                        pendingConnection == null -> null
                        availability?.available == false -> stringResource(Res.string.module_clear_reconnect)
                        else -> stringResource(Res.string.api_saved_reconnect)
                    }
                    ApiConnectionDialog(reconnect, { pendingConnection ?: readConnection() }, access::reconnect, remote, notice) {
                        reconnect = false
                        pendingConnection = null
                    }
                }
            }
        }
    }
}

@Composable
private fun EditRoute(
    navigator: Navigator,
    route: Route,
    busy: () -> Boolean,
    content: @Composable (onBack: () -> Unit) -> Unit,
) {
    SidebarExitHandler(route) { leave -> if (!busy()) leave() }
    content { navigator.popIfCurrent(route) }
}

@Composable
private fun ManagerHome(
    models: NetProxyViewModelFactory,
    nodes: CatalogNodesViewModel,
    pages: List<AppDestination>,
    pager: MainPagerState,
    preferences: ManagerPreferences,
    filePicker: @Composable (CatalogNodesViewModel) -> (String) -> Unit,
    remote: Boolean,
    keepActiveInBackground: Boolean,
    onReconnect: () -> Unit,
) {
    val availability = LocalHostAvailability.current
    val dashboard = viewModel { models.dashboard() }
    LaunchedEffect(dashboard, availability) { dashboard.setAvailability(availability) }
    ManagerVisibilityEffect(dashboard, remote || keepActiveInBackground, dashboard::setVisible)
    if (availability == null) {
        ContentStatus(PaddingValues(), text = "", loading = true)
        return
    }
    val policy = if (AppDestination.Nodes in pages) {
        val model = viewModel { models.policy() }
        ManagerVisibilityEffect(model, remote || keepActiveInBackground, model::setVisible)
        model
    } else null

    val navigator = LocalNavigator.current
    val homeBack by remember(pager, navigator) {
        derivedStateOf { navigator.backStack.size == 1 && pager.selectedPage != 0 }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = homeBack,
        onBackCompleted = { pager.animateToPage(0) },
    )
    ManagerHomePager(pages, pager) { destination, padding, active ->
        when (destination) {
            AppDestination.Dashboard -> Dashboard(dashboard, padding, onReconnect)
            AppDestination.Nodes -> PolicyScreen(padding, active, checkNotNull(policy), preferences)
            AppDestination.Subscriptions -> SubscriptionsScreen(
                padding, active, nodes, viewModel { models.subscriptions() }, filePicker(nodes),
            )
            AppDestination.Settings -> SettingsScreen(padding)
        }
    }
}

@Composable
private fun ManagerVisibilityEffect(model: Any, remote: Boolean, setVisible: (Boolean) -> Unit) {
    if (remote) {
        LifecycleStartEffect(model) {
            setVisible(true)
            onStopOrDispose { setVisible(false) }
        }
    } else {
        LifecycleResumeEffect(model) {
            setVisible(true)
            onPauseOrDispose { setVisible(false) }
        }
    }
}

@Composable
private fun Dashboard(model: CatalogDashboardViewModel, padding: Dp, onReconnect: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    CatalogDashboardContent(state, model::toggleService, model::setMode, model::clearNotice,
        onReconnect, padding, LocalHostAvailability.current)
}
