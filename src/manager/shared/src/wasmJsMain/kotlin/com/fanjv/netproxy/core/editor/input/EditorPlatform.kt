@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import com.fanjv.netproxy.core.editor.EditorEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.launch

actual fun Modifier.editorRightEdgeGestureExclusion(widthPx: Float): Modifier = this

internal actual fun plainTextClipEntry(text: String): ClipEntry = ClipEntry.withPlainText(text)

internal actual suspend fun ClipEntry.plainText(): String? =
    clipboardPlainText(clipboardItems).await<JsString?>()?.toString()

@JsFun("""(items) => {
    const item = Array.from(items).find(item => item.types.includes('text/plain'));
    return item ? item.getType('text/plain').then(blob => blob.text()).catch(() => null) : Promise.resolve(null);
}""")
private external fun clipboardPlainText(items: JsAny): kotlin.js.Promise<JsString?>

actual fun Modifier.editorTextInput(engine: EditorEngine, enabled: Boolean): Modifier =
    if (enabled) this then BrowserInputElement(engine) else this

private data class BrowserInputElement(val engine: EditorEngine) : ModifierNodeElement<BrowserInputNode>() {
    override fun create() = BrowserInputNode(engine)
    override fun update(node: BrowserInputNode) { node.engine = engine }
    override fun InspectorInfo.inspectableProperties() { name = "browserEditorTextInput" }
}

private class BrowserInputNode(var engine: EditorEngine) : Modifier.Node(), FocusEventModifierNode, PlatformTextInputModifierNode {
    private var focused = false
    private var session: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        if (focused == focusState.isFocused) return
        focused = focusState.isFocused
        session?.cancel()
        session = if (focused) coroutineScope.launch {
            establishTextInputSession {
                val restore = keepBackingFieldInSync()
                try {
                    startInputMethod(BrowserInputRequest(engine))
                } finally {
                    restore()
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

// Compose still translates beforeinput to edit commands. Do not let the browser
// also mutate the backing node before Compose can synchronize text and selection.
@JsFun("""() => {
    const listener = event => {
        if (!event.isComposing && event.composedPath()[0]?.classList?.contains('compose-backing-field') &&
            ['insertText', 'insertReplacementText', 'deleteContentBackward', 'deleteWordBackward'].includes(event.inputType)) {
            event.preventDefault();
        }
    };
    document.addEventListener('beforeinput', listener, true);
    return () => document.removeEventListener('beforeinput', listener, true);
}""")
private external fun keepBackingFieldInSync(): () -> Unit

private class BrowserInputRequest(private val engine: EditorEngine) : PlatformTextInputMethodRequest {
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
        // Several beforeinput events can carry the same DOM range before the
        // next frame. Each ordinary edit advances the engine's own selection.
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
