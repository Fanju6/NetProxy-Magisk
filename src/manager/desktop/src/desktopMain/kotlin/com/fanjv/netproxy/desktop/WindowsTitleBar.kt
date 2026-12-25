package com.fanjv.netproxy.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT

// Windows COLORREF 采用 0x00BBGGRR。
private fun Color.colorRef() = Integer.reverseBytes(toArgb()) ushr 8

internal fun applyWindowColors(handle: Long, surface: Color, text: Color, dark: Boolean) {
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
        attribute(20, if (dark) 1 else 0) // DWMWA_USE_IMMERSIVE_DARK_MODE
        val background = surface.colorRef()
        attribute(34, background) // DWMWA_BORDER_COLOR
        attribute(35, background) // DWMWA_CAPTION_COLOR
        attribute(36, text.colorRef()) // DWMWA_TEXT_COLOR
    }
}
