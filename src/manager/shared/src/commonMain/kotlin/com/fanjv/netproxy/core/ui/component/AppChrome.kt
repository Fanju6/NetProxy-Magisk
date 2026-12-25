package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal val LocalBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalManagerBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

enum class DialogActionRole { Normal, Primary, Destructive }

@Composable
fun dialogTextFieldColors(isError: Boolean = false): TextFieldColors {
    return GlassTextFieldDefaults.textFieldColors(
        borderColor = if (isError) colorScheme.error else colorScheme.primary,
    )
}

@Composable
fun AppDialogButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, role: DialogActionRole = DialogActionRole.Normal,
) {
    GlassDialogButton(
        onClick, modifier, enabled = enabled,
        role = when (role) {
            DialogActionRole.Normal -> GlassDialogButtonRole.Normal
            DialogActionRole.Primary -> GlassDialogButtonRole.Primary
            DialogActionRole.Destructive -> GlassDialogButtonRole.Destructive
        },
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, style = textStyles.button, textAlign = TextAlign.Center)
    }
}

fun Modifier.appBarOverscroll(scroll: ScrollBehavior) =
    overScrollVertical(onOffsetChanged = { scroll.state.overscrollOffset = it })

@Composable
fun AppDropdown(
    title: String, items: List<String>, selectedIndex: Int,
    modifier: Modifier = Modifier, enabled: Boolean = true, startAction: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = BasicComponentDefaults.InsideMargin,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(), onSelectedIndexChange: (Int) -> Unit,
) {
    GlassDropdownPreference(title = title, titleColor = titleColor, items = items, selectedIndex = selectedIndex,
        enabled = enabled, modifier = modifier, startAction = startAction, insideMargin = insideMargin,
        backdrop = glassBackdrop(LocalManagerBackdrop.current), onSelectedIndexChange = onSelectedIndexChange)
}

@Composable
fun AppBarButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    // GlassIconButton 不提供 enabled，保留点击保护和无障碍禁用语义。
    GlassIconButton(
        onClick = { if (enabled) onClick() },
        backdrop = glassBackdrop(LocalBarBackdrop.current),
        modifier = if (enabled) Modifier else Modifier.semantics { disabled() },
        content = content,
    )
}

@Composable
fun ManagerNavigationBar(items: List<NavigationItem>, selected: Int, onSelect: (Int) -> Unit,
    backdrop: LayerBackdrop?, modifier: Modifier) {
    val scene = glassBackdrop(backdrop)
    BoxWithConstraints(
        modifier.fillMaxWidth().padding(top = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassNavigationBar(
            items.map { GlassNavigationItem(it.icon, it.label, it.label) }, selected, onSelect,
            backdrop = scene,
            modifier = Modifier.padding(horizontal = if (maxWidth < 360.dp) 16.dp else 24.dp)
                .widthIn(max = 410.dp),
        )
    }
}

@Composable
fun AppTopAppBar(
    title: String, modifier: Modifier = Modifier, compact: Boolean = false,
    subtitle: String = "", scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    contentOffset: (() -> Float)? = null,
    titleAlpha: () -> Float = { 1f },
) {
    val backdrop = LocalBarBackdrop.current
    val primaryTitleAlpha = LocalPrimaryTitleAlpha.current
    val expandable = !compact && LocalManagerWindow.current == ManagerWindow.Compact
    val state = scrollBehavior?.state
    val scrolled by remember(state, contentOffset) {
        derivedStateOf {
            contentOffset?.invoke()?.let { it < 0f }
                ?: (state == null || minOf(state.contentOffset, state.heightOffset) < 0f)
        }
    }
    val chrome = LocalWindowChrome.current
    val controls = chrome?.controlsWidth ?: 0.dp
    var reserved by remember(controls) { mutableStateOf(0.dp) }
    val bar = if (controls == 0.dp) modifier else {
        val density = LocalDensity.current
        val windowWidth = LocalWindowInfo.current.containerSize.width
        modifier.onGloballyPositioned { coordinates ->
            // 内容列已有的右侧留白可抵消窗口按钮宽度。
            val position = coordinates.positionInWindow()
            val space = windowWidth - position.x - coordinates.size.width
            reserved = with(density) {
                if (position.y >= 52.dp.toPx()) 0.dp else (controls - space.coerceAtLeast(0f).toDp()).coerceAtLeast(0.dp)
            }
        }
    }
    GlassTopAppBar(
        title = title, isContentScrolled = scrolled, modifier = bar,
        expandable = expandable,
        backdrop = glassBackdrop(backdrop),
        largeTitle = if (expandable) title else "",
        subtitle = subtitle, scrollBehavior = scrollBehavior, titleAlpha = { titleAlpha() * primaryTitleAlpha() },
        progressiveBlur = glassBackdrop(backdrop) != null,
        navigationIcon = { if (chrome == null) navigationIcon() else Box(chrome.buttons()) { navigationIcon() } },
        actions = {
            Row(Modifier.padding(end = reserved).windowControls(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        },
        bottomContent = bottomContent)
}

@Composable
fun AppDialog(
    show: Boolean, title: String? = null, summary: String? = null,
    onDismissRequest: (() -> Unit)? = null, onDismissFinished: (() -> Unit)? = null,
    insideMargin: DpSize? = null, content: @Composable () -> Unit,
) {
    GlassDialog(onDismissRequest = { onDismissRequest?.invoke() }, show = show,
        backdrop = glassBackdrop(LocalManagerBackdrop.current), title = title, summary = summary,
        onDismissFinished = onDismissFinished, insideMargin = insideMargin ?: DialogDefaults.insideMargin,
        content = content)
}

@Composable
fun AppBottomSheet(
    show: Boolean, title: String? = null, onDismissRequest: () -> Unit,
    allowDismiss: Boolean = true, onDismissFinished: (() -> Unit)? = null,
    startAction: (@Composable () -> Unit)? = null, endAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    GlassBottomSheet(
        onDismissRequest = onDismissRequest,
        show = show,
        backdrop = glassBackdrop(LocalManagerBackdrop.current),
        title = title,
        allowDismiss = allowDismiss,
        onDismissFinished = onDismissFinished,
        startAction = startAction,
        endAction = endAction,
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.tappableElement.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ),
    ) {
        // 玻璃延伸至手势栏，控件留在安全区内。
        Box(Modifier.navigationBarsPadding()) { content() }
    }
}

@Composable
fun AppSheetMoreMenu(entry: DropdownEntry, description: String) {
    val expanded = remember { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()
    val icon = MiuixIcons.Symbol.More.toImageVector()
    val backdrop = glassBackdrop(LocalManagerBackdrop.current)
    GlassIconButton(
        onClick = { expanded.value = !expanded.value },
        modifier = Modifier.glassPopupAnchor(anchor, GlassTopAppBarDefaults.ButtonSize / 2, floating = true),
    ) {
        Icon(icon, description, Modifier.glassPopupAnchorContent(anchor), tint = colorScheme.onSurface)
    }
    // 在弹窗外承载菜单，避免被标题按钮的尺寸裁剪。
    PopupLayout(visible = expanded, enableWindowDim = false, enableBackHandler = false) {
        Box(Modifier.fillMaxSize()) {
            GlassIconDropdownMenu(
                show = expanded.value, onDismissRequest = { expanded.value = false }, anchor = anchor,
                anchorContent = { Icon(icon, null, tint = colorScheme.onSurface) },
                entries = listOf(entry), backdrop = backdrop,
            )
        }
    }
}

@Composable
fun ManagerMenu(
    entries: List<DropdownEntry>,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = MiuixIcons.Symbol.More.toImageVector(),
    page: @Composable (@Composable () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()
    val scene = rememberBlurBackdrop()
    Box(Modifier.fillMaxSize()) {
        // 采样只包含页面和锚点，不包含浮层本身。
        Box(Modifier.fillMaxSize().then(if (scene == null) Modifier else Modifier.layerBackdrop(scene))) {
            page {
                GlassIconButton(onClick = { expanded = !expanded },
                    modifier = Modifier.glassPopupAnchor(anchor, GlassTopAppBarDefaults.ButtonSize / 2, floating = true)) {
                    Icon(icon, description, Modifier.glassPopupAnchorContent(anchor), tint = colorScheme.onSurface)
                }
            }
        }
        GlassIconDropdownMenu(show = expanded, onDismissRequest = { expanded = false }, anchor = anchor,
            anchorContent = { Icon(icon, null, tint = colorScheme.onSurface) },
            entries = entries, backdrop = glassBackdrop(scene),
            collapseOnSelection = true)
    }
}

private fun glassBackdrop(backdrop: LayerBackdrop?): LayerBackdrop? = backdrop?.takeIf { platformSupportsGlassBlur() }

internal expect fun platformSupportsGlassBlur(): Boolean
