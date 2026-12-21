package com.fanjv.netproxy.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.intl.Locale
import com.fanjv.netproxy.core.editor.input.plainText
import com.fanjv.netproxy.core.editor.input.plainTextClipEntry
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun platformUiActions(): PlatformUiActions {
    val clipboard = LocalClipboard.current
    return remember(clipboard) {
        PlatformUiActions(
            copy = { _, text ->
                try { clipboard.setClipEntry(plainTextClipEntry(text)); true }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { false }
            },
            paste = {
                try { clipboard.getClipEntry()?.plainText() }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { null }
            },
            toast = { false },
        )
    }
}

@Composable
internal actual fun platformLocaleKey(): String = Locale.current.toLanguageTag()

@Composable
internal actual fun platformSystemLabel(action: String): String = stringResource(when (action) {
    "copy" -> Res.string.web_editor_copy
    "ok" -> Res.string.common_confirm
    else -> Res.string.common_cancel
})
