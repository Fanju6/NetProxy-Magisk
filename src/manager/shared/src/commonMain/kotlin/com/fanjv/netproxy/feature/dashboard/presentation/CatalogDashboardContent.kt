package com.fanjv.netproxy.feature.dashboard.presentation


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.module.ApiConnectionState
import com.fanjv.netproxy.core.module.HostAvailability
import com.fanjv.netproxy.core.ui.component.AppContentCard
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.WarningCard
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import com.fanjv.netproxy.core.ui.formatOneDecimal
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import com.fanjv.netproxy.core.ui.component.AppDropdown as OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import com.fanjv.netproxy.core.ui.formatBytes

/** 新仪表盘：完整就绪时间以模块状态机为准，运行数据来自本机控制接口。 */
@Composable
fun CatalogDashboardContent(
    state: CatalogDashboardUiState,
    onToggleService: () -> Unit,
    onSetMode: (String) -> Unit,
    onNoticeConsumed: () -> Unit,
    onReconnect: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    availability: HostAvailability? = state.connection,
) {
    val snackbarHostState = rememberAppSnackbarHostState()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val noModuleMessage =
        if (availability?.state == ApiConnectionState.UNAUTHORIZED) stringResource(Res.string.module_key_rejected)
        else "${stringResource(Res.string.no_module_title)}\n${stringResource(Res.string.no_module_summary)}"

    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = state.notice?.let { notice ->
            when (notice) {
                DashboardNotice.Started -> stringResource(Res.string.dashboard_service_started)
                DashboardNotice.Stopped -> stringResource(Res.string.dashboard_service_stopped)
                DashboardNotice.ModeChanged -> stringResource(Res.string.dashboard_mode_changed)
                is DashboardNotice.Error -> notice.message
            }
        }.orEmpty(),
        isError = false,
        hostState = snackbarHostState,
        onConsumed = onNoticeConsumed,
    )

    Scaffold(
        snackbarHost = {
            AppSnackbarHost(snackbarHostState, Modifier.padding(bottom = bottomPadding))
        },
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = stringResource(Res.string.dashboard),
                    scrollBehavior = scrollBehavior
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .appBarOverscroll(scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding,
                overscrollEffect = null
            ) {
                if (state.connection != null && !state.connected) {
                    item {
                        DashboardWarning(noModuleMessage, onReconnect)
                    }
                } else if ((!state.serviceStatusKnown || state.serviceState == "failed") && state.serviceError.isNotBlank()) {
                    item { DashboardWarning(state.serviceError) }
                }

                item {
                    val serviceSummary = when {
                        state.isStarting -> stringResource(Res.string.service_starting)
                        state.isStopping -> stringResource(Res.string.service_stopping)
                        state.connected && !state.loading && !state.serviceStatusKnown &&
                            (state.serviceError.isNotBlank() || !state.showRunningCard) ->
                            stringResource(Res.string.dashboard_service_status_unavailable)
                        state.isReady -> stringResource(
                            Res.string.dashboard_service_up,
                            formatUptime(state.uptimeSeconds)
                        )
                        state.serviceState == "failed" -> stringResource(Res.string.dashboard_service_failed)
                        state.serviceStatusKnown -> stringResource(Res.string.dashboard_service_stopped)
                        else -> "—"
                    }
                    SpeedChartCard(
                        downloadSpeed = if (state.serviceStatusKnown) formatRate(state.downloadBytesPerSecond) else "—",
                        uploadSpeed = if (state.serviceStatusKnown) formatRate(state.uploadBytesPerSecond) else "—",
                        trafficSamples = if (state.serviceStatusKnown) state.trafficSamples else emptyList(),
                        statusSummary = serviceSummary,
                        isRunning = state.showRunningCard,
                        serviceControlEnabled = state.canToggleService,
                        modifier = Modifier.padding(top = 12.dp),
                        onToggleService = onToggleService,
                    )
                }

                item { Spacer(Modifier.height(12.dp)) }
                item {
                    SystemStatsSection(
                        cpuUsage = state.cpuUsage.takeIf { state.serviceStatusKnown },
                        memoryUsage = state.memoryUsage.takeIf { state.serviceStatusKnown },
                    )
                }

                item { Spacer(Modifier.height(12.dp)) }
                item {
                    AppContentCard(modifier = Modifier.fillMaxWidth()) {
                        InfoRow(
                            title = stringResource(Res.string.dashboard_lan_ip),
                            content = state.internalIp.takeIf { it.isNotBlank() }
                                ?: "—",
                        )
                        val uploadTotal = formatBytes(state.uploadTotal)
                        val downloadTotal = formatBytes(state.downloadTotal)
                        InfoRow(
                            title = stringResource(Res.string.dashboard_total_traffic),
                            content = stringResource(Res.string.dashboard_traffic, uploadTotal, downloadTotal),
                            compactContent = "↑ $uploadTotal · ↓ $downloadTotal",
                        )
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
                item {
                    AppContentCard(modifier = Modifier.fillMaxWidth()) {
                        val modeValues = state.availableOutboundModes
                        val modeLabels = modeValues.map { mode ->
                            when (mode) {
                                "Rule" -> stringResource(Res.string.dashboard_mode_rule)
                                "Proxy" -> stringResource(Res.string.dashboard_mode_proxy)
                                "Direct" -> stringResource(Res.string.dashboard_mode_direct)
                                else -> mode
                            }
                        }
                        val selectedModeIndex = modeValues.indexOf(state.outboundMode)
                        val modeItems = if (selectedModeIndex >= 0) {
                            modeLabels
                        } else {
                            listOf(
                                if (state.outboundMode == "unknown") stringResource(Res.string.dashboard_mode_unknown)
                                else state.outboundMode
                            ) + modeLabels
                        }
                        OverlayDropdownPreference(
                            title = stringResource(Res.string.dashboard_outbound_mode),
                            titleColor = BasicComponentDefaults.titleColor(disabledColor = colorScheme.onBackground),
                            enabled = availability?.available == true && !state.loading && modeValues.isNotEmpty(),
                            items = modeItems,
                            selectedIndex = if (selectedModeIndex >= 0) selectedModeIndex else 0,
                            onSelectedIndexChange = { index ->
                                val actualIndex = if (selectedModeIndex >= 0) index else index - 1
                                modeValues.getOrNull(actualIndex)?.let(onSetMode)
                            }
                        )
                    }
                }
                item { Spacer(Modifier.height(80.dp + bottomPadding)) }
            }
        }
    }
}

@Composable
private fun SystemStatsSection(cpuUsage: Float?, memoryUsage: Float?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ResourceUsageCard(
            modifier = Modifier.weight(1f),
            title = stringResource(Res.string.cpu_usage),
            value = cpuUsage?.let { "${formatOneDecimal(it.toDouble())}%" } ?: "—",
        )
        ResourceUsageCard(
            modifier = Modifier.weight(1f),
            title = stringResource(Res.string.mem_usage),
            value = memoryUsage?.let { "${formatOneDecimal(it.toDouble())}%" } ?: "—",
        )
    }
}

@Composable
private fun ResourceUsageCard(
    modifier: Modifier,
    title: String,
    value: String,
) {
    AppContentCard(
        modifier = modifier,
        insideMargin = PaddingValues(16.dp)
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body2,
            color = colorScheme.onSurface,
        )
        Text(
            text = value,
            modifier = Modifier.padding(top = 8.dp),
            style = MiuixTheme.textStyles.headline1,
            color = colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun DashboardWarning(message: String, onClick: (() -> Unit)? = null) {
    WarningCard(
        message = message,
        onClick = onClick,
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth(),
    )
}

private fun formatRate(bytes: Long): String = "${formatBytes(bytes)}/s"

@Composable
internal expect fun formatUptime(seconds: Long): String
