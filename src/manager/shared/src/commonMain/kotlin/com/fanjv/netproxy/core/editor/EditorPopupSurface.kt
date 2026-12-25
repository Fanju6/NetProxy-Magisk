package com.fanjv.netproxy.core.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.ui.component.contentCardRim
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.material.GlassShape

// 独立 Popup 使用主题回退材质，边框沿用填充轮廓，不叠加玻璃高光。
@Composable
internal fun EditorPopupSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    val shape = remember(cornerRadius) { GlassShape(cornerRadius) }
    GlassFloatingToolbar(
        modifier = modifier,
        shape = shape,
        outSidePadding = PaddingValues(0.dp),
        stroke = null,
    ) {
        Column(Modifier.border(0.5.dp, contentCardRim(), shape)) { content() }
    }
}
