@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@JsFun("(unit) => new Intl.NumberFormat(undefined, {style: 'unit', unit, unitDisplay: 'long'}).format")
private external fun unitFormatter(unit: String): (Double) -> String

private val formatters = mutableMapOf<String, (Double) -> String>()
private fun durationPart(value: Double, unit: String) = formatters.getOrPut(unit) { unitFormatter(unit) }(value)

@Composable
internal actual fun formatUptime(seconds: Long): String = remember(seconds) {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    when {
        hours >= 24 && hours % 24 != 0L -> durationPart((hours / 24).toDouble(), "day") + " " + durationPart((hours % 24).toDouble(), "hour")
        hours >= 24 -> durationPart((hours / 24).toDouble(), "day")
        hours > 0 && minutes > 0 -> durationPart(hours.toDouble(), "hour") + " " + durationPart(minutes.toDouble(), "minute")
        hours > 0 -> durationPart(hours.toDouble(), "hour")
        minutes > 0 -> durationPart(minutes.toDouble(), "minute")
        else -> durationPart(seconds.coerceAtLeast(0).toDouble(), "second")
    }
}
