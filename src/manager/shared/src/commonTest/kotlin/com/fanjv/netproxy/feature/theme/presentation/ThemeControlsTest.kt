package com.fanjv.netproxy.feature.theme.presentation

import kotlin.test.Test
import kotlin.test.assertEquals

class ThemeControlsTest {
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
