package com.fanjv.netproxy.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.ui.component.WindowChrome
import com.jetbrains.JBR
import java.awt.Toolkit
import java.awt.event.MouseEvent
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun desktopChrome(window: ComposeWindow): WindowChrome? {
    val width = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current.density
    val systemDensity = window.graphicsConfiguration.defaultTransform.scaleX.toFloat()
    val scale = density / systemDensity
    val surface = MiuixTheme.colorScheme.surface
    val text = MiuixTheme.colorScheme.onSurface
    val dark = surface.luminance() < 0.5f
    val windows = remember { System.getProperty("os.name").startsWith("Windows") }
    val styleWindows = remember(surface, text) {
        windows && Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on") != true
    }
    // JBR 的按钮配色不影响窄窗系统标题栏；两种布局共用原生边框配色。
    if (styleWindows) LaunchedEffect(window, surface, text) {
        runCatching { applyWindowColors(window.windowHandle, surface, text, dark) }
    }
    val supported = remember(styleWindows) { if (styleWindows) JBR.getWindowDecorations() else null }
    val move = remember { if (!windows) JBR.getWindowMove() else null }
    // 窄窗保留系统标题栏，避免窗口按钮遮住应用操作。
    val integrated = supported != null && width >= 700 * maxOf(density, systemDensity)
    val bar = remember(window, integrated) {
        if (integrated) supported?.createCustomTitleBar()?.apply {
            height = 52f * scale
            putProperty("controls.width", 138f)
        } else null
    }
    if (bar == null && move == null) return null
    if (bar != null && supported != null) {
        DisposableEffect(window, bar) {
            supported.setCustomTitleBar(window, bar)
            onDispose { supported.setCustomTitleBar(window, null) }
        }
        LaunchedEffect(bar, dark, scale) {
            bar.putProperty("controls.dark", dark)
            bar.height = 52f * scale
        }
    }
    val controls = if (bar == null) 0.dp else ((bar.rightInset.takeIf { it > 0f } ?: 138f) / scale + 6).dp
    val buttons = remember(window) { mutableMapOf<Any, LayoutCoordinates>() }
    return remember(bar, move, controls) {
        WindowChrome(controls, buttons = {
            val id = remember { Any() }
            DisposableEffect(id) { onDispose { buttons.remove(id) } }
            Modifier.onGloballyPositioned { buttons[id] = it }
        }) { overNavigation ->
            Modifier.pointerInput(bar, move, overNavigation) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val point = event.changes.firstOrNull()?.position ?: continue
                        if (point.y !in 0f..52.dp.toPx()) continue
                        // 顶栏和导航在不同阶段消费事件，按实际控件位置划分系统拖动区。
                        val client = overNavigation(point.x.toDp()) ||
                            buttons.values.any { it.isAttached && point in it.boundsInWindow() }
                        if (bar != null) {
                            bar.forceHitTest(client)
                        } else if (!client && event.type == PointerEventType.Press && event.buttons.isPrimaryPressed) {
                            move?.startMovingTogetherWithMouse(window, MouseEvent.BUTTON1)
                        }
                    }
                }
            }
        }
    }
}
