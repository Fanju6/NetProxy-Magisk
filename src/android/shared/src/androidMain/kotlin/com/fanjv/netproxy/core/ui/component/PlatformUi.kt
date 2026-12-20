package com.fanjv.netproxy.core.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.PlatformTextStyle

internal actual fun platformNoFontPadding(): PlatformTextStyle? = PlatformTextStyle(includeFontPadding = false)

@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) =
    BackHandler(enabled, onBack)
