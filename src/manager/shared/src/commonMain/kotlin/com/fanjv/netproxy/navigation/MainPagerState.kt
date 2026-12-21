package com.fanjv.netproxy.navigation

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.GlobalVpn
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun rememberMainPagerState(
    pagerState: PagerState,
    coroutineScope: CoroutineScope = rememberCoroutineScope()
): MainPagerState = remember(
    pagerState,
    coroutineScope,
) {
    MainPagerState(pagerState, coroutineScope)
}

class MainPagerState internal constructor(
    val pagerState: PagerState,
    private val coroutineScope: CoroutineScope
) {
    var selectedPage by mutableIntStateOf(pagerState.currentPage)
        internal set

    var isNavigating by mutableStateOf(false)
        private set

    private var navigationJob: Job? = null

    fun animateToPage(targetIndex: Int, immediate: Boolean = false) {
        if (targetIndex == selectedPage) return

        navigationJob?.cancel()
        selectedPage = targetIndex
        if (immediate || pagerState.layoutInfo.pageSize == 0) {
            isNavigating = false
            pagerState.requestScrollToPage(targetIndex)
            return
        }
        isNavigating = true

        val distance = abs(targetIndex - pagerState.currentPage).coerceAtLeast(2)
        val duration = 100 * distance + 100
        val layoutInfo = pagerState.layoutInfo
        val pageSize = layoutInfo.pageSize + layoutInfo.pageSpacing
        val currentDistanceInPages =
            targetIndex - pagerState.currentPage - pagerState.currentPageOffsetFraction
        val scrollPixels = currentDistanceInPages * pageSize

        navigationJob = coroutineScope.launch {
            val currentJob = coroutineContext.job
            try {
                pagerState.animateScrollBy(
                    value = scrollPixels,
                    animationSpec = tween(easing = EaseInOut, durationMillis = duration)
                )
            } finally {
                if (navigationJob == currentJob) {
                    isNavigating = false
                    if (pagerState.currentPage != targetIndex) {
                        selectedPage = pagerState.currentPage
                    }
                }
            }
        }
    }

    fun syncPage() {
        if (!isNavigating && selectedPage != pagerState.currentPage) {
            selectedPage = pagerState.currentPage
        }
    }
}

@Composable
fun rememberManagerPager(destinations: List<AppDestination>): MainPagerState {
    var destination by rememberSaveable { mutableStateOf(AppDestination.Dashboard) }
    return key(destinations) {
        val pager = rememberPagerState(initialPage = destinations.indexOf(destination.availableIn(destinations)),
            pageCount = { destinations.size })
        val state = rememberMainPagerState(pager)
        LaunchedEffect(pager.currentPage, state.isNavigating, state.selectedPage) {
            state.syncPage()
            destination = destinations[state.selectedPage]
        }
        state
    }
}

fun mainDestinations(moduleAvailable: Boolean): List<AppDestination> =
    if (moduleAvailable) AppDestination.entries
    else listOf(AppDestination.Dashboard, AppDestination.Settings)

fun AppDestination.availableIn(destinations: List<AppDestination>): AppDestination =
    takeIf { it in destinations } ?: AppDestination.Dashboard

enum class AppDestination(
    val labelRes: StringResource,
    val icon: ImageVector,
) {
    Dashboard(Res.string.dashboard, MiuixIcons.Symbol.GridView.toImageVector()),
    Nodes(Res.string.proxies, MiuixIcons.Symbol.GlobalVpn.toImageVector()),
    Subscriptions(Res.string.resources, MiuixIcons.Symbol.CloudFill.toImageVector()),
    Settings(Res.string.settings, MiuixIcons.Symbol.Settings.toImageVector()),
}
