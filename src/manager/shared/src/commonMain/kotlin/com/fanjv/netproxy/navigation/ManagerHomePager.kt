package com.fanjv.netproxy.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.fanjv.netproxy.core.ui.component.LocalManagerWindow
import com.fanjv.netproxy.core.ui.component.ManagerNavigationBar
import com.fanjv.netproxy.core.ui.component.ManagerReadablePane
import com.fanjv.netproxy.core.ui.component.ManagerWindow
import com.fanjv.netproxy.core.ui.component.chromeIcon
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
) {
    val compact = LocalManagerWindow.current == ManagerWindow.Compact
    val backdrop = if (compact) rememberBlurBackdrop() else null
    Scaffold(bottomBar = {
        if (compact) {
            val items = destinations.map { NavigationItem(stringResource(it.labelRes), it.icon) }
            ManagerNavigationBar(items, state.selectedPage, { state.animateToPage(it) }, backdrop, Modifier, ::chromeIcon)
        }
    }) { insets ->
        val bottomPadding = insets.calculateBottomPadding()
        HorizontalPager(
            state = state.pagerState,
            key = { destinations[it] },
            beyondViewportPageCount = 1,
            userScrollEnabled = compact && destinations.size > 1,
            modifier = Modifier.fillMaxSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop)),
        ) { index ->
            val destination = destinations[index]
            ManagerReadablePane { page(destination, bottomPadding, state.selectedPage == index) }
        }
    }
}
