package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val pageListBottomGap = 12.dp

@Composable
internal fun PaddingValues.pageListPadding(
    bottomBar: Dp = 0.dp,
    top: Dp = 0.dp,
    horizontal: Dp = 0.dp,
): PaddingValues {
    // 导航栏和系统栏从同一底边起算，只补足 Scaffold 尚未预留的部分。
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val extra = (maxOf(systemBottom, bottomBar) - calculateBottomPadding()).coerceAtLeast(0.dp)
    return this + PaddingValues(start = horizontal, top = top, end = horizontal, bottom = extra + pageListBottomGap)
}
