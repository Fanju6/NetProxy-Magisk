package com.fanjv.netproxy.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.ui.component.WindowChrome
import com.jetbrains.JBR
import java.awt.Toolkit
import java.awt.event.MouseEvent
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun desktopChrome(window: ComposeWindow): WindowChrome? {
    val windows = remember { System.getProperty("os.name").startsWith("Windows") }
    if (windows) {
        val surface = MiuixTheme.colorScheme.surface
        val text = MiuixTheme.colorScheme.onSurface
        LaunchedEffect(window, surface, text) {
            if (Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on") != true) {
                runCatching { applyWindowColors(window.windowHandle, surface, text, surface.luminance() < 0.5f) }
            }
        }
        return null
    }

    val move = remember { JBR.getWindowMove() } ?: return null
    val buttons = remember(window) { mutableMapOf<Any, LayoutCoordinates>() }
    return remember(window, move) {
        WindowChrome(buttons = {
            val id = remember { Any() }
            DisposableEffect(id) { onDispose { buttons.remove(id) } }
            Modifier.onGloballyPositioned { buttons[id] = it }
        }) { overNavigation ->
            Modifier.pointerInput(window, move, overNavigation) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press || !event.buttons.isPrimaryPressed) continue
                        val point = event.changes.firstOrNull()?.position ?: continue
                        if (point.y !in 0f..52.dp.toPx()) continue
                        // 顶栏和导航在不同阶段消费事件，按实际控件位置划分系统拖动区。
                        val client = overNavigation(point.x.toDp()) ||
                            buttons.values.any { it.isAttached && point in it.boundsInWindow() }
                        if (!client) move.startMovingTogetherWithMouse(window, MouseEvent.BUTTON1)
                    }
                }
            }
        }
    }
}
