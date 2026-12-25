package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.fanjv.netproxy.navigation.AppDestination
import com.fanjv.netproxy.navigation.MainPagerState
import com.fanjv.netproxy.navigation.Navigator
import com.fanjv.netproxy.navigation.Route
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationRailState
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ManagerWindow { Compact, Medium, Expanded }

class WindowChrome(
    val controlsWidth: Dp,
    val buttons: @Composable () -> Modifier,
    val dragArea: (overNavigation: (Dp) -> Boolean) -> Modifier,
)

private fun GlassNavigationRailState.shift(controls: Dp): Dp =
    (collapsedStart - 120.dp).coerceIn(-controls / 2, controls / 2) * (1f - progress)

internal val LocalWindowChrome = staticCompositionLocalOf<WindowChrome?> { null }

@Composable
internal fun Modifier.windowControls(enabled: Boolean = true): Modifier {
    val chrome = LocalWindowChrome.current
    return if (enabled && chrome != null) then(chrome.buttons()) else this
}

val LocalManagerWindow = staticCompositionLocalOf { ManagerWindow.Compact }
internal val LocalPrimaryTitleAlpha = staticCompositionLocalOf<() -> Float> { { 1f } }
private val LocalOverlayRail = staticCompositionLocalOf<GlassNavigationRailState?> { null }

internal fun classifyManagerWindow(width: Dp, height: Dp): ManagerWindow = when {
    width >= 1200.dp -> ManagerWindow.Expanded
    width >= 840.dp || (width >= 600.dp && height / width < 1.2f) -> ManagerWindow.Medium
    else -> ManagerWindow.Compact
}

@Composable
fun managerWindow(): ManagerWindow {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { classifyManagerWindow(size.width.toDp(), size.height.toDp()) }
}

@Composable
fun ManagerWindowLayout(
    destinations: List<AppDestination>,
    pager: MainPagerState,
    navigator: Navigator,
    showNavigation: Boolean,
    chrome: WindowChrome? = null,
    railExpanded: Boolean = LocalManagerWindow.current == ManagerWindow.Expanded,
    content: @Composable (primaryTitleAlpha: () -> Float) -> Unit,
) {
    val window = LocalManagerWindow.current
    val route = navigator.backStack.lastOrNull()
    val onDetail = route != Route.Main
    val wide = window != ManagerWindow.Compact && showNavigation
    val rail = rememberGlassNavigationRailState(initialExpanded = railExpanded)
    LaunchedEffect(window, railExpanded) { rail.expanded = railExpanded }
    val backdrop = if (wide) rememberBlurBackdrop() else null
    val titleAlpha = remember(wide, rail) { { if (wide) rail.progress else 1f } }
    val controls = chrome?.controlsWidth ?: 0.dp
    val overNavigation: (Dp) -> Boolean = remember(rail, controls, wide) {
        { x ->
            when {
                !wide -> false
                rail.progress == 1f -> x <= GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth
                rail.progress != 0f -> true
                else -> x - rail.shift(controls) - rail.collapsedStart in 0.dp..rail.collapsedWidth
            }
        }
    }
    Box(Modifier.fillMaxSize().then(chrome?.dragArea(overNavigation) ?: Modifier).background(MiuixTheme.colorScheme.surface)) {
        Box(Modifier.fillMaxSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop))) {
            CompositionLocalProvider(LocalOverlayRail provides rail.takeIf { wide }, LocalWindowChrome provides chrome) {
                content(titleAlpha)
            }
        }
        if (wide) {
            GlassNavigationRail(
                items = destinations.map {
                    val label = stringResource(it.labelRes)
                    GlassNavigationItem(it.icon, label, label)
                },
                selectedIndex = if (onDetail) -1 else pager.selectedPage,
                onSelect = { index ->
                    navigator.returnToMain {
                        pager.animateToPage(index, immediate = onDetail || rail.expanded)
                    }
                },
                backdrop = backdrop,
                state = rail,
                modifier = if (controls == 0.dp) Modifier else Modifier.padding(end = controls).offset {
                    // 先为系统按钮留位，再尽量居中；右边预留两个页面操作和间距。
                    IntOffset(rail.shift(controls).roundToPx(), 0)
                },
            )
        }
    }
}

@Composable
internal fun managerRailExpanded(): Boolean =
    LocalOverlayRail.current?.expanded ?: (LocalManagerWindow.current == ManagerWindow.Expanded)

@Composable
internal fun managerPaneInsets(reserveTop: Boolean = true): Modifier {
    val rail = LocalOverlayRail.current ?: return Modifier
    return Modifier
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
        .layout { measurable, constraints ->
            val progress = rail.progress.coerceIn(0f, 1f)
            val start = ((GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth) * progress).roundToPx()
            val top = if (reserveTop) {
                ((GlassNavigationRailDefaults.CollapsedTop + GlassNavigationRailDefaults.CollapsedHeight + 4.dp) *
                    (1f - progress)).roundToPx()
            } else 0
            val placeable = measurable.measure(constraints.offset(-start, -top))
            layout(constraints.constrainWidth(placeable.width + start), constraints.constrainHeight(placeable.height + top)) {
                placeable.placeRelative(start, top)
            }
        }
}

@Composable
internal fun ManagerPageFrame(primary: Boolean = false, content: @Composable () -> Unit) {
    // 转场覆盖整个窗口，只为前景内容保留导航空间。
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        Box(Modifier.fillMaxSize().then(managerPaneInsets(reserveTop = !primary)).clipToBounds()) { content() }
    }
}

@Composable
fun ManagerReadablePane(maxWidth: Dp = 760.dp, content: @Composable () -> Unit) {
    val width = if (LocalManagerWindow.current == ManagerWindow.Compact) Dp.Infinity else maxWidth
    val rail = LocalOverlayRail.current
    val contentMotion = if (rail != null) {
        val transition = LocalNavTransitionScope.current
        val towardStart = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f
        Modifier.graphicsLayer {
            // 退场页先收掉居中留白，保留官方视差和遮罩，让内容更早进入玻璃侧栏下方。
            val gutter = (size.width - width.toPx()).coerceAtLeast(0f) / 2f
            val covered = (transition.relativeDepth * 2f).coerceIn(0f, 1f)
            translationX = towardStart * gutter * covered * rail.progress
        }
    } else Modifier
    Box(Modifier.fillMaxSize().then(contentMotion), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = width).fillMaxSize()) { content() }
    }
}
