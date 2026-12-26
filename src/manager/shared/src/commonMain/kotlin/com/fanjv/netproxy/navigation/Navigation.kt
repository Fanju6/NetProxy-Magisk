package com.fanjv.netproxy.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack

/**
 * 类型安全的 Miuix Nav 路由，以及后退栈持有者和向页面暴露它的 CompositionLocal。
 */
@Serializable
sealed interface Route : NavKey {
    @Serializable
    data object Main : Route

    @Serializable
    data object Apps : Route

    @Serializable
    data class SubscriptionDetails(val id: String) : Route

    @Serializable
    data class SubscriptionEdit(val id: String) : Route

    @Serializable
    data class NodeEdit(val nodeRef: String) : Route

    @Serializable
    data class PolicyGroupEdit(val tag: String? = null) : Route

    @Serializable
    data object AdvancedSettings : Route

    @Serializable
    data object InboundSettings : Route

    @Serializable
    data object NetworkMatching : Route

    @Serializable
    data object Tailscale : Route

    @Serializable
    data object RoutingRules : Route

    @Serializable
    data object ModuleSettings : Route

    @Serializable
    data object ThemeSettings : Route

    @Serializable
    data object KernelSettings : Route

    @Serializable
    data object Requests : Route

    @Serializable
    data object Usage : Route

    @Serializable
    data object Logs : Route

    @Serializable
    data object About : Route

    @Serializable
    data class JsonEdit(val documentId: String) : Route

}

/**
 * 持有后退栈的简单导航助手。
 */
class Navigator(
    val backStack: NavBackStack,
) {
    private val sidebarExitHandlers = mutableMapOf<NavKey, (() -> Unit) -> Unit>()

    fun push(key: NavKey) {
        // Miuix Nav 默认以路由值作为 contentKey，转场期间的重复点击不能再次入栈。
        if (key !in backStack) backStack.add(key)
    }

    fun pop() {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }

    internal fun popIfCurrent(route: Route) {
        if (backStack.lastOrNull() === route) pop()
    }

    internal fun interceptSidebarExit(route: Route, handler: (() -> Unit) -> Unit): () -> Unit {
        sidebarExitHandlers[route] = handler
        return { if (sidebarExitHandlers[route] === handler) sidebarExitHandlers.remove(route) }
    }

    internal fun returnToMain(onReturned: () -> Unit) {
        val route = backStack.lastOrNull() ?: return
        val leave = {
            // 确认可能晚于页面离开；只允许原条目完成这次跳转。
            if (backStack.lastOrNull() === route) {
                while (backStack.size > 1) pop()
                onReturned()
            }
        }
        sidebarExitHandlers[route]?.invoke(leave) ?: leave()
    }
}

@Composable
fun rememberNavigator(startRoute: Route): Navigator {
    val backStack = rememberNavBackStack<Route>(startRoute)
    return remember(backStack) { Navigator(backStack) }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> {
    error("LocalNavigator not provided")
}
@Composable
internal fun SidebarExitHandler(route: Route, onExitRequested: (() -> Unit) -> Unit) {
    val navigator = LocalNavigator.current
    val handler = rememberUpdatedState(onExitRequested)
    DisposableEffect(navigator, route) {
        val unregister = navigator.interceptSidebarExit(route) { handler.value(it) }
        onDispose(unregister)
    }
}
