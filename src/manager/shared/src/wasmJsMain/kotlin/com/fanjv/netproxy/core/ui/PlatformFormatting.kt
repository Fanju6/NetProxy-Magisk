@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.ui

@JsFun("() => new Intl.NumberFormat(undefined, {minimumFractionDigits: 1, maximumFractionDigits: 1, useGrouping: false}).format")
private external fun decimalFormatter(): (Double) -> String

private val oneDecimal = decimalFormatter()
internal actual fun formatOneDecimal(value: Double): String = oneDecimal(value)
