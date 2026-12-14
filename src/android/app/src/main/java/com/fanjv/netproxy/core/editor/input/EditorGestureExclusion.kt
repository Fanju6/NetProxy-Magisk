// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.input

import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect

fun Modifier.editorRightEdgeGestureExclusion(widthPx: Float): Modifier =
    systemGestureExclusion { coords ->
        Rect(coords.size.width - widthPx, 0f, coords.size.width.toFloat(), coords.size.height.toFloat())
    }
