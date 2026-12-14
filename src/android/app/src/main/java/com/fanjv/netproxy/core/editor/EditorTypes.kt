// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.fanjv.netproxy.core.editor.highlight.SyntaxColors

/** 文档的换行风格：载入时检测（`\r\n` 与孤 `\n` 多数决；孤 `\r` 不计票，平手/无换行回落 LF），
 *  编辑不改变。编辑器内部恒以 LF 规范形工作；保存用 [CodeEditorController.getText] 的带参重载按此还原。 */
enum class LineEnding { LF, CRLF }

internal data class EditorSymbol(val label: String, val value: String = label)

/**
 * 行号的横向锚定方式。
 *
 * [PinnedToScreen]：行号钉在屏幕左侧，不随横向滚动移动；正文之后重绘不透明 gutter 条盖住滚进来的内容，
 * 保证任意横向滚动下数字都清晰。
 *
 * [PinnedToLine]：行号连同其 gutter 底色属于该行坐标系，随内容一起横向滚动——滚到右侧时一并从左边滑出屏幕。
 *
 * 两种模式共用同一 gutter 宽度与正文原点，切换不引起文本重排，命中/滚动几何一致。
 */
enum class LineNumberMode {
    PinnedToScreen,
    PinnedToLine,
}

/** 调色随管理器主题更新，保留独立的代码语法色板。 */
@Immutable
internal data class EditorColors(
    val background: Color,
    val foreground: Color,
    val gutterForeground: Color,
    val cursor: Color,
    val syntax: SyntaxColors,
) {
    val gutterBackground = background
    val selection = cursor.copy(alpha = 0.25f)
    val handle = cursor
    val currentLine = foreground.copy(alpha = 0.05f)
    val bracketMatch = cursor.copy(alpha = 0.18f)
    val findMatch = Color(0x4DFFC107)
    val findMatchActive = Color(0x90FF8500)
    val scrollbarThumb = foreground.copy(alpha = 0.26f)
    val scrollbarThumbActive = cursor
    val pressed = cursor.copy(alpha = 0.14f)
}
