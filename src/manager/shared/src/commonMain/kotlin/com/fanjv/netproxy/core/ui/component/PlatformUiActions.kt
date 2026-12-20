package com.fanjv.netproxy.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android

internal class PlatformUiActions(
    val copy: suspend (String, String) -> Boolean,
    val paste: suspend () -> String?,
    val toast: (String) -> Boolean,
)

@Composable internal expect fun platformUiActions(): PlatformUiActions
@Composable internal expect fun platformLocaleKey(): String
@Composable internal expect fun platformSystemLabel(action: String): String
internal fun platformAppIcon() = Icons.Rounded.Android
