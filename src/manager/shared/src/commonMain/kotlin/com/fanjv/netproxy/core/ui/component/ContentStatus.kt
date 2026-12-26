package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.module.HostAvailability
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

val LocalHostAvailability = staticCompositionLocalOf<HostAvailability?> { null }

// 列表不足一屏时只将末尾提示居中，前面的内容保持原位。
internal object CenterListNotice : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        var top = 0
        for (index in sizes.indices) {
            if (index == sizes.lastIndex) top += (totalSize - top - sizes[index]).coerceAtLeast(0) / 2
            outPositions[index] = top
            top += sizes[index]
        }
    }
}

@Composable
fun ContentStatus(
    padding: PaddingValues,
    text: String,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center) {
        if (loading) InfiniteProgressIndicator()
        else Text(text, style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
    }
}
