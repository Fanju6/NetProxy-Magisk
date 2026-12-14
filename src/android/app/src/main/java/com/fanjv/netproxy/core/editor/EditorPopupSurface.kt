package com.fanjv.netproxy.core.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar

// Popup 是独立窗口，不跨窗口采样编辑器图层，使用官方工具栏的主题回退材质。
@Composable
internal fun EditorPopupSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    GlassFloatingToolbar(
        modifier = modifier,
        cornerRadius = 18.dp,
        outSidePadding = PaddingValues(0.dp),
    ) {
        Column { content() }
    }
}
