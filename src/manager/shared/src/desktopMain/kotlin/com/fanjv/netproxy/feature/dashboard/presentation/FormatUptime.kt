package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.runtime.Composable

@Composable
internal actual fun formatUptime(seconds: Long): String {
    val value = seconds.coerceAtLeast(0)
    return if (value >= 3600) "%d:%02d:%02d".format(value / 3600, value / 60 % 60, value % 60)
    else "%d:%02d".format(value / 60, value % 60)
}
