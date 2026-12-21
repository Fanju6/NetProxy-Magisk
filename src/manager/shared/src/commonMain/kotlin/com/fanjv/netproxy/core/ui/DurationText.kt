package com.fanjv.netproxy.core.ui

import androidx.compose.runtime.Composable
import com.fanjv.netproxy.shared.resources.*
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource

@Composable
private fun unitText(unit: PluralStringResource, count: Long) =
    pluralStringResource(unit, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count)

@Composable
internal fun formatUptime(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours >= 24 -> unitText(Res.plurals.duration_days, hours / 24) +
            if (hours % 24 == 0L) "" else " " + unitText(Res.plurals.duration_hours, hours % 24)
        hours > 0 -> unitText(Res.plurals.duration_hours, hours) +
            if (minutes == 0L) "" else " " + unitText(Res.plurals.duration_minutes, minutes)
        minutes > 0 -> unitText(Res.plurals.duration_minutes, minutes)
        else -> unitText(Res.plurals.duration_seconds, seconds.coerceAtLeast(0))
    }
}

@Composable
internal fun formatInterval(seconds: Long): String = when {
    seconds % 86400 == 0L -> unitText(Res.plurals.duration_days, seconds / 86400)
    seconds % 3600 == 0L -> unitText(Res.plurals.duration_hours, seconds / 3600)
    seconds % 60 == 0L -> unitText(Res.plurals.duration_minutes, seconds / 60)
    else -> unitText(Res.plurals.duration_seconds, seconds)
}
