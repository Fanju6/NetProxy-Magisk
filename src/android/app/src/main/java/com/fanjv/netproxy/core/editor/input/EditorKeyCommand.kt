// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key

/** 语义编辑命令：把平台各异的按键组合归一，供 onKeyEvent 派发（导航命令的 Shift 由调用方另读，决定是否扩选；
 *  撤销/重做的 Shift 参与命令区分，在此读取）。 */
enum class EditorKeyCommand {
    SelectAll, Copy, Cut, Paste, Undo, Redo,
    Find, Replace, FindNext, FindPrev, GotoLine, Completion, ToggleComment,
    WordLeft, WordRight, LineStart, LineEnd, DocStart, DocEnd, PageUp, PageDown,
}

/** 不拦截 AltGr 组合，以免把字符输入误认成粘贴等操作。 */
internal fun resolveEditorKeyCommand(e: KeyEvent): EditorKeyCommand? {
    if (e.type != KeyEventType.KeyDown || e.isAltPressed) return null
    val ctrl = e.isCtrlPressed || e.isMetaPressed
    return when (e.key) {
        Key.Copy -> EditorKeyCommand.Copy
        Key.Cut -> EditorKeyCommand.Cut
        Key.Paste -> EditorKeyCommand.Paste
        Key.A -> if (ctrl) EditorKeyCommand.SelectAll else null
        Key.C -> if (ctrl) EditorKeyCommand.Copy else null
        Key.X -> if (ctrl) EditorKeyCommand.Cut else null
        Key.V -> if (ctrl) EditorKeyCommand.Paste else null
        Key.Z -> if (ctrl) (if (e.isShiftPressed) EditorKeyCommand.Redo else EditorKeyCommand.Undo) else null
        Key.Y -> if (ctrl) EditorKeyCommand.Redo else null
        Key.F -> if (ctrl) EditorKeyCommand.Find else null
        Key.H -> if (ctrl) EditorKeyCommand.Replace else null
        Key.G -> if (ctrl) EditorKeyCommand.GotoLine else null
        Key.Spacebar -> if (ctrl) EditorKeyCommand.Completion else null
        Key.Slash -> if (ctrl) EditorKeyCommand.ToggleComment else null
        Key.F3 -> if (e.isShiftPressed) EditorKeyCommand.FindPrev else EditorKeyCommand.FindNext
        Key.DirectionLeft -> if (ctrl) EditorKeyCommand.WordLeft else null
        Key.DirectionRight -> if (ctrl) EditorKeyCommand.WordRight else null
        Key.MoveHome -> if (ctrl) EditorKeyCommand.DocStart else EditorKeyCommand.LineStart
        Key.MoveEnd -> if (ctrl) EditorKeyCommand.DocEnd else EditorKeyCommand.LineEnd
        Key.PageUp -> EditorKeyCommand.PageUp
        Key.PageDown -> EditorKeyCommand.PageDown
        else -> null
    }
}
