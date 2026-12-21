package com.fanjv.netproxy.core.editor.find

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

internal actual fun editorSearchArrow(up: Boolean) =
    if (up) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown

@Composable
internal actual fun editorCancelLabel(): String = stringResource(android.R.string.cancel)
