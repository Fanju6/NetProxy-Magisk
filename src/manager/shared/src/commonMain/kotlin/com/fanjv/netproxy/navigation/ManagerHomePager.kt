package com.fanjv.netproxy.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.fanjv.netproxy.core.ui.component.LocalManagerWindow
import com.fanjv.netproxy.core.ui.component.ManagerNavigationBar
import com.fanjv.netproxy.core.ui.component.ManagerReadablePane
import com.fanjv.netproxy.core.ui.component.ManagerWindow
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop

@Composable
fun ManagerHomePager(
    destinations: List<AppDestination>,
    state: MainPagerState,
    page: @Composable (AppDestination, Dp, Boolean) -> Unit,
) = key(destinations) {
    // 断开连接时主页面从四项变为两项，分页器和导航条不能沿用旧索引。
    val compact = LocalManagerWindow.current == ManagerWindow.Compact
    ManagerHomeScaffold(destinations, state.selectedPage, { state.animateToPage(it) }) { modifier, bottomPadding ->
        HorizontalPager(
            state = state.pagerState,
            key = { destinations[it] },
            beyondViewportPageCount = 1,
            userScrollEnabled = compact && destinations.size > 1,
            modifier = modifier,
        ) { index ->
            val destination = destinations[index]
            ManagerReadablePane { page(destination, bottomPadding, state.selectedPage == index) }
        }
    }
}

@Composable
internal fun ManagerHomeScaffold(
    destinations: List<AppDestination>,
    selected: Int,
    onSelect: (Int) -> Unit,
    content: @Composable (Modifier, Dp) -> Unit,
) {
    val compact = LocalManagerWindow.current == ManagerWindow.Compact
    val backdrop = if (compact) rememberBlurBackdrop() else null
    Scaffold(bottomBar = {
        if (compact) {
            val items = destinations.map { NavigationItem(stringResource(it.labelRes), it.icon) }
            ManagerNavigationBar(items, selected, onSelect, backdrop, Modifier)
        }
    }) { insets ->
        val contentModifier = Modifier.fillMaxSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop))
        content(contentModifier, insets.calculateBottomPadding())
    }
}
