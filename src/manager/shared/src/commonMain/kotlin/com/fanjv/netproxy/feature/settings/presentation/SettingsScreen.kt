package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SettingsScreen(bottomPadding: Dp = 0.dp) {
    val networkMatching = LocalHostAvailability.current?.capabilities?.networkMatching == true
    SettingsList(stringResource(Res.string.settings), bottomBar = bottomPadding) {
        groupedCardSection(
            keyPrefix = "settings_entries",
            title = { stringResource(Res.string.settings_section_proxy) },
            titleTopPadding = firstSectionTitleTopPadding,
            items = listOfNotNull(
                settingsItem("routing", Route.RoutingRules, MiuixIcons.Symbol.MindMap,
                    Res.string.routing_rules, Res.string.routing_rules_summary),
                if (networkMatching) settingsItem("network", Route.NetworkMatching, MiuixIcons.Symbol.Wlan,
                    Res.string.network_matching, Res.string.network_matching_summary) else null,
                settingsItem("advanced", Route.AdvancedSettings, MiuixIcons.Symbol.Tune,
                    Res.string.settings_advanced, Res.string.settings_advanced_summary),
            ),
        )
        groupedCardSection("settings_activity", { stringResource(Res.string.activity_section) }, listOf(
            settingsItem("requests", Route.Requests, MiuixIcons.Symbol.Link,
                Res.string.activity_requests, Res.string.activity_requests_hint),
            settingsItem("usage", Route.Usage, MiuixIcons.Symbol.GlobalVpn,
                Res.string.activity_usage, Res.string.activity_usage_hint),
        ))
        groupedCardSection("settings_general", { stringResource(Res.string.settings_section_general) }, listOf(
            settingsItem("module", Route.ModuleSettings, MiuixIcons.Symbol.Settings,
                Res.string.module_management, Res.string.module_management_summary),
            settingsItem("theme", Route.ThemeSettings, MiuixIcons.Symbol.Theme, Res.string.settings_theme),
        ))
        groupedCardSection("settings_support", { stringResource(Res.string.settings_section_support) }, listOf(
            settingsItem("logs", Route.Logs, MiuixIcons.Symbol.Document, Res.string.logs),
            settingsItem("about", Route.About, MiuixIcons.Symbol.Info, Res.string.about),
        ))
    }
}

@Composable
internal fun AdvancedSettingsScreen(back: () -> Unit) {
    val tunOnly = LocalHostAvailability.current?.capabilities?.tunOnly == true
    SettingsList(stringResource(Res.string.settings_advanced), back) {
        groupedCardItems("advanced", listOf(
            settingsItem("inbound", Route.InboundSettings, MiuixIcons.Symbol.Router,
                Res.string.inbound_settings, if (tunOnly) Res.string.tun_settings else Res.string.inbound_settings_summary),
            settingsItem("tailscale", Route.Tailscale, MiuixIcons.Symbol.MoreConnections,
                Res.string.tailnet_title, Res.string.tailnet_summary),
            settingsItem("kernel", Route.KernelSettings, MiuixIcons.Symbol.Processor,
                Res.string.kernel_settings, Res.string.kernel_settings_summary),
        ), outerTopPadding = 12.dp)
    }
}

private fun settingsItem(
    key: String,
    route: Route,
    icon: VariableSymbol,
    title: StringResource,
    summary: StringResource? = null,
) = CardItem(key) {
    val navigator = LocalNavigator.current
    ArrowPreference(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) },
        startAction = {
            Icon(icon.toImageVector(), contentDescription = null,
                modifier = Modifier.padding(end = 6.dp), tint = colorScheme.onBackground)
        },
        onClick = { navigator.push(route) },
    )
}

@Composable
internal fun SettingsList(
    title: String, back: (() -> Unit)? = null, snackbar: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {}, tabs: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    bottomBar: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    Scaffold(
        snackbarHost = snackbar,
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = title,
                    navigationIcon = { if (back != null) BackIconButton(onClick = back) },
                    actions = { actions() },
                    bottomContent = tabs,
                    scrollBehavior = scrollBehavior
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .appBarOverscroll(scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding.pageListPadding(bottomBar),
                verticalArrangement = verticalArrangement,
                overscrollEffect = null,
                content = content,
            )
        }
    }
}
