package com.fanjv.netproxy.feature.theme.presentation

import com.fanjv.netproxy.core.ui.theme.keyColorOptions
import kotlin.test.Test
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import kotlin.test.assertEquals

class ThemeControlsTest {
    @Test fun emptyOrBrokenStorageUsesTheSameDefaults() {
        val defaults = ThemeUiState()
        assertTrue(defaults.miuixMonet)
        assertEquals(0xFF00BCD4.toInt(), defaults.keyColor)
        assertTrue(defaults.keyColor in keyColorOptions)
        assertEquals(ThemePaletteStyle.TonalSpot.name, defaults.colorStyle)
        assertEquals(ThemeColorSpec.Spec2025.name, defaults.colorSpec)
        for (raw in listOf(null, "{}", "{", """{"pageScale":"bad"}""")) {
            assertEquals(defaults, storedTheme(raw) { error("unexpected write") }.state.value)
        }
    }

    @Test fun settingsRoundTripAndIgnoreUnknownKeys() {
        var saved = ""
        val controls = storedTheme("""{"miuixMonet":false,"unknown":42}""") { saved = it }
        assertEquals(ThemeUiState(miuixMonet = false), controls.state.value)
        controls.setKeyColor(0)
        controls.setColorStyle(ThemePaletteStyle.Neutral.name)
        controls.setColorSpec(ThemeColorSpec.Spec2021.name)
        controls.setPageScale(0.9f)
        assertEquals(controls.state.value, storedTheme(saved) {}.state.value)
    }

    @Test
    fun invalidScaleCannotBreakLayoutOrCauseRedundantWrites() {
        val writes = mutableListOf<ThemeUiState>()
        val controls = ThemeControls(ThemeUiState(pageScale = Float.NaN)) { writes.add(it) }
        assertEquals(1f, controls.state.value.pageScale)
        controls.setPageScale(1f)
        controls.setPageScale(2f)
        controls.setPageScale(1.1f)
        controls.setPageScale(0f)
        assertEquals(listOf(1.1f, 0.8f), writes.map { it.pageScale })
        assertEquals(writes.last(), controls.state.value)
    }
}
