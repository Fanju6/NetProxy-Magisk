@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.ClipEntry
import com.fanjv.netproxy.core.editor.EditorEngine
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.event.KeyEvent

internal actual fun plainTextClipEntry(text: String): ClipEntry = ClipEntry(StringSelection(text))
internal actual suspend fun ClipEntry.plainText(): String? {
    val value = nativeClipEntry as? Transferable ?: return null
    return if (value.isDataFlavorSupported(DataFlavor.stringFlavor)) value.getTransferData(DataFlavor.stringFlavor) as? String else null
}

actual fun Modifier.editorTextInput(engine: EditorEngine, enabled: Boolean): Modifier = if (!enabled) this else skikoInput(engine).onKeyEvent { event ->
    val key = event.nativeKeyEvent as? KeyEvent
    if (engine.composing != null || key == null || key.id != KeyEvent.KEY_TYPED || key.keyChar == KeyEvent.CHAR_UNDEFINED || key.keyChar.isISOControl()) {
        false
    } else {
        engine.typeCharacter(key.keyChar.toString())
        true
    }
}
