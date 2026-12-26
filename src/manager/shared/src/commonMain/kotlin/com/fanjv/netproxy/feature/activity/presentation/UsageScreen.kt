package com.fanjv.netproxy.feature.activity.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.feature.activity.data.*
import com.fanjv.netproxy.feature.settings.presentation.SettingsList
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
internal fun UsageScreen(model: UsageViewModel, back: () -> Unit) {
    val state by model.overview.collectAsStateWithLifecycle(UsageState())
    val requested by model.requested.collectAsStateWithLifecycle()
    val query = state.query
    val report = state.report
    var rank by remember { mutableStateOf(Dimension.App) }
    val entries = report?.ranking(rank).orEmpty()
    var clear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(query) { listState.scrollToItem(0) }
    val names = listOf(stringResource(Res.string.activity_app), stringResource(Res.string.activity_domain),
        stringResource(Res.string.activity_node))

    ActivityActions { snackbar, run ->
        val menuEntries = listOf(
            DropdownEntry(items = listOf(
                DropdownItem(text = stringResource(Res.string.activity_enable), enabled = report != null,
                    selected = report?.enabled == true, onClick = { if (report?.enabled == false) run { model.record(true) } }),
                DropdownItem(text = stringResource(Res.string.activity_disable), enabled = report != null,
                    selected = report?.enabled == false, onClick = { if (report?.enabled == true) run { model.record(false) } }),
            )),
            DropdownEntry(items = listOf(
                DropdownItem(text = stringResource(Res.string.activity_refresh), onClick = model::reload),
                DropdownItem(text = stringResource(Res.string.activity_clear), enabled = report != null, onClick = { clear = true }),
            )),
        )
        ManagerMenu(menuEntries, stringResource(Res.string.more_options)) { menu ->
            SettingsList(stringResource(Res.string.activity_usage), back, snackbar, actions = menu, listState = listState,
                verticalArrangement = if (entries.isEmpty()) CenterActivityNotice else Arrangement.Top, tabs = {
                ActivityTabs(
                    listOf(stringResource(Res.string.activity_day), stringResource(Res.string.activity_week),
                        stringResource(Res.string.activity_month)),
                    requested.period, Modifier.padding(horizontal = 12.dp).padding(top = 6.dp, bottom = 12.dp),
                ) {
                    model.show(requested.copy(period = it, offset = 0))
                }
            }) {
                if (report == null) {
                    if (state.failed) item { ActivityNotice(stringResource(Res.string.activity_failed)) }
                    return@SettingsList
                }
                item("overview") {
                    AppContentCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                        PeriodHeader(report, query.offset) { model.show(query.copy(offset = it)) }
                        if (report.enabled && !report.online) Text(stringResource(Res.string.activity_offline),
                            style = textStyles.footnote1, color = colorScheme.onSurfaceVariantSummary)
                        TrafficChart(report, query)
                    }
                }
                item("dimensions") {
                    ActivityTabs(names, rank.ordinal, Modifier.padding(top = 16.dp, bottom = if (entries.isEmpty()) pageListBottomGap else 16.dp)) {
                        rank = Dimension.entries[it]
                    }
                }
                if (entries.isEmpty()) {
                    item("empty") { ActivityNotice(stringResource(Res.string.activity_no_usage)) }
                    return@SettingsList
                }
                groupedCardItems("ranking", rankingItems(rank, entries) { entry ->
                    model.show(query.copy(filter = rank to entry.name))
                })
            }
        }
        UsageDetails(model, requested, names)
        if (clear) ConfirmActivity(stringResource(Res.string.activity_clear), stringResource(Res.string.activity_clear_warning),
            { clear = false }) {
            clear = false
            run { model.clearUsage(); rank = Dimension.App }
        }
    }
}

@Composable
private fun UsageDetails(model: UsageViewModel, requested: UsageQuery, names: List<String>) {
    val (dimension, name) = requested.filter ?: return
    val title = stringResource(when (dimension) {
        Dimension.App -> Res.string.activity_app_details
        Dimension.Domain -> Res.string.activity_domain_details
        Dimension.Node -> Res.string.activity_node_details
    })
    if (title.isEmpty()) return
    AppBottomSheet(true, title, { model.show(requested.copy(filter = null)) }) {
        val detail by model.details.collectAsStateWithLifecycle(null)
        val state = detail?.takeIf { it.query == requested }
        val report = state?.report
        var expanded by remember(requested) { mutableStateOf(emptySet<Dimension>()) }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 900.dp).fillMaxHeight(0.92f),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item("summary") {
                AppContentCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SelectionContainer {
                            Text(name.ifBlank { stringResource(Res.string.dashboard_mode_unknown) },
                                style = textStyles.body1, textAlign = TextAlign.Center)
                        }
                        if (report != null) {
                            Text(report.range, style = textStyles.footnote1, color = colorScheme.onSurfaceVariantSummary)
                            Spacer(Modifier.height(12.dp))
                            TrafficChart(report, state.query)
                        }
                    }
                }
            }
            if (report == null || report.total.sum == 0L) {
                item("notice") {
                    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActivityNotice(when {
                            state == null -> null
                            state.failed -> stringResource(Res.string.activity_failed)
                            else -> stringResource(Res.string.activity_no_usage)
                        })
                        if (state?.failed == true) AppDialogButton(stringResource(Res.string.activity_refresh), model::reload)
                    }
                }
                return@LazyColumn
            }
            for (other in Dimension.entries) {
                if (other == dimension) continue
                val rows = report.ranking(other)
                if (rows.isEmpty()) continue
                val showAll = other in expanded
                val visible = if (showAll) rows else rows.take(3)
                val items = rankingItems(other, visible).toMutableList()
                if (rows.size > 3) items += CardItem("expand") {
                    Text(
                        if (showAll) stringResource(Res.string.activity_collapse)
                        else stringResource(Res.string.activity_show_all, rows.size),
                        Modifier.fillMaxWidth().clickable {
                            expanded = if (showAll) expanded - other else expanded + other
                        }.padding(12.dp),
                        style = textStyles.body2, textAlign = TextAlign.Center, color = colorScheme.primary,
                    )
                }
                groupedCardSection(other.key, { names[other.ordinal] }, items)
            }
        }
    }
}

private fun rankingItems(dimension: Dimension, entries: List<Traffic>, select: ((Traffic) -> Unit)? = null) =
    entries.mapIndexed { i, entry ->
        CardItem("$dimension:${entry.name}") {
            val action = if (select == null) Modifier else Modifier.clickable { select(entry) }
            Column(Modifier.fillMaxWidth().then(action).padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${i + 1}", color = colorScheme.primary, style = textStyles.body2)
                    Text(entry.name.ifBlank { stringResource(Res.string.dashboard_mode_unknown) }, Modifier.weight(1f),
                        maxLines = if (select == null) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis, style = textStyles.body2)
                    Text(formatBytes(entry.sum), style = textStyles.body2)
                }
                Text(transfer(entry.upload, entry.download), style = textStyles.footnote1,
                    color = colorScheme.onSurfaceVariantSummary)
                Box(Modifier.padding(top = 6.dp).fillMaxWidth(entry.sum.toFloat() / entries.first().sum.coerceAtLeast(1))
                    .height(3.dp).background(colorScheme.primary, RoundedCornerShape(2.dp)))
            }
        }
    }

@Composable
private fun PeriodHeader(report: Usage, offset: Int, select: (Int) -> Unit) {
    val arrow = MiuixIcons.Symbol.ChevronForward.toImageVector()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppBarButton({ select(offset + 1) }, report.earlier) {
            Icon(arrow, stringResource(Res.string.activity_earlier), Modifier.rotate(180f),
                tint = if (report.earlier) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.3f))
        }
        Text(report.range, Modifier.weight(1f), style = textStyles.body2, textAlign = TextAlign.Center)
        AppBarButton({ select(offset - 1) }, offset > 0) {
            Icon(arrow, stringResource(Res.string.activity_later),
                tint = if (offset > 0) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.3f))
        }
    }
}

@Composable
private fun TrafficChart(report: Usage, query: UsageQuery) {
    val bars = report.bars
    val peak = bars.maxOfOrNull { it.sum }?.coerceAtLeast(1) ?: 1
    var selected by remember(query, report.start, report.end) { mutableIntStateOf(-1) }
    val current = bars.getOrNull(selected) ?: report.total
    val secondary = colorScheme.onSurfaceVariantSummary
    // 日期属于服务端，不能在浏览器所在时区再转换一次。
    val labels = remember(report.start, bars.size) {
        val first = runCatching { Instant.parse("${report.start}T00:00:00Z") }.getOrNull()
        bars.indices.map { i ->
            if (bars.size == 24) "${i.toString().padStart(2, '0')}:00"
            else first?.let { (it + i.days).toString().substring(5, 10) } ?: (i + 1).toString()
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (selected < 0) stringResource(Res.string.dashboard_total_traffic) else labels[selected],
            style = textStyles.footnote1, color = secondary)
        Text(formatBytes(current.sum), style = textStyles.headline1)
        Text(transfer(current.upload, current.download), style = textStyles.body2, color = secondary)
        Row(Modifier.padding(top = 16.dp).height(108.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            bars.forEachIndexed { index, bar ->
                Box(Modifier.weight(1f).fillMaxHeight().clickable { selected = if (selected == index) -1 else index },
                    contentAlignment = Alignment.BottomCenter) {
                    val fill = if (selected < 0 || index == selected) colorScheme.primary else colorScheme.primary.copy(alpha = 0.35f)
                    Box(Modifier.widthIn(max = 38.dp).fillMaxWidth(0.66f).height((3f + 105f * bar.sum / peak).dp)
                        .clip(RoundedCornerShape(5.dp)).background(if (bar.sum == 0L) secondary.copy(alpha = 0.25f) else fill))
                }
            }
        }
        if (bars.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(0, bars.size / 2, bars.lastIndex).forEach {
                Text(labels[it], style = textStyles.footnote2, color = secondary)
            }
        }
        Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            Text(stringResource(Res.string.routing_direct) + " · " + formatBytes(report.direct.sum), style = textStyles.body2)
            Text(stringResource(Res.string.routing_proxy) + " · " + formatBytes(report.proxyBytes),
                style = textStyles.body2, color = colorScheme.primary)
        }
    }
}
