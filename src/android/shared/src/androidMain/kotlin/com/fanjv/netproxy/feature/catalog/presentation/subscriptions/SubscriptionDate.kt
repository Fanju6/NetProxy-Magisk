package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

actual fun formatDate(value: String): String = runCatching {
    DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.parse(value))
}.getOrDefault(value.ifBlank { "--" })
