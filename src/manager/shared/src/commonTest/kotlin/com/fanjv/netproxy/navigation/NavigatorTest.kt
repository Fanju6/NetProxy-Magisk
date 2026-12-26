package com.fanjv.netproxy.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

class NavigatorTest {
    @Test
    fun doubleClickOpensOneResourceAndAllowsImmediateReentryAfterBack() {
        val navigator = Navigator(navBackStackOf(Route.Main))
        val details = Route.SubscriptionDetails("default")

        navigator.push(details)
        navigator.push(details.copy())
        assertEquals(2, navigator.backStack.size)
        assertSame(details, navigator.backStack.last())

        navigator.pop()
        assertSame(Route.Main, navigator.backStack.single())
        val reopened = details.copy()
        navigator.push(reopened)
        assertSame(reopened, navigator.backStack.last())
    }

    @Test
    fun duplicateRouteCannotReplaceAnEditorOrBlockAnotherResource() {
        val details = Route.SubscriptionDetails("default")
        val editor = Route.SubscriptionEdit(details.id)
        val navigator = Navigator(navBackStackOf(Route.Main, details, editor))

        navigator.push(details.copy())
        assertSame(editor, navigator.backStack.last())
        val other = Route.SubscriptionDetails("other")
        navigator.push(other)
        assertSame(other, navigator.backStack.last())
    }

    @Test
    fun advancedPagesReturnToTheirParentBeforeSettings() {
        val navigator = Navigator(navBackStackOf(Route.Main))
        navigator.push(Route.AdvancedSettings)
        for (page in listOf(Route.InboundSettings, Route.Tailscale, Route.KernelSettings)) {
            navigator.push(page)
            assertSame(page, navigator.backStack.last())
            navigator.pop()
            assertSame(Route.AdvancedSettings, navigator.backStack.last())
        }
        navigator.pop()
        assertSame(Route.Main, navigator.backStack.single())
    }

    @Test
    fun sidebarNavigationCanWaitForConfirmation() {
        val editor = Route.JsonEdit("singbox/config.json")
        val navigator = Navigator(navBackStackOf(Route.Main, Route.AdvancedSettings, Route.KernelSettings, editor))
        lateinit var confirm: () -> Unit
        var moved = false
        navigator.interceptSidebarExit(editor) { confirm = it }

        navigator.returnToMain { moved = true }
        assertFalse(moved)
        assertSame(editor, navigator.backStack.last())
        confirm()
        assertTrue(moved)
        assertSame(Route.Main, navigator.backStack.single())
    }

    @Test
    fun lateExitCannotCloseReopenedEditorWithSameKey() {
        val editor = Route.SubscriptionEdit("fixture")
        val navigator = Navigator(navBackStackOf(Route.Main, editor))
        lateinit var confirm: () -> Unit
        var moved = false
        navigator.interceptSidebarExit(editor) { confirm = it }

        navigator.returnToMain { moved = true }
        navigator.pop()
        val reopened = editor.copy()
        navigator.push(reopened)
        confirm()
        navigator.popIfCurrent(editor)

        assertFalse(moved)
        assertSame(reopened, navigator.backStack.last())
    }
}
