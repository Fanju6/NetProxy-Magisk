package com.fanjv.netproxy.feature.theme.presentation

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.module.ModuleAvailability
import com.fanjv.netproxy.core.module.ModuleConnectionState
import com.fanjv.netproxy.core.ui.component.LocalManagerWindow
import com.fanjv.netproxy.core.ui.component.LocalPrimaryTitleAlpha
import com.fanjv.netproxy.core.ui.component.ManagerPageFrame
import com.fanjv.netproxy.core.ui.component.ManagerReadablePane
import com.fanjv.netproxy.core.ui.component.ManagerWindow
import com.fanjv.netproxy.core.ui.component.ManagerWindowLayout
import com.fanjv.netproxy.core.ui.component.contentCardRim
import com.fanjv.netproxy.core.ui.component.managerRailExpanded
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardContent
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardUiState
import com.fanjv.netproxy.navigation.ManagerHomeScaffold
import com.fanjv.netproxy.navigation.Route
import com.fanjv.netproxy.navigation.mainDestinations
import com.fanjv.netproxy.navigation.rememberManagerPager
import com.fanjv.netproxy.navigation.rememberNavigator
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.dashboard_preview
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

private val previewDashboard = CatalogDashboardUiState(
    connection = ModuleAvailability(ModuleConnectionState.READY, deviceIpv4 = "192.0.2.10"),
    loading = false,
    serviceStatusKnown = true,
    serviceState = "ready",
    cpuUsage = 28f,
    memoryUsage = 48f,
    outboundMode = "Rule",
    availableOutboundModes = listOf("Rule", "Proxy", "Direct"),
)

@Composable
internal fun ThemePreviewCard() {
    val viewport = LocalWindowInfo.current.containerSize
    if (viewport.width <= 0 || viewport.height <= 0) return
    val compact = LocalManagerWindow.current == ManagerWindow.Compact
    val expanded = managerRailExpanded()
    val frame = RoundedCornerShape(18.dp)
    val label = stringResource(Res.string.dashboard_preview)
    val destinations = mainDestinations(moduleAvailable = true)
    val pager = rememberManagerPager(destinations)
    val navigator = rememberNavigator(Route.Main)

    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.widthIn(max = if (compact) 164.dp else 640.dp)
                .previewViewport(viewport.width, viewport.height)
                .clip(frame)
                .border(2.dp, contentCardRim(), frame)
                .clearAndSetSemantics {
                    role = Role.Image
                    contentDescription = label
                },
        ) {
            ManagerWindowLayout(destinations, pager, navigator, showNavigation = true, railExpanded = expanded) { titleAlpha ->
                CompositionLocalProvider(LocalPrimaryTitleAlpha provides titleAlpha) {
                    ManagerPageFrame(primary = true) {
                        ManagerHomeScaffold(destinations, selected = 0, onSelect = {}) { modifier, padding ->
                            Box(modifier) {
                                ManagerReadablePane {
                                    CatalogDashboardContent(
                                        previewDashboard, onToggleService = {}, onSetMode = {},
                                        onNoticeConsumed = {}, onReconnect = {}, bottomPadding = padding,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 预览只展示组件；同一位置的滑动仍由外观页处理。
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Main)
                }
            })
        }
    }
}

private fun Modifier.previewViewport(width: Int, height: Int) = layout { measurable, constraints ->
    val scale = minOf(1f, constraints.maxWidth.toFloat() / width, 320.dp.toPx() / height, 0.54f)
    val scaledWidth = constraints.constrainWidth((width * scale).roundToInt())
    val scaledHeight = (height * scale).roundToInt()
    val child = measurable.measure(Constraints.fixed(width, height))
    layout(scaledWidth, scaledHeight) {
        child.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
        }
    }
}
