package com.fanjv.netproxy.feature.dashboard.presentation

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal actual fun formatUptime(seconds: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE) }
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours >= 24 && hours % 24 != 0L -> formatter.formatMeasures(
            Measure(hours / 24, MeasureUnit.DAY), Measure(hours % 24, MeasureUnit.HOUR),
        )
        hours >= 24 -> formatter.formatMeasures(Measure(hours / 24, MeasureUnit.DAY))
        hours > 0 && minutes > 0 -> formatter.formatMeasures(
            Measure(hours, MeasureUnit.HOUR), Measure(minutes, MeasureUnit.MINUTE),
        )
        hours > 0 -> formatter.formatMeasures(Measure(hours, MeasureUnit.HOUR))
        minutes > 0 -> formatter.formatMeasures(Measure(minutes, MeasureUnit.MINUTE))
        else -> formatter.formatMeasures(Measure(seconds.coerceAtLeast(0), MeasureUnit.SECOND))
    }
}
