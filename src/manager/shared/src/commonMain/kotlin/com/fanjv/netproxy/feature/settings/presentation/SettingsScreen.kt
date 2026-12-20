package com.fanjv.netproxy.feature.settings.presentation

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
import com.fanjv.netproxy.core.ui.component.LocalModuleAvailability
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
    val available = LocalModuleAvailability.current?.available == true
    val navigator = LocalNavigator.current

    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()

    LifecycleResumeEffect(isActive, available) {
        viewModel.setVisible(isActive && available)
        onPauseOrDispose { if (isActive && available) viewModel.setVisible(false) }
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
                    items = listOf(
                        CardItem("inbound") {
                            ArrowPreference(
                                title = stringResource(Res.string.inbound_settings),
                                summary = stringResource(Res.string.inbound_settings_summary),
                                startAction = {
                                    Icon(
                                        imageVector = settingsIcon(SettingsIcon.Inbound),
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground
                                    )
                                },
                                onClick = { navigator.push(Route.InboundSettings) }
                            )
                        },
                        CardItem("network") {
                            ArrowPreference(
                                title = stringResource(Res.string.network_matching),
                                summary = stringResource(Res.string.network_matching_summary),
                                startAction = {
                                    Icon(
                                        imageVector = settingsIcon(SettingsIcon.Network),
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
                                    Icon(settingsIcon(SettingsIcon.Routing), contentDescription = null,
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
                                        imageVector = settingsIcon(SettingsIcon.Kernel),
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
                                        imageVector = settingsIcon(SettingsIcon.Power),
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
                                        settingsIcon(SettingsIcon.Theme),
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
                                        imageVector = settingsIcon(SettingsIcon.Logs),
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
                                        imageVector = settingsIcon(SettingsIcon.About),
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

enum class SettingsIcon { Inbound, Network, Routing, Kernel, Power, Theme, Logs, About }
