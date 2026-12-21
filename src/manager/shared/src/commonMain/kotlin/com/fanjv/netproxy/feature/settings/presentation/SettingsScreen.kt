package com.fanjv.netproxy.feature.settings.presentation

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Router
import top.yukonga.miuix.kmp.icon.symbol.Wlan
import top.yukonga.miuix.kmp.icon.symbol.MindMap
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.LocalHostAvailability
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.groupedCardSection
import com.fanjv.netproxy.core.ui.component.firstSectionTitleTopPadding
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 设置页：模块开关与各功能入口。 */
@Composable
fun SettingsScreen(
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    isActive: Boolean = true,
    viewModel: SettingsViewModel,
) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val availability = LocalHostAvailability.current
    val capabilities = availability?.capabilities
    val available = availability?.available == true && capabilities?.autoStart == true
    val navigator = LocalNavigator.current

    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()

    LifecycleResumeEffect(isActive, available) {
        if (isActive && available) viewModel.refresh(includeWifi = false)
        onPauseOrDispose { }
    }


    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = stringResource(Res.string.settings),
                    scrollBehavior = scrollBehavior
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .appBarOverscroll(scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding,
                overscrollEffect = null,
            ) {
                groupedCardSection(
                    keyPrefix = "settings_entries",
                    title = { stringResource(Res.string.settings_section_proxy) },
                    titleTopPadding = firstSectionTitleTopPadding,
                    items = listOfNotNull(
                        CardItem("inbound") {
                            ArrowPreference(
                                title = stringResource(Res.string.inbound_settings),
                                summary = stringResource(if (capabilities?.tunOnly == true) Res.string.tun_settings else Res.string.inbound_settings_summary),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Router.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.InboundSettings) }
                            )
                        },
                        if (capabilities?.networkMatching != true) null else CardItem("network") {
                            ArrowPreference(
                                title = stringResource(Res.string.network_matching),
                                summary = stringResource(Res.string.network_matching_summary),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Wlan.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.NetworkMatching) }
                            )
                        },
                        CardItem("routing") {
                            ArrowPreference(
                                title = stringResource(Res.string.routing_rules),
                                summary = stringResource(Res.string.routing_rules_summary),
                                startAction = {
                                    Icon(MiuixIcons.Symbol.MindMap.toImageVector(), contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp), tint = colorScheme.onBackground)
                                },
                                onClick = { navigator.push(Route.RoutingRules) }
                            )
                        },
                        CardItem("kernel") {
                            ArrowPreference(
                                title = stringResource(Res.string.kernel_settings),
                                summary = stringResource(Res.string.kernel_settings_summary),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Processor.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.KernelSettings) }
                            )
                        },
                    ),
                )

                groupedCardSection(
                    keyPrefix = "settings_general",
                    title = { stringResource(Res.string.settings_section_general) },
                    items = buildList {
                        if (available) add(CardItem("autoStart") {
                            SwitchPreference(
                                title = stringResource(Res.string.auto_start),
                                summary = stringResource(Res.string.auto_start_summary),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Power.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                checked = settings.autoStartEnabled,
                                enabled = settings.hasLoaded,
                                onCheckedChange = { viewModel.setAutoStartEnabled(it) }
                            )
                        })
                        add(CardItem("theme") {
                            ArrowPreference(
                                title = stringResource(Res.string.settings_theme),
                                summary = stringResource(Res.string.settings_theme_summary),
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.Theme.toImageVector(),
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.ThemeSettings) }
                            )
                        })
                    },
                )

                groupedCardSection(
                    keyPrefix = "settings_support",
                    title = { stringResource(Res.string.settings_section_support) },
                    outerBottomPadding = 12.dp,
                    items = listOf(
                        CardItem("logs") {
                            ArrowPreference(
                                title = stringResource(Res.string.logs),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Document.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.Logs) }
                            )
                        },
                        CardItem("about") {
                            ArrowPreference(
                                title = stringResource(Res.string.about),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Info.toImageVector(),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.About) }
                            )
                        },
                    ),
                )
                item {
                    Spacer(Modifier.height(80.dp + bottomPadding))
                }
            }
        }
    }
}
