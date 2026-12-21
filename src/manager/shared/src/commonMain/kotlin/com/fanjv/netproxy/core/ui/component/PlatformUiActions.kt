package com.fanjv.netproxy.core.ui.component

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.runtime.Composable

internal class PlatformUiActions(
    val copy: suspend (String, String) -> Boolean,
    val paste: suspend () -> String?,
    val toast: (String) -> Boolean,
)

@Composable internal expect fun platformUiActions(): PlatformUiActions
@Composable internal expect fun platformLocaleKey(): String
@Composable internal expect fun platformSystemLabel(action: String): String
internal fun platformAppIcon() = MiuixIcons.Symbol.AppSettings.toImageVector()
