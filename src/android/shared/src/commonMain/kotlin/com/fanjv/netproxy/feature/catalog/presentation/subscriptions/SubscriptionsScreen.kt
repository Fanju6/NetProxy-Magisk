package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.heightIn
import com.fanjv.netproxy.core.ui.component.ManagerMenu
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.component.AppBarButton
import com.fanjv.netproxy.core.ui.component.AppBottomSheet as OverlayBottomSheet
import com.fanjv.netproxy.core.ui.component.AppContentCard
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.AppOverlayList
import com.fanjv.netproxy.core.ui.component.AppOverlayListDivider
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import com.fanjv.netproxy.core.ui.component.dialogTextFieldColors
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import com.fanjv.netproxy.feature.catalog.presentation.nodes.CatalogNodesViewModel
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 资源页：本地节点与 URL 订阅。 */
@Composable
fun SubscriptionsScreen(
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    isActive: Boolean = true,
    nodes: CatalogNodesViewModel,
    viewModel: SubscriptionsViewModel,
    pickFile: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nodeState by nodes.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val snackbarHostState = rememberAppSnackbarHostState()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    var showAddActions by remember { mutableStateOf(false) }
    var createGroup by remember { mutableStateOf(false) }
    var addNode by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf("") }
    val locals = state.groups.filter { it.type == "local" }
    var pendingImport by remember { mutableStateOf<Boolean?>(null) }
    var link by remember { mutableStateOf("") }

    fun startImport(singleLink: Boolean, group: CatalogGroupSummary? = locals.singleOrNull()) {
        showAddActions = false
        pendingImport = null
        when {
            locals.isEmpty() -> createGroup = true
            group == null -> pendingImport = singleLink
            else -> {
                targetId = group.id
                if (singleLink) addNode = true
                else pickFile(targetId)
            }
        }
    }

    LifecycleResumeEffect(isActive) {
        viewModel.setVisible(isActive)
        onPauseOrDispose { if (isActive) viewModel.setVisible(false) }
    }

    val noticeText = if (state.error !is UiText.Empty) state.error else state.notice
    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = noticeText.resolve(),
        isError = state.error !is UiText.Empty,
        hostState = snackbarHostState,
        onConsumed = viewModel::clearNotice
    )
    val nodeNotice = if (nodeState.error !is UiText.Empty) nodeState.error else nodeState.notice
    SnackbarNoticeEffect(
        eventId = nodeState.noticeId,
        message = nodeNotice.resolve(),
        isError = nodeState.error !is UiText.Empty,
        hostState = snackbarHostState,
        onConsumed = nodes::clearNotice
    )
    LaunchedEffect(nodeState.noticeId) {
        if (nodeState.noticeId > 0) viewModel.refresh(silent = true)
    }

    val actions = listOf(DropdownEntry(items = listOf(
        DropdownItem(text = stringResource(Res.string.resource_add), onClick = { showAddActions = true }),
        DropdownItem(text = stringResource(Res.string.local_group_create), onClick = { createGroup = true }),
    )))
    ManagerMenu(actions, stringResource(Res.string.common_add), MiuixIcons.Symbol.Add.toImageVector()) { addButton ->
        Scaffold(
            snackbarHost = {
                AppSnackbarHost(snackbarHostState, Modifier.padding(bottom = bottomPadding))
            },
            topBar = {
                BlurredBar(backdrop) {
                    TopAppBar(
                        title = stringResource(Res.string.resources),
                        scrollBehavior = scrollBehavior,
                        actions = {
                            if (state.groups.any { it.type == "subscription" }) {
                                AppBarButton(
                                    enabled = state.operation.isEmpty(),
                                    onClick = viewModel::updateAll
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                                        contentDescription = stringResource(Res.string.subscription_update_all),
                                        tint = colorScheme.onSurface
                                    )
                                }
                            }
                            addButton()
                        }
                    )
                }
            },
            contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
        ) { innerPadding ->
            val direction = LocalLayoutDirection.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
            ) {
                when {
                    state.groups.isEmpty() -> ContentStatus(
                        padding = PaddingValues(top = innerPadding.calculateTopPadding(),
                            bottom = innerPadding.calculateBottomPadding() + bottomPadding),
                        text = stringResource(if (state.loadFailed) Res.string.subscriptions_read_failed else Res.string.subscription_empty),
                        loading = state.loading,
                    )

                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .scrollEndHaptic()
                            .appBarOverscroll(scrollBehavior)
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = innerPadding.calculateStartPadding(direction) + 12.dp,
                            top = innerPadding.calculateTopPadding() + 12.dp,
                            end = innerPadding.calculateEndPadding(direction) + 12.dp,
                            bottom = innerPadding.calculateBottomPadding() + bottomPadding + 84.dp
                        ),
                        overscrollEffect = null
                    ) {
                        items(state.groups, key = CatalogGroupSummary::id) { group ->
                            CatalogGroupCard(
                                group = group,
                                busy = state.operation.isNotEmpty(),
                                onUpdate = { viewModel.updateSubscription(group.id) },
                                onDelete = { viewModel.remove(group.id) },
                                onEdit = { navigator.push(Route.SubscriptionDetails(group.id)) },
                            )
                        }
                    }
                }
            }
        }
    }

    SubscriptionUpdateSheet(state.operation)
    OverlayBottomSheet(
        show = showAddActions,
        title = stringResource(Res.string.common_add),
        onDismissRequest = { showAddActions = false },
    ) {
        AppOverlayList(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            BasicComponent(
                title = stringResource(Res.string.subscription_add_url),
                enabled = true,
                startAction = { ResourceActionIcon(MiuixIcons.Symbol.CloudFill.toImageVector()) },
                onClick = {
                    showAddActions = false
                    navigator.push(Route.SubscriptionEdit(""))
                },
            )
            AppOverlayListDivider()
            BasicComponent(
                title = stringResource(Res.string.node_single_link),
                summary = stringResource(Res.string.node_single_link_summary),
                startAction = { ResourceActionIcon(MiuixIcons.Symbol.Link.toImageVector()) },
                enabled = nodeState.operation.isEmpty(),
                onClick = { startImport(true) },
            )
            AppOverlayListDivider()
            BasicComponent(
                title = stringResource(Res.string.node_local_file),
                summary = stringResource(Res.string.node_local_file_summary),
                startAction = { ResourceActionIcon(MiuixIcons.Symbol.Folder.toImageVector()) },
                enabled = nodeState.operation.isEmpty(),
                onClick = { startImport(false) },
            )
        }
    }
    pendingImport?.let { action ->
        OverlayDialog(show = true, title = stringResource(Res.string.local_group_target),
            onDismissRequest = { pendingImport = null }) {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(locals, key = CatalogGroupSummary::id) { group ->
                    BasicComponent(title = group.displayName(), onClick = { startImport(action, group) })
                }
            }
        }
    }
    if (createGroup) {
        var name by remember { mutableStateOf("") }
        OverlayDialog(show = true, title = stringResource(Res.string.local_group_create),
            onDismissRequest = { createGroup = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(value = name, onValueChange = { name = it }, singleLine = true,
                    colors = dialogTextFieldColors(), label = stringResource(Res.string.policy_group_name),
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f),
                        onClick = { createGroup = false })
                    AppDialogButton(stringResource(Res.string.common_add), modifier = Modifier.weight(1f),
                        enabled = name.isNotBlank() && state.operation.isEmpty(), role = DialogActionRole.Primary,
                        onClick = { viewModel.createLocal(name); createGroup = false })
                }
            }
        }
    }
    OverlayDialog(
        show = addNode,
        title = stringResource(Res.string.node_add_single),
        onDismissRequest = { addNode = false; link = "" },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTextField(
                colors = dialogTextFieldColors(),
                value = link,
                onValueChange = { link = it },
                label = stringResource(Res.string.node_link_label),
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(
                    text = stringResource(Res.string.common_cancel),
                    onClick = { addNode = false; link = "" },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(Res.string.common_add),
                    enabled = link.isNotBlank() && nodeState.operation.isEmpty(),
                    role = DialogActionRole.Primary,
                    onClick = { nodes.addNode(targetId, link); addNode = false; link = "" },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CatalogGroupCard(
    group: CatalogGroupSummary,
    busy: Boolean,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
    onEdit: (() -> Unit)?
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    val isSubscription = group.type == "subscription"
    val usage = group.usage
    val used = (usage?.upload ?: 0L) + (usage?.download ?: 0L)
    val total = usage?.total ?: 0L
    val updatedAt = group.lastSuccessAt.ifBlank { group.updatedAt }

    AppContentCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
        onClick = onEdit
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = group.displayName(),
                modifier = Modifier.weight(1f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (!isSubscription) {
                        stringResource(Res.string.subscription_node_count, group.nodeCount)
                    } else if (total > 0) {
                        stringResource(
                            Res.string.subscription_usage,
                            formatBytes(used),
                            formatBytes(total)
                        )
                    } else {
                        stringResource(Res.string.subscription_no_usage)
                    },
                    modifier = Modifier.padding(top = 2.dp),
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary
                )
                Text(
                    text = if (updatedAt.isNotBlank()) {
                        stringResource(
                            Res.string.subscription_updated_at,
                            stringResource(
                                if (isSubscription) {
                                    Res.string.subscription_updated_label
                                } else {
                                    Res.string.local_config_modified_label
                                }
                            ),
                            formatDate(updatedAt)
                        )
                    } else {
                        stringResource(
                            if (isSubscription) {
                                Res.string.subscription_not_updated
                            } else {
                                Res.string.local_config_modified_at
                            }
                        )
                    },
                    modifier = Modifier.padding(top = 2.dp),
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary
                )
            }

            Spacer(Modifier.width(8.dp))

            IconButton(
                enabled = onEdit != null,
                onClick = { onEdit?.invoke() },
                minHeight = 35.dp,
                minWidth = 35.dp,
                backgroundColor = colorScheme.secondaryContainer
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = MiuixIcons.Symbol.More.toImageVector(),
                    contentDescription = stringResource(
                        if (isSubscription) Res.string.subscription_details
                        else Res.string.local_config_details
                    ),
                    tint = colorScheme.onSurfaceVariantSummary
                )
            }
            if (isSubscription) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onUpdate,
                    enabled = !busy,
                    minHeight = 35.dp,
                    minWidth = 35.dp,
                    backgroundColor = colorScheme.secondaryContainer
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                        contentDescription = stringResource(Res.string.common_update),
                        tint = colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { showDeleteDialog = true },
                enabled = !busy,
                minHeight = 35.dp,
                minWidth = 35.dp,
                backgroundColor = colorScheme.secondaryContainer
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                    contentDescription = stringResource(Res.string.common_delete),
                    tint = colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }

    OverlayDialog(
        show = showDeleteDialog,
        title = stringResource(Res.string.resource_delete_title),
        onDismissRequest = { showDeleteDialog = false }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (isSubscription) stringResource(Res.string.subscription_delete_message, group.name)
                else stringResource(Res.string.local_group_delete_message, group.displayName()))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppDialogButton(
                    text = stringResource(Res.string.common_cancel),
                    modifier = Modifier.weight(1f),
                    onClick = { showDeleteDialog = false }
                )
                AppDialogButton(
                    text = stringResource(Res.string.common_confirm),
                    modifier = Modifier.weight(1f),
                    role = DialogActionRole.Destructive,
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                )
            }
        }
    }
}


@Composable
fun CatalogGroupSummary.displayName(): String =
    if (type == "local" && id == "default" && (name == "default" || name == "本地配置")) {
        stringResource(Res.string.node_local_config)
    } else name

@Composable
private fun ResourceActionIcon(imageVector: androidx.compose.ui.graphics.vector.ImageVector, destructive: Boolean = false) {
    Icon(
        imageVector = imageVector,
        modifier = Modifier.size(22.dp),
        tint = if (destructive) colorScheme.error else colorScheme.onSurfaceVariantSummary,
        contentDescription = null
    )
}

/** 新增/编辑 URL 订阅。敏感字段只通过 root CLI 的私有契约读取。 */
