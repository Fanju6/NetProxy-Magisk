@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import com.fanjv.netproxy.core.editor.EditorEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

actual fun Modifier.editorRightEdgeGestureExclusion(widthPx: Float): Modifier = this

internal fun Modifier.skikoInput(engine: EditorEngine, prepare: (() -> () -> Unit)? = null): Modifier =
    this then SkikoInputElement(engine, prepare)

private data class SkikoInputElement(val engine: EditorEngine, val prepare: (() -> () -> Unit)?) : ModifierNodeElement<SkikoInputNode>() {
    override fun create() = SkikoInputNode(engine, prepare)
    override fun update(node: SkikoInputNode) { node.engine = engine }
    override fun InspectorInfo.inspectableProperties() { name = "editorTextInput" }
}

private class SkikoInputNode(var engine: EditorEngine, val prepare: (() -> () -> Unit)?) : Modifier.Node(), FocusEventModifierNode, PlatformTextInputModifierNode {
    private var focused = false
    private var session: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        if (focused == focusState.isFocused) return
        focused = focusState.isFocused
        session?.cancel()
        session = if (focused) coroutineScope.launch {
            establishTextInputSession {
                val restore = prepare?.invoke()
                try {
                    startInputMethod(SkikoInputRequest(engine))
                } finally {
                    restore?.invoke()
                }
            }
        } else null
    }

    override fun onDetach() {
        session?.cancel()
        session = null
        focused = false
    }
}

internal class SkikoInputRequest(private val engine: EditorEngine) : PlatformTextInputMethodRequest {
    private var version = -1
    private var annotated = AnnotatedString("")
    override val value: () -> TextFieldValue = {
        val nextVersion = engine.buffer.version
        if (nextVersion != version) {
            version = nextVersion
            annotated = AnnotatedString(engine.getText())
        }
        val (start, end) = engine.selectionOffsets()
        val (composingStart, composingEnd) = engine.composingOffsets()
        TextFieldValue(annotated, TextRange(start, end),
            if (composingStart >= 0) TextRange(composingStart, composingEnd) else null)
    }
    override val state = object : TextEditorState {
        override val text get() = value().text
        override val selection get() = value().selection
        override val composition get() = value().composition
        override val length get() = text.length
        override fun get(index: Int) = text[index]
        override fun subSequence(startIndex: Int, endIndex: Int) = text.subSequence(startIndex, endIndex)
    }
    override val imeOptions = ImeOptions(autoCorrect = false)
    override val onImeAction = null
    override val textLayoutResult = { null }
    override val focusedRectInRoot = { null }
    override val textFieldRectInRoot = { null }
    override val textClippingRectInRoot = { null }
    override val unclippedTextOffsetInRoot = { null }
    // WebTextInputSession 当前通过 EditCommand 交付组合输入。
    override val editText: (TextEditingScope.() -> Unit) -> Unit = { block ->
        object : TextEditingScope {
            override fun deleteSurroundingTextInCodePoints(lengthBeforeCursor: Int, lengthAfterCursor: Int) =
                engine.deleteSurroundingTextInCodePoints(lengthBeforeCursor, lengthAfterCursor)
            override fun setSelection(start: Int, end: Int) = select(start, end)
            override fun commitText(text: CharSequence, newCursorPosition: Int) =
                engine.commitText(text.toString(), newCursorPosition)
            override fun setComposingRegion(start: Int, end: Int) = engine.setComposingRegion(start, end)
            override fun setComposingText(text: CharSequence, newCursorPosition: Int) =
                engine.setComposingText(text.toString(), newCursorPosition)
            override fun finishComposingText() = engine.finishComposing()
        }.block()
    }
    override val onEditCommand: (List<EditCommand>) -> Unit = { commands ->
        // 浏览器同一帧的输入可能携带相同的旧选区，普通编辑以编辑器光标为准。
        val useEngineSelection = commands.lastOrNull().let { it is CommitTextCommand || it is BackspaceCommand }
        for (command in commands) {
            when (command) {
                is SetSelectionCommand -> if (!useEngineSelection) select(command.start, command.end)
                is CommitTextCommand -> when {
                    command.text == "\n" && engine.composing == null -> engine.insertNewlineAutoIndent()
                    command.text.length == 1 && engine.composing == null -> engine.typeCharacter(command.text)
                    else -> engine.commitText(command.text, command.newCursorPosition)
                }
                is SetComposingTextCommand -> engine.setComposingText(command.text, command.newCursorPosition)
                is SetComposingRegionCommand -> engine.setComposingRegion(command.start, command.end)
                is FinishComposingTextCommand -> engine.finishComposing()
                is DeleteSurroundingTextCommand -> engine.deleteSurroundingText(command.lengthBeforeCursor, command.lengthAfterCursor)
                is DeleteSurroundingTextInCodePointsCommand -> engine.deleteSurroundingTextInCodePoints(command.lengthBeforeCursor, command.lengthAfterCursor)
                is BackspaceCommand -> engine.backspace()
                is MoveCursorCommand -> engine.moveCaretHorizontally(command.amount, extend = false)
                is DeleteAllCommand -> { engine.selectAll(); engine.replaceSelection("") }
            }
        }
    }

    private fun select(start: Int, end: Int) =
        engine.setSelection(engine.buffer.positionAt(start), engine.buffer.positionAt(end), keepComposing = true)
}
