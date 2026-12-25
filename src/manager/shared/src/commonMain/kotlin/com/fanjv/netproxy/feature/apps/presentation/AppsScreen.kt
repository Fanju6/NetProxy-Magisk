package com.fanjv.netproxy.feature.apps.presentation

import com.fanjv.netproxy.core.ui.component.PlatformBackHandler
import com.fanjv.netproxy.core.ui.component.platformUiActions
import androidx.compose.ui.platform.LocalLocale
import com.fanjv.netproxy.core.ui.component.platformAppIcon
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.fanjv.netproxy.core.ui.component.AppDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.fanjv.netproxy.core.ui.userMessage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.ManagerMenu
import com.fanjv.netproxy.core.ui.component.windowControls
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.glass.glassSearchBarTransition
import top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.graphics.graphicsLayer
import com.fanjv.netproxy.core.ui.component.StatusTag
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.component.rememberCommitOnLeave
import com.fanjv.netproxy.feature.apps.data.AppIconCache
import top.yukonga.miuix.kmp.basic.BasicComponent
import com.fanjv.netproxy.core.ui.component.AppContentCard
import top.yukonga.miuix.kmp.basic.Icon
import com.fanjv.netproxy.core.ui.component.AppBarButton as IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import com.fanjv.netproxy.core.ui.component.AppTopAppBar as TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import top.yukonga.miuix.kmp.utils.scrollEndHaptic


@Composable
fun AppIcon(
    app: AppInfoModel,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val iconRevision = AppIconCache.revision
    var icon by remember(app.id) {
        mutableStateOf(AppIconCache.cachedIcon(app.iconKey))
    }

    LaunchedEffect(app.iconKey, iconRevision) {
        AppIconCache.cachedIcon(app.iconKey)?.let { icon = it }
    }

    Box(
        modifier = modifier
            .requiredSize(40.dp)
            .clip(RoundedCornerShape(10.dp)),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        if (icon != null) {
            androidx.compose.foundation.Image(
                bitmap = icon!!,
                contentDescription = null,
                modifier = Modifier.requiredSize(40.dp),
                colorFilter = if (enabled) null else remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) },
                contentScale = ContentScale.Fit
            )
        } else {
            Icon(
                imageVector = platformAppIcon(),
                contentDescription = null,
                modifier = Modifier.requiredSize(24.dp),
                tint = colorScheme.onBackground.copy(alpha = 0.5f)
            )
        }
    }
}

/** App policy stays on the page; the official overlay owns search interaction. */
@Composable
fun AppsScreen(
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    viewModel: AppsViewModel,
    onBack: (() -> Unit)? = null,
) {
    val apps by viewModel.state.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    for (currentList in listOf(listState, searchListState)) {
        LaunchedEffect(currentList, apps.masterAppList, lifecycle) {
            snapshotFlow {
                val active = (currentList === listState) != searching
                (if (active) currentList.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } else emptyList()) to AppIconCache.generation
            }.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
                .distinctUntilChanged().collectLatest { (visible, _) ->
                    try { viewModel.loadIcons(visible) }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) { }
                }
        }
    }
    LaunchedEffect(LocalLocale.current) { viewModel.load(force = apps.hasLoadedApps) }
    LaunchedEffect(searching) { if (!searching) viewModel.updateSearch("") }
    val commitOnLeave = rememberCommitOnLeave(viewModel::requestPolicyFlush)
    val leave: () -> Unit = { commitOnLeave { onBack?.invoke() } }
    PlatformBackHandler(enabled = onBack != null && !searching &&
        (apps.hasPendingPolicy || apps.requiresPolicyReload)) { leave() }
    val scroll = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageAlpha by rememberGlassSearchBarAlpha(searching)
    val allApps = remember(apps.allApps, apps.proxiedApps, apps.appSelectedFirst,
        apps.appReverseSort) { apps.orderedApps() }
    val results = remember(apps.searchResults, apps.proxiedApps, apps.appSelectedFirst,
        apps.appReverseSort) { apps.orderedApps(apps.searchResults) }
    val platform = platformUiActions()
    val snackbar = rememberAppSnackbarHostState()
    val scope = rememberCoroutineScope()
    suspend fun showNotice(message: String) {
        if (!platform.toast(message)) snackbar.showSnackbar(message)
    }
    val ready = apps.policyConfirmed
    fun notify(message: StringResource) { scope.launch { showNotice(getString(message)) } }
    var pending by remember(apps.appProxyMode, ready) { mutableStateOf<Set<String>?>(null) }
    // A manual change while scanning takes precedence over the pending result.
    var scanning by remember(ready, apps.proxyApps, apps.bypassApps) { mutableStateOf(false) }
    if (scanning) {
        LaunchedEffect(Unit) {
            try {
                viewModel.smartSelect()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showNotice(error.userMessage())
            } finally {
                scanning = false
            }
        }
    }
    pending?.let { selected ->
        AppDialog(show = true, title = stringResource(Res.string.apps_import), onDismissRequest = { pending = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.apps_import_confirm, selected.size))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppDialogButton(stringResource(Res.string.common_cancel), modifier = Modifier.weight(1f), onClick = { pending = null })
                    AppDialogButton(stringResource(Res.string.common_confirm), modifier = Modifier.weight(1f), role = DialogActionRole.Primary,
                        onClick = { viewModel.replaceSelection(selected); pending = null })
                }
            }
        }
    }
    val entries = listOf(
        DropdownEntry(items = listOf(
            DropdownItem(text = stringResource(Res.string.proxy_mode_on), enabled = ready, selected = ready && apps.appProxyEnabled,
                onClick = { viewModel.setProxySettings(true) }),
            DropdownItem(text = stringResource(Res.string.proxy_mode_off), enabled = ready, selected = ready && !apps.appProxyEnabled,
                onClick = { viewModel.setProxySettings(false) }),
        )),
        DropdownEntry(items = listOf(
            DropdownItem(text = stringResource(Res.string.settings), children = listOfNotNull(
                DropdownItem(text = stringResource(Res.string.app_proxy_mode_blacklist), enabled = ready, selected = ready && apps.appProxyMode == "blacklist",
                    onClick = { viewModel.setProxySettings(apps.appProxyEnabled, "blacklist") }),
                DropdownItem(text = stringResource(Res.string.app_proxy_mode_whitelist), enabled = ready, selected = ready && apps.appProxyMode == "whitelist",
                    onClick = { viewModel.setProxySettings(apps.appProxyEnabled, "whitelist") }),
                if (viewModel.desktop) null else DropdownItem(text = stringResource(Res.string.show_system_apps), selected = apps.showSystemApps,
                    onClick = { viewModel.setShowSystemApps(!apps.showSystemApps) }),
                DropdownItem(text = stringResource(Res.string.app_selected_first), selected = apps.appSelectedFirst,
                    onClick = { viewModel.setSelectedFirst(!apps.appSelectedFirst) }),
                DropdownItem(text = stringResource(Res.string.app_reverse_sort), selected = apps.appReverseSort,
                    onClick = { viewModel.setReverseSort(!apps.appReverseSort) }),
                if (viewModel.desktop) null else DropdownItem(text = stringResource(Res.string.app_show_package_name), selected = apps.appShowPackageName,
                    onClick = { viewModel.setShowPackageName(!apps.appShowPackageName) }),
            )),
            DropdownItem(text = stringResource(Res.string.apps_actions), children = listOfNotNull(
                if (viewModel.desktop) null else DropdownItem(text = stringResource(Res.string.apps_smart), onClick = {
                    when {
                        !ready || !apps.hasLoadedApps || apps.isFilteringApps -> notify(Res.string.apps_not_ready)
                        apps.allApps.isEmpty() -> notify(Res.string.no_apps_found)
                        else -> scanning = true
                    }
                }),
                DropdownItem(text = stringResource(Res.string.apps_export), onClick = {
                    when {
                        !ready -> notify(Res.string.apps_not_ready)
                        apps.proxiedApps.isEmpty() -> notify(Res.string.apps_empty_selection)
                        else -> {
                            scope.launch {
                                if (platform.copy("NetProxy", apps.proxiedApps.sorted().joinToString("\n"))) {
                                    showNotice(getString(Res.string.apps_copied))
                                }
                            }
                        }
                    }
                }),
                DropdownItem(text = stringResource(Res.string.apps_import), onClick = {
                    if (!ready || !apps.hasLoadedApps) {
                        notify(Res.string.apps_not_ready)
                    } else {
                        scope.launch {
                            val ids = apps.clipboardSelection(platform.paste().orEmpty())
                            if (ids.isEmpty()) showNotice(getString(Res.string.apps_no_match))
                            else pending = ids
                        }
                    }
                }),
            )),
        )),
    )
    ManagerMenu(entries, stringResource(Res.string.more_actions)) { moreButton ->
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                snackbarHost = { AppSnackbarHost(snackbar) },
                topBar = {
                    BlurredBar(backdrop) {
                        TopAppBar(
                            title = stringResource(Res.string.proxy_apps),
                            modifier = Modifier.glassSearchBarTransition(searching) { pageAlpha },
                            scrollBehavior = scroll,
                            contentOffset = {
                                if (listState.canScrollBackward) -1f else scroll.state.heightOffset
                            },
                            navigationIcon = { onBack?.let { BackIconButton(onClick = leave) } },
                            actions = {
                                IconButton(onClick = { searching = true }, enabled = apps.hasLoadedApps) {
                                    Icon(MiuixIcons.Symbol.Search.toImageVector(), stringResource(Res.string.search), tint = colorScheme.onSurface)
                                }
                                moreButton()
                            },
                        )
                    }
                },
                contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
            ) { padding ->
                val direction = LocalLayoutDirection.current
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pageAlpha }
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
                    if (!apps.hasLoadedApps) {
                        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            InfiniteProgressIndicator()
                        }
                    } else {
                        // Read the collapsing bar inset during layout, with one origin for the header and list.
                        val contentPadding = remember(padding, bottomPadding) {
                            object : PaddingValues by PaddingValues(0.dp) {
                                override fun calculateTopPadding() = padding.calculateTopPadding() + 12.dp
                                override fun calculateBottomPadding() = bottomPadding + 80.dp
                            }
                        }
                        PullToRefresh(
                            modifier = Modifier.padding(
                                start = padding.calculateStartPadding(direction),
                                end = padding.calculateEndPadding(direction),
                            ),
                            isRefreshing = apps.isLoadingApps,
                            onRefresh = { viewModel.load(force = true) },
                            pullToRefreshState = rememberPullToRefreshState(),
                            refreshTexts = listOf(stringResource(Res.string.refresh_pulling), stringResource(Res.string.refresh_release),
                                stringResource(Res.string.refresh_refresh), stringResource(Res.string.refresh_complete)),
                            contentPadding = contentPadding,
                        ) {
                            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().scrollEndHaptic()
                                .appBarOverscroll(scroll).nestedScroll(scroll.nestedScrollConnection),
                                contentPadding = contentPadding, overscrollEffect = null) {
                                if (apps.error.isNotBlank()) item("error") {
                                    Text(apps.error, Modifier.padding(14.dp), color = colorScheme.error)
                                }
                                if (apps.requiresPolicyReload) item("reload") {
                                    TextButton(stringResource(Res.string.routing_reload_draft), viewModel::discardPolicyAndReload)
                                }
                                items(allApps, key = AppInfoModel::id, contentType = { "app_item" }) { app ->
                                    AppItem(app, apps.appShowPackageName, app.id in apps.proxiedApps, 10.dp,
                                        enabled = apps.appProxyEnabled) { viewModel.toggle(app.id) }
                                }
                            }
                        }
                    }
                }
            }
            val searchResultTopPadding = 12.dp
            GlassSearchOverlay(
                expanded = searching,
                onDismissRequest = { searching = false },
                scrollMaterialThreshold = GlassSearchOverlayDefaults.VerticalPadding + searchResultTopPadding,
                label = stringResource(Res.string.search),
                horizontalInsetsModifier = Modifier.windowControls(searching).windowInsetsPadding(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                searchIcon = MiuixIcons.Symbol.Search.toImageVector(),
                closeIcon = MiuixIcons.Symbol.Close1.toImageVector(),
                scrollOffset = { if (searchListState.firstVisibleItemIndex > 0) Float.MAX_VALUE
                    else searchListState.firstVisibleItemScrollOffset.toFloat() },
            ) { query ->
                LaunchedEffect(query) { viewModel.updateSearch(query); searchListState.scrollToItem(0) }
                val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                    GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2 +
                    searchResultTopPadding
                LazyColumn(state = searchListState, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = top, bottom = bottomPadding + 12.dp),
                    overscrollEffect = null) {
                    if (apps.error.isNotBlank()) item("error") {
                        Text(apps.error, Modifier.padding(14.dp), color = colorScheme.error)
                    }
                    if (apps.requiresPolicyReload) item("reload") {
                        TextButton(stringResource(Res.string.routing_reload_draft), viewModel::discardPolicyAndReload)
                    }
                    if (apps.appSearchQuery == query && !apps.isFilteringApps &&
                        query.isNotBlank() && results.isEmpty()) item("empty") {
                        Text(stringResource(Res.string.search_no_results), Modifier.padding(24.dp))
                    }
                    items(if (apps.appSearchQuery == query && !apps.isFilteringApps) results else emptyList(),
                        key = AppInfoModel::id, contentType = { "app_item" }) { app ->
                        AppItem(app, apps.appShowPackageName, app.id in apps.proxiedApps, 10.dp,
                            enabled = apps.appProxyEnabled) {
                            if (apps.appSelectedFirst) searchListState.requestScrollToItem(
                                searchListState.firstVisibleItemIndex, searchListState.firstVisibleItemScrollOffset)
                            viewModel.toggle(app.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppItem(
    app: AppInfoModel,
    showPackageName: Boolean,
    isProxied: Boolean,
    spacing: androidx.compose.ui.unit.Dp,
    enabled: Boolean,
    onClick: () -> Unit
) {
    AppContentCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = spacing)
            .fillMaxWidth()
    ) {
        BasicComponent(
            enabled = enabled,
            onClick = onClick.takeIf { enabled },
            startAction = {
                Box(
                    modifier = Modifier
                        .requiredWidth(56.dp)
                        .padding(start = 12.dp)
                ) {
                    AppIcon(
                        app = app,
                        enabled = enabled,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            },
            endActions = {
                if (app.userId.isNotEmpty() && app.userId != "0") {
                    StatusTag(
                        label = stringResource(
                            Res.string.app_users_label,
                            app.userId
                        ),
                        backgroundColor = colorScheme.secondaryContainer.copy(alpha = 0.8f),
                        contentColor = colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
                top.yukonga.miuix.kmp.basic.Checkbox(
                    modifier = Modifier.padding(end = 12.dp),
                    state = androidx.compose.ui.state.ToggleableState(isProxied),
                    enabled = enabled,
                    onClick = onClick.takeIf { enabled }
                )
            }
        ) {
            Text(
                text = app.label,
                modifier = Modifier.basicMarquee(),
                fontSize = top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight(550),
                color = colorScheme.onBackground,
                maxLines = 1,
                softWrap = false
            )
            if (showPackageName && app.packageName != app.label) {
                Text(
                    text = app.packageName,
                    modifier = Modifier.basicMarquee(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
