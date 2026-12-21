package com.fanjv.netproxy.feature.theme.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

private val themeJson = Json { ignoreUnknownKeys = true }

fun storedTheme(saved: String?, write: (String) -> Unit): ThemeControls {
    val initial = saved?.let { runCatching { themeJson.decodeFromString<ThemeUiState>(it) }.getOrNull() }
    return ThemeControls(initial ?: ThemeUiState()) { write(themeJson.encodeToString(it)) }
}

class ThemeControls(initial: ThemeUiState, private val save: (ThemeUiState) -> Unit) {
    private val current = MutableStateFlow(initial.copy(pageScale = initial.pageScale.validScale()))
    val state = current.asStateFlow()

    fun setMiuixMonet(enabled: Boolean) = update(current.value.copy(miuixMonet = enabled))
    fun setKeyColor(color: Int) = update(current.value.copy(keyColor = color))
    fun setColorStyle(style: String) = update(current.value.copy(colorStyle = style))
    fun setColorSpec(spec: String) = update(current.value.copy(colorSpec = spec))
    fun setPageScale(scale: Float) = update(current.value.copy(pageScale = scale.validScale()))

    private fun update(next: ThemeUiState) {
        if (next == current.value) return
        save(next)
        current.value = next
    }

    private fun Float.validScale() = if (isFinite()) coerceIn(0.8f, 1.1f) else 1f
}
