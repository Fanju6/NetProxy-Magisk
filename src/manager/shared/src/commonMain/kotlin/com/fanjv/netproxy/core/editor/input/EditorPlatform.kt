package com.fanjv.netproxy.core.editor.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import com.fanjv.netproxy.core.editor.EditorEngine

expect fun Modifier.editorTextInput(engine: EditorEngine, enabled: Boolean): Modifier
expect fun Modifier.editorRightEdgeGestureExclusion(widthPx: Float): Modifier
internal expect fun plainTextClipEntry(text: String): ClipEntry
internal expect suspend fun ClipEntry.plainText(): String?
