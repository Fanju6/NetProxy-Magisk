package com.fanjv.netproxy.core.editor.menu

import androidx.compose.runtime.Composable
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun platformEditorActionLabel(action: EditorContextAction): String = stringResource(when (action) {
    EditorContextAction.Cut -> Res.string.web_editor_cut
    EditorContextAction.Copy -> Res.string.web_editor_copy
    EditorContextAction.Paste -> Res.string.web_editor_paste
    EditorContextAction.SelectAll -> Res.string.web_editor_select_all
    else -> error("Unexpected platform editor action: $action")
})
