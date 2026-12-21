@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import com.fanjv.netproxy.core.editor.EditorEngine
import kotlinx.coroutines.await

internal actual fun plainTextClipEntry(text: String): ClipEntry = ClipEntry.withPlainText(text)

internal actual suspend fun ClipEntry.plainText(): String? =
    clipboardPlainText(clipboardItems).await<JsString?>()?.toString()

@JsFun("""(items) => {
    const item = Array.from(items).find(item => item.types.includes('text/plain'));
    return item ? item.getType('text/plain').then(blob => blob.text()).catch(() => null) : Promise.resolve(null);
}""")
private external fun clipboardPlainText(items: JsAny): kotlin.js.Promise<JsString?>

actual fun Modifier.editorTextInput(engine: EditorEngine, enabled: Boolean): Modifier =
    if (enabled) skikoInput(engine, ::keepBackingFieldInSync) else this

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
