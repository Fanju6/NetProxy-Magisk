package com.fanjv.netproxy.feature.activity.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.feature.activity.data.*
import com.fanjv.netproxy.feature.settings.presentation.SettingsList
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.formatDate
import kotlin.time.Instant

internal enum class RequestStatus(val label: StringResource) {
    Active(Res.string.activity_active), Closed(Res.string.activity_closed), All(Res.string.activity_all);

    fun accepts(item: Connection) = this == All || (this == Active) == (item.closed == 0L)
}

internal enum class RequestSort(val label: StringResource, val order: Comparator<Connection>) {
    Time(Res.string.activity_time, compareByDescending { it.started }),
    Speed(Res.string.activity_speed, compareByDescending<Connection> { it.uploadRate + it.downloadRate }.then(Time.order)),
    Traffic(Res.string.activity_traffic, compareByDescending<Connection> { it.upload + it.download }.then(Time.order)),
}

@Composable
internal fun RequestsScreen(model: RequestsViewModel, back: () -> Unit) {
    val result by model.connections.collectAsStateWithLifecycle()
    val snapshot = result?.getOrNull()
    var status by remember { mutableStateOf(RequestStatus.Active) }
    var sort by remember { mutableStateOf(RequestSort.Time) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Connection?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(status, query, sort) { listState.scrollToItem(0) }
    LaunchedEffect(snapshot?.online) {
        if (snapshot?.online != true) { selected = null; confirm = false }
    }
    val rows = remember(snapshot, status, query, sort) {
        val term = query.trim()
        snapshot?.items.orEmpty().filter { status.accepts(it) && it.matches(term) }.sortedWith(sort.order)
    }
    ActivityActions { snackbar, run ->
        ManagerMenu(listOf(DropdownEntry(items = listOf(
            DropdownItem(text = stringResource(Res.string.activity_status), children = RequestStatus.entries.map { option ->
                DropdownItem(text = stringResource(option.label), selected = status == option, onClick = { status = option })
            }),
            DropdownItem(text = stringResource(Res.string.node_sort), children = RequestSort.entries.map { option ->
                DropdownItem(text = stringResource(option.label), selected = sort == option, onClick = { sort = option })
            }),
            DropdownItem(text = stringResource(Res.string.activity_close_all), enabled = (snapshot?.total ?: 0) > 0,
                onClick = { confirm = true }),
        ))), stringResource(Res.string.more_options)) { menu ->
            SettingsList(stringResource(Res.string.activity_requests), back, snackbar, actions = menu, listState = listState,
                verticalArrangement = if (rows.isEmpty()) CenterActivityNotice else Arrangement.spacedBy(8.dp)) {
                item("search") { RequestSearch(query, rows.isEmpty()) { query = it } }
                if (rows.isEmpty()) item("empty") {
                    ActivityNotice(when {
                        result == null -> null
                        snapshot == null -> stringResource(Res.string.activity_failed)
                        !snapshot.online -> stringResource(Res.string.activity_offline)
                        else -> stringResource(Res.string.activity_empty)
                    })
                }
                items(rows, key = { it.id }) { connection ->
                    RequestCard(connection) { selected = connection }
                }
            }
        }
        selected?.let { original ->
            val live = snapshot?.items?.find { it.id == original.id }
            RequestDetails(live ?: original, live?.closed == 0L, { selected = null }) {
                run { model.disconnect(original.id); selected = null }
            }
        }
        if (confirm) ConfirmActivity(stringResource(Res.string.activity_close_all),
            stringResource(Res.string.activity_disconnect_warning), { confirm = false }) {
            confirm = false
            run { model.disconnect(null) }
        }
    }
}

@Composable
private fun RequestSearch(query: String, empty: Boolean, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SearchBar(
        modifier = Modifier.padding(top = 6.dp, bottom = if (empty) pageListBottomGap else 4.dp),
        insideMargin = DpSize.Zero,
        inputField = {
            InputField(
                query = query,
                onQueryChange = onChange,
                onSearch = { expanded = false },
                expanded = expanded,
                onExpandedChange = { expanded = it },
                label = stringResource(Res.string.activity_search),
            )
        },
        expanded = expanded,
        onExpandedChange = { expanded = it },
        outsideEndAction = {
            Text(stringResource(Res.string.common_cancel), color = colorScheme.primary,
                modifier = Modifier.clickable { expanded = false; onChange("") }.padding(start = 12.dp))
        },
    ) {}
}

@Composable
private fun RequestCard(connection: Connection, onClick: () -> Unit) = with(connection) {
    AppContentCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp), onClick = onClick) {
        val active = closed == 0L
        val unknown = stringResource(Res.string.dashboard_mode_unknown)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppBadge(network.ifBlank { protocol }.uppercase().ifBlank { unknown }, BadgeTone.INFO)
            Text(target, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = textStyles.body1)
            if (active) AppBadge(stringResource(Res.string.activity_active), BadgeTone.SUCCESS)
            else AppBadge(stringResource(Res.string.activity_closed), BadgeTone.NEUTRAL)
        }
        val subtitle = app.ifBlank { if (domain.isNotBlank()) destination else "" }
        if (subtitle.isNotBlank()) {
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = textStyles.body2, color = colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1.4f)) {
                Text(transfer(upload, download), style = textStyles.footnote1)
                val detail = if (active) transfer(uploadRate, downloadRate, true)
                    else connectionDate(closed)
                Text(detail, style = textStyles.footnote1, color = colorScheme.onSurfaceVariantSummary)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(inbound.ifBlank { unknown },
                    style = textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(outbound.ifBlank { unknown },
                    style = textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RequestDetails(item: Connection, canClose: Boolean, dismiss: () -> Unit, disconnect: () -> Unit) {
    val title = stringResource(Res.string.activity_details)
    // Web 首帧的本地化文本可能尚未加载，等标题就绪再创建弹层。
    if (title.isEmpty()) return
    AppBottomSheet(true, title, dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SelectionContainer {
                AppContentCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        DetailRow(Res.string.activity_started, connectionDate(item.started))
                        if (item.closed != 0L) DetailRow(Res.string.activity_ended, connectionDate(item.closed))
                        DetailRow(Res.string.dashboard_upload, formatBytes(item.upload))
                        DetailRow(Res.string.dashboard_download, formatBytes(item.download))
                        DetailRow(Res.string.activity_inbound, item.inbound)
                        DetailRow(Res.string.log_component_network, item.network.uppercase())
                        DetailRow(Res.string.activity_source, item.source)
                        DetailRow(Res.string.activity_target, item.destination)
                        DetailRow(Res.string.activity_domain, item.domain)
                        DetailRow(Res.string.activity_protocol, item.protocol)
                        DetailRow(Res.string.activity_rule, item.rule)
                        DetailRow(Res.string.activity_outbound, item.outbound)
                        DetailRow(Res.string.activity_outbound_type, item.outboundType)
                        DetailRow(Res.string.activity_chain, item.routeChain)
                        DetailRow(Res.string.activity_app, item.app)
                    }
                }
            }
            if (canClose) AppDialogButton(stringResource(Res.string.activity_close), disconnect,
                Modifier.fillMaxWidth(), role = DialogActionRole.Destructive)
        }
    }
}

@Composable
private fun connectionDate(ms: Long) = remember(ms) { formatDate(Instant.fromEpochMilliseconds(ms).toString()) }

@Composable
private fun DetailRow(label: StringResource, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(0.32f), color = colorScheme.onSurfaceVariantSummary, style = textStyles.body2)
        Text(value, Modifier.weight(0.68f), style = textStyles.body2)
    }
}
