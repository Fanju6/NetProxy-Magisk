package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp

data class TrafficChartGeometry(
    val download: List<Offset>,
    val upload: List<Offset>
)

fun trafficChartGeometry(samples: List<TrafficSample>): TrafficChartGeometry {
    if (samples.isEmpty()) {
        val baseline = listOf(Offset(0f, 0f), Offset(1f, 0f))
        return TrafficChartGeometry(baseline, baseline)
    }
    val maxSpeed = samples.maxOf { maxOf(it.downloadBytesPerSecond, it.uploadBytesPerSecond, 1L) } * 1.15f
    return TrafficChartGeometry(
        download = normalizedSeries(samples, maxSpeed) { it.downloadBytesPerSecond },
        upload = normalizedSeries(samples, maxSpeed) { it.uploadBytesPerSecond },
    )
}

fun List<Offset>.chartPoint(from: List<Offset>, index: Int, progress: Float): Offset {
    val target = this[index]
    if (progress >= 1f || index >= from.size) return target
    return lerp(from[index], target, progress.coerceAtLeast(0f))
}

private inline fun normalizedSeries(
    samples: List<TrafficSample>,
    maxSpeed: Float,
    speed: (TrafficSample) -> Long,
): List<Offset> {
    val last = samples.lastIndex.coerceAtLeast(1)
    return List(last + 1) { index ->
        val value = speed(samples[index.coerceAtMost(samples.lastIndex)])
        Offset(index.toFloat() / last, (value / maxSpeed).coerceIn(0f, 1f))
    }
}
