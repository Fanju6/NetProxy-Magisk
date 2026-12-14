// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor

import androidx.compose.ui.text.PlatformTextStyle

internal fun editorNoFontPaddingStyle(): PlatformTextStyle? =
    PlatformTextStyle(includeFontPadding = false)
