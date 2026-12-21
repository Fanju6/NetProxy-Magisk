package com.fanjv.netproxy.feature.logs.presentation

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.AppContentCard
import com.fanjv.netproxy.core.ui.component.AppDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.ManagerMenu
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import com.fanjv.netproxy.core.ui.component.deferredTopPadding
import com.fanjv.netproxy.core.ui.component.groupedCardItems
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.theme.isInDarkTheme
import com.fanjv.netproxy.feature.logs.data.LogItem
import com.fanjv.netproxy.feature.logs.data.LogLevel
import com.fanjv.netproxy.feature.logs.data.LogType
import com.fanjv.netproxy.feature.logs.data.OutboundFlow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.glass.GlassTabRow
import top.yukonga.miuix.kmp.glass.GlassTabRowDefaults
import top.yukonga.miuix.kmp.basic.Text
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.abs

data class LogReportActions(val save: () -> Unit, val share: (() -> Unit)? = null)

/** 日志页：查看并导出服务与内核日志。 */
@Composable
fun LogsScreen(
    viewModel: LogsViewModel,
    reportActions: @Composable ((String, Boolean) -> Unit) -> LogReportActions,
    onBack: () -> Unit
) {
    val logsState by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = rememberAppSnackbarHostState()
    val listState = rememberLazyListState()
    val clearSuccessMessage = stringResource(Res.string.clear_logs_success)
    val clearFailedMessage = stringResource(Res.string.clear_logs_failed)

    fun showMessage(message: String, isError: Boolean = false) {
        scope.launch {
            snackbarHostState.showSnackbar(
                message = message,
                withDismissAction = isError,
                duration = if (isError) SnackbarDuration.Long else SnackbarDuration.Short
            )
        }
    }

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var isCardView by remember { mutableStateOf(true) }
    var clearTarget by remember { mutableStateOf<LogType?>(null) }

    val currentType = remember(selectedTabIndex) {
        when (selectedTabIndex) {
            0 -> LogType.SERVICE
            else -> LogType.KERNEL
        }
    }

    LaunchedEffect(currentType) {
        viewModel.refresh(currentType)
    }

    val content = logsState[currentType]
    val logs = content.entries
    LaunchedEffect(currentType, content.error) {
        if (content.error.isNotEmpty() && logs.isNotEmpty()) showMessage(content.error, isError = true)
    }

    val export = reportActions(::showMessage)

    val tabs = listOf(
        stringResource(Res.string.service_logs),
        stringResource(Res.string.kernel_logs)
    )

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding = remember(scrollBehavior) {
        { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    val backdrop = rememberBlurBackdrop()

    val canChangeView = !content.loading && (logs.isNotEmpty() || content.error.isEmpty())
    val canScroll = logs.isNotEmpty()
    val handoffDistance = with(LocalDensity.current) { 1.dp.toPx() }
    var jumpJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(currentType, isCardView) {
        jumpJob?.cancel()
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) jumpJob?.cancel()
        }
    }

    fun jumpToLogEdge(bottom: Boolean) {
        if (!canScroll) return
        jumpJob?.cancel()
        jumpJob = scope.launch {
            val state = scrollBehavior.state
            suspend fun moveTitle(offset: Float) {
                if (state.heightOffset == offset) return
                AnimationState(state.heightOffset).animateTo(offset, scrollBehavior.snapAnimationSpec ?: snap()) {
                    // 到达可见终点即交接，不等待弹簧最后的微小位移。
                    if (abs(value - offset) <= handoffDistance) {
                        state.heightOffset = offset
                        cancelAnimation()
                    } else {
                        state.heightOffset = value
                    }
                }
            }

            // 与手势顺序一致：先收起标题再滚动；回到首条后才展开标题。
            if (bottom) {
                if (!listState.canScrollForward && !listState.canScrollBackward) return@launch
                moveTitle(state.heightOffsetLimit)
                // 跳到底部留白，完整显示最后一条长日志。
                listState.animateScrollToItem(logs.size)
            } else coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    snapshotFlow {
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= handoffDistance
                    }.first { it }
                    moveTitle(0f)
                    state.contentOffset = 0f
                }
                listState.animateScrollToItem(0)
            }
        }
    }
    ManagerMenu(
        entries = listOf(
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = stringResource(if (isCardView) Res.string.raw_view else Res.string.card_view),
                        enabled = canChangeView,
                        onClick = { isCardView = !isCardView },
                    ),
                    DropdownItem(
                        text = stringResource(Res.string.log_jump),
                        enabled = canScroll,
                        children = listOf(
                            DropdownItem(
                                text = stringResource(Res.string.scroll_to_top),
                                onClick = { jumpToLogEdge(bottom = false) },
                            ),
                            DropdownItem(
                                text = stringResource(Res.string.scroll_to_bottom),
                                onClick = { jumpToLogEdge(bottom = true) },
                            ),
                        ),
                    ),
                    DropdownItem(
                        text = stringResource(Res.string.log_export),
                        onClick = export.save.takeIf { export.share == null },
                        children = export.share?.let { share -> listOf(
                            DropdownItem(text = stringResource(Res.string.send_log), onClick = share),
                            DropdownItem(text = stringResource(Res.string.save_log), onClick = export.save),
                        ) }.orEmpty(),
                    ),
                ),
            ),
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = stringResource(Res.string.clear_logs_now),
                        enabled = canChangeView,
                        onClick = { clearTarget = currentType },
                    ),
                ),
            ),
        ),
        description = stringResource(Res.string.more_options),
    ) { moreButton ->
        Scaffold(
            snackbarHost = { AppSnackbarHost(snackbarHostState) },
            topBar = {
                BlurredBar(backdrop) {
                    TopAppBar(
                        title = stringResource(Res.string.logs),
                        navigationIcon = {
                            BackIconButton(onClick = onBack)
                        },
                        actions = { moreButton() },
                        scrollBehavior = scrollBehavior,
                        contentOffset = {
                            if (listState.canScrollBackward) -1f else scrollBehavior.state.heightOffset
                        },
                        bottomContent = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 6.dp)
                                    .deferredTopPadding(dynamicTopPadding)
                            ) {
                                GlassTabRow(
                                    tabs = tabs,
                                    selectedIndex = selectedTabIndex,
                                    onSelect = { selectedTabIndex = it },
                                    backdrop = null,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = GlassTabRowDefaults.primaryColors().copy(
                                        selectedContentColor = MiuixTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                        }
                    )
                }
            },
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .scrollEndHaptic()
                    .appBarOverscroll(scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    start = innerPadding.calculateStartPadding(layoutDirection) + 12.dp,
                    end = innerPadding.calculateEndPadding(layoutDirection) + 12.dp,
                    bottom = innerPadding.calculateBottomPadding()
                ),
                overscrollEffect = null
            ) {
                if (logs.isEmpty()) {
                    item {
                        ContentStatus(
                            padding = PaddingValues(0.dp),
                            text = stringResource(if (content.error.isNotEmpty()) Res.string.logs_read_failed else Res.string.no_logs),
                            loading = content.loading,
                            modifier = Modifier.fillParentMaxSize(),
                        )
                    }
                } else {
                    if (isCardView) {
                        items(logs) { item ->
                            LogItemCard(item = item, type = currentType)
                        }
                    } else {
                        rawLogItems(logs = logs)
                    }
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    AppDialog(
        show = clearTarget != null,
        title = stringResource(Res.string.clear_logs_now),
        onDismissRequest = { clearTarget = null },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppDialogButton(
                text = stringResource(Res.string.common_cancel),
                modifier = Modifier.weight(1f),
                onClick = { clearTarget = null },
            )
            AppDialogButton(
                text = stringResource(Res.string.common_confirm),
                modifier = Modifier.weight(1f),
                role = DialogActionRole.Destructive,
                onClick = {
                    val target = clearTarget
                    clearTarget = null
                    if (target != null) {
                        viewModel.clear(target) { success ->
                            showMessage(
                                if (success) clearSuccessMessage else clearFailedMessage,
                                isError = !success,
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
fun LogItemCard(item: LogItem, type: LogType) {
    val service = type == LogType.SERVICE
    AppContentCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(12.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (service && item.result.isNotEmpty()) {
                        NativeResultBadge(item.result)
                    } else {
                        LogLevelBadge(level = item.level)
                    }
                    if (service) {
                        val component = nativeComponentLabel(item.tag)
                        val event = nativeEventLabel(item.event)
                        if (component.isNotEmpty()) {
                            LogBadge(component, LogBadgeTone.NEUTRAL, Modifier.weight(1f, fill = false))
                        }
                        if (event.isNotEmpty() && event != component) {
                            LogBadge(event, LogBadgeTone.NEUTRAL, Modifier.weight(2f, fill = false))
                        }
                    } else if (item.tag.isNotEmpty()) {
                        Text(
                            text = item.tag,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                if (item.timestamp.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.timestamp,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1
                    )
                }
            }

            if (item.connectionId != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LogBadge(text = "#${item.connectionId}", tone = LogBadgeTone.CONNECTION)
                    if (item.latency != null) {
                        LatencyBadge(latency = item.latency, latencyMs = item.latencyMs)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            if (!service && item.outboundFlow != null) {
                OutboundFlowView(flow = item.outboundFlow)
            } else {
                Text(
                    text = item.message,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    lineHeight = 18.sp
                )
            }
            if (service && item.errorCode.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.errorCode,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun nativeComponentLabel(component: String): String =
    when (component) {
        "service" -> stringResource(Res.string.log_component_service)
        "worker" -> stringResource(Res.string.log_component_worker)
        "subscription" -> stringResource(Res.string.subscriptions)
        "node" -> stringResource(Res.string.nodes)
        "mode" -> stringResource(Res.string.log_component_mode)
        "app" -> stringResource(Res.string.apps)
        "config" -> stringResource(Res.string.log_component_config)
        "network" -> stringResource(Res.string.log_component_network)
        "module" -> stringResource(Res.string.log_component_module)
        else -> component
    }

@Composable
private fun nativeEventLabel(event: String): String =
    when (event) {
        "service.start" -> stringResource(Res.string.log_event_start)
        "service.stop" -> stringResource(Res.string.log_event_stop)
        "service.reload" -> stringResource(Res.string.log_event_reload)
        "worker.start", "worker.run" -> "Worker"
        "network.watch" -> stringResource(Res.string.log_event_network_watch)
        "network.read" -> stringResource(Res.string.log_event_network_read)
        "network.policy" -> stringResource(Res.string.log_event_network_policy)
        "subscription.add" -> stringResource(Res.string.log_event_subscription_add)
        "subscription.edit" -> stringResource(Res.string.subscription_editor_edit_title)
        "subscription.update" -> stringResource(Res.string.log_event_subscription_update)
        "subscription.update-all" -> stringResource(Res.string.log_event_subscription_update_all)
        "subscription.remove" -> stringResource(Res.string.log_event_subscription_remove)
        "subscription.runtime-sync" -> stringResource(Res.string.log_event_runtime_sync)
        "subscription.effect" -> stringResource(Res.string.log_event_effect)
        "subscription.schedule" -> stringResource(Res.string.log_event_schedule)
        "node.append" -> stringResource(Res.string.node_add)
        "node.import" -> stringResource(Res.string.log_event_node_import)
        "node.edit" -> stringResource(Res.string.node_edit)
        "node.remove" -> stringResource(Res.string.node_delete)
        "node.select", "node.selection" -> stringResource(Res.string.log_event_node_select)
        "mode.apply" -> stringResource(Res.string.log_event_mode_apply)
        "app-policy.update" -> stringResource(Res.string.log_event_app_policy)
        "config.apply" -> stringResource(Res.string.log_event_config_apply)
        "config.rollback" -> stringResource(Res.string.log_event_config_rollback)
        "config.validate" -> stringResource(Res.string.log_event_config_validate)
        "module.boot" -> stringResource(Res.string.log_event_boot)
        "module.update" -> stringResource(Res.string.log_event_module_update)
        else -> event
    }

@Composable
private fun NativeResultBadge(result: String) {
    val (label, tone) = when (result) {
        "success", "recovered" -> stringResource(Res.string.log_result_success) to LogBadgeTone.SUCCESS
        "failed", "forced" -> stringResource(Res.string.log_result_failed) to LogBadgeTone.ERROR
        "persisted" -> stringResource(Res.string.log_result_persisted) to LogBadgeTone.WARNING
        "fallback" -> stringResource(Res.string.log_result_fallback) to LogBadgeTone.WARNING
        "partial" -> stringResource(Res.string.log_result_partial) to LogBadgeTone.WARNING
        "started" -> stringResource(Res.string.log_result_started) to LogBadgeTone.NEUTRAL
        "already-running" -> stringResource(Res.string.log_result_running) to LogBadgeTone.INFO
        "stopped" -> stringResource(Res.string.log_result_stopped) to LogBadgeTone.NEUTRAL
        "skipped" -> stringResource(Res.string.log_result_skipped) to LogBadgeTone.NEUTRAL
        else -> result to LogBadgeTone.NEUTRAL
    }
    LogBadge(text = label, tone = tone)
}

private enum class LogBadgeTone {
    INFO, SUCCESS, WARNING, ERROR, NEUTRAL, CONNECTION, PRIMARY
}

@Composable
private fun logBadgeColors(tone: LogBadgeTone): Pair<Color, Color> {
    val isDark = isInDarkTheme()
    return when (tone) {
        LogBadgeTone.INFO -> if (isDark) {
            Color(0xFF0D47A1).copy(alpha = 0.3f) to Color(0xFF64B5F6)
        } else {
            Color(0xFFE3F2FD) to Color(0xFF1976D2)
        }
        LogBadgeTone.SUCCESS -> if (isDark) {
            Color(0xFF1B5E20).copy(alpha = 0.3f) to Color(0xFF81C784)
        } else {
            Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        }
        LogBadgeTone.WARNING -> if (isDark) {
            Color(0xFFE65100).copy(alpha = 0.3f) to Color(0xFFFFB74D)
        } else {
            Color(0xFFFFF3E0) to Color(0xFFE65100)
        }
        LogBadgeTone.ERROR -> if (isDark) {
            Color(0xFFB71C1C).copy(alpha = 0.3f) to Color(0xFFE57373)
        } else {
            Color(0xFFFFEBEE) to Color(0xFFC62828)
        }
        LogBadgeTone.NEUTRAL -> MiuixTheme.colorScheme.run {
            onSurface.copy(alpha = 0.08f) to onSurfaceVariantSummary
        }
        LogBadgeTone.CONNECTION -> if (isDark) {
            Color(0xFF4A148C).copy(alpha = 0.3f) to Color(0xFFBA68C8)
        } else {
            Color(0xFFF3E5F5) to Color(0xFF7B1FA2)
        }
        LogBadgeTone.PRIMARY -> MiuixTheme.colorScheme.primary.let { color ->
            color.copy(alpha = if (isDark) 0.3f else 0.1f) to color
        }
    }
}

@Composable
private fun LogBadge(text: String, tone: LogBadgeTone, modifier: Modifier = Modifier) {
    val (backgroundColor, textColor) = logBadgeColors(tone)
    Box(
        modifier = modifier
            .background(backgroundColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LatencyBadge(latency: String, latencyMs: Int?) {
    val tone = when {
        latencyMs == null -> LogBadgeTone.NEUTRAL
        latencyMs < 800 -> LogBadgeTone.SUCCESS
        latencyMs < 1500 -> LogBadgeTone.WARNING
        else -> LogBadgeTone.ERROR
    }
    LogBadge(text = latency, tone = tone)
}

@Composable
fun LogLevelBadge(level: LogLevel) {
    val tone = when (level) {
        LogLevel.INFO -> LogBadgeTone.INFO
        LogLevel.WARN -> LogBadgeTone.WARNING
        LogLevel.ERROR -> LogBadgeTone.ERROR
        LogLevel.DEBUG -> LogBadgeTone.SUCCESS
        LogLevel.UNKNOWN -> LogBadgeTone.NEUTRAL
    }
    LogBadge(text = level.name, tone = tone)
}

@Composable
fun OutboundFlowView(flow: OutboundFlow) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MiuixTheme.colorScheme.surfaceContainer,
                RoundedCornerShape(8.dp)
            )
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.source_label),
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Text(
                    text = flow.source,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier
                    .size(16.dp)
                    .padding(horizontal = 2.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = stringResource(Res.string.destination_label),
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Text(
                    text = flow.target,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        val outboundTone = when (flow.outbound.lowercase()) {
            "direct" -> LogBadgeTone.SUCCESS
            "block", "reject" -> LogBadgeTone.ERROR
            else -> LogBadgeTone.PRIMARY
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            LogBadge(text = flow.outbound.uppercase(), tone = outboundTone)
        }
    }
}

private fun LazyListScope.rawLogItems(logs: List<LogItem>) {
    groupedCardItems(
        keyPrefix = "raw-log",
        items = logs.mapIndexed { index, item ->
            CardItem(key = index.toString()) {
                Text(
                    text = item.rawLine,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = if (index == 0) 13.dp else 1.dp,
                            bottom = if (index == logs.lastIndex) 13.dp else 1.dp,
                        )
                )
            }
        }
    )
}
