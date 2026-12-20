@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.PlatformTextStyle

internal actual fun platformNoFontPadding(): PlatformTextStyle? = null

@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val latest = rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val remove = if (enabled) listenForEscape { latest.value() } else null
        onDispose { remove?.invoke() }
    }
}

@JsFun("""(back) => {
    const listener = event => { if (event.key === 'Escape' && !event.defaultPrevented) { event.preventDefault(); back(); } };
    document.addEventListener('keydown', listener);
    return () => document.removeEventListener('keydown', listener);
}""")
private external fun listenForEscape(back: () -> Unit): () -> Unit
