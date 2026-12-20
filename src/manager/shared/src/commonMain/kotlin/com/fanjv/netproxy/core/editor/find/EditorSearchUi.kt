package com.fanjv.netproxy.core.editor.find

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

internal expect fun editorSearchArrow(up: Boolean): ImageVector

@Composable
internal expect fun editorCancelLabel(): String
