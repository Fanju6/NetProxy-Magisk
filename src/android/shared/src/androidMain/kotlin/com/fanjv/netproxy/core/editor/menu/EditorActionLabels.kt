package com.fanjv.netproxy.core.editor.menu

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
internal actual fun platformEditorActionLabel(action: EditorContextAction): String = stringResource(when (action) {
    EditorContextAction.Cut -> android.R.string.cut
    EditorContextAction.Copy -> android.R.string.copy
    EditorContextAction.Paste -> android.R.string.paste
    EditorContextAction.SelectAll -> android.R.string.selectAll
    else -> error("Unexpected platform editor action: $action")
})
