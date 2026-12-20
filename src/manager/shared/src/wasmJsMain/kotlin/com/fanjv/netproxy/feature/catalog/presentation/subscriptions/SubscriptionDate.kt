@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

@JsFun("""(value) => {
    if (!value) return '--';
    const date = new Date(value);
    if (Number.isNaN(date.valueOf())) return value;
    const pad = n => String(n).padStart(2, '0');
    return pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes());
}""")
private external fun localDate(value: String): String

actual fun formatDate(value: String): String = localDate(value)
