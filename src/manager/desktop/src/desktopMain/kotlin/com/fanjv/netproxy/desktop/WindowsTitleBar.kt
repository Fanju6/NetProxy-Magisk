package com.fanjv.netproxy.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.awt.Toolkit
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun WindowsTitleBar(window: ComposeWindow) {
    if (!System.getProperty("os.name").startsWith("Windows")) return
    val surface = MiuixTheme.colorScheme.surface
    val text = MiuixTheme.colorScheme.onSurface
    LaunchedEffect(window, surface, text) {
        if (Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on") == true) return@LaunchedEffect
        // 系统不支持自定义标题栏颜色时，保留原生窗口装饰。
        runCatching { applyWindowColors(window.windowHandle, surface, text) }
    }
}

// Windows COLORREF 采用 0x00BBGGRR。
private fun Color.colorRef() = Integer.reverseBytes(toArgb()) ushr 8

private fun applyWindowColors(handle: Long, surface: Color, text: Color) {
    if (handle == 0L) return
    Arena.ofConfined().use { arena ->
        val linker = Linker.nativeLinker()
        fun function(library: String, name: String, signature: FunctionDescriptor) =
            linker.downcallHandle(SymbolLookup.libraryLookup(library, arena).find(name).orElseThrow(), signature)

        // Skia 可能返回子窗口句柄，DWM 属性必须设置在顶层窗口上。
        val ancestor = function("user32.dll", "GetAncestor", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT))
        val hwnd = ancestor.invokeExact(MemorySegment.ofAddress(handle), 2) as MemorySegment
        val set = function("dwmapi.dll", "DwmSetWindowAttribute",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT))
        val value = arena.allocate(JAVA_INT)
        fun attribute(id: Int, color: Int) {
            value.set(JAVA_INT, 0, color)
            set.invoke(hwnd, id, value, 4)
        }
        attribute(20, if (surface.luminance() < 0.5f) 1 else 0) // DWMWA_USE_IMMERSIVE_DARK_MODE
        attribute(34, surface.colorRef()) // DWMWA_BORDER_COLOR
        attribute(35, surface.colorRef()) // DWMWA_CAPTION_COLOR
        attribute(36, text.colorRef()) // DWMWA_TEXT_COLOR
    }
}
