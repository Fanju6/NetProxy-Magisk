package com.fanjv.netproxy.core.ui.component

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class ManagerWindowTest {
    @Test
    fun classifiesTheWindowInsteadOfItsPlatformOrOrientation() {
        assertEquals(ManagerWindow.Compact, classifyManagerWindow(0.dp, 0.dp))
        assertEquals(ManagerWindow.Compact, classifyManagerWindow(393.dp, 830.dp))
        assertEquals(ManagerWindow.Compact, classifyManagerWindow(600.dp, 720.dp))
        assertEquals(ManagerWindow.Medium, classifyManagerWindow(600.dp, 719.dp))
        assertEquals(ManagerWindow.Medium, classifyManagerWindow(840.dp, 1400.dp))
        assertEquals(ManagerWindow.Medium, classifyManagerWindow(1199.dp, 800.dp))
        assertEquals(ManagerWindow.Expanded, classifyManagerWindow(1200.dp, 800.dp))
    }
}
