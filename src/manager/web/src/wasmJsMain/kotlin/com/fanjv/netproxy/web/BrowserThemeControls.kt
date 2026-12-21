@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.web

import com.fanjv.netproxy.feature.theme.presentation.ThemeControls
import com.fanjv.netproxy.feature.theme.presentation.ThemeUiState
import kotlinx.serialization.json.Json

private val appearanceJson = Json { ignoreUnknownKeys = true }

internal fun browserThemeControls(): ThemeControls {
    val saved = readAppearance()?.let { runCatching { appearanceJson.decodeFromString<ThemeUiState>(it) }.getOrNull() }
    return ThemeControls(saved ?: ThemeUiState()) { writeAppearance(appearanceJson.encodeToString(it)) }
}

@JsFun("""() => { try { return localStorage.getItem('netproxy-appearance'); } catch (_) { return null; } }""")
private external fun readAppearance(): String?

@JsFun("""(value) => { try { localStorage.setItem('netproxy-appearance', value); } catch (_) {} }""")
private external fun writeAppearance(value: String)
