package com.fanjv.netproxy.feature.apps.presentation

import androidx.compose.runtime.Immutable
import com.fanjv.netproxy.feature.apps.data.AppsSnapshot
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@Immutable
data class AppInfoModel(
    val packageName: String,
    val label: String,
    val userId: String = "0",
    val isSystem: Boolean = false,
    val iconKey: String = "",
) {
    val id: String = if (userId.isEmpty()) packageName else "$userId:$packageName"

    fun matches(query: String) = label.contains(query, ignoreCase = true) || packageName.contains(query, ignoreCase = true)
}

internal suspend fun AppsSnapshot.displayApps(perProfile: Boolean, extra: Collection<String> = emptyList()): List<AppInfoModel> {
    val context = currentCoroutineContext()
    // 按包名选路时跨用户去重，优先使用主用户的名称和图标。
    val seen = if (perProfile) null else mutableSetOf<String>()
    return buildList {
        for (user in if (perProfile) users else users.sortedBy { it.id }) {
            val profile = if (perProfile) requireNotNull(user.id).toString() else ""
            for (app in user.apps) {
                context.ensureActive()
                if (seen?.add(app.identifier) == false) continue
                add(AppInfoModel(app.identifier, app.label.ifBlank { app.identifier }, profile, app.system, app.iconKey))
            }
        }
        // 桌面进程退出后仍可取消勾选。
        for (id in extra) if (seen?.add(id) == true) add(AppInfoModel(id, id, userId = ""))
        sortWith { left, right ->
            context.ensureActive()
            val label = left.label.compareTo(right.label, ignoreCase = true)
            if (label != 0) label else left.id.compareTo(right.id)
        }
    }
}

@Immutable
data class AppsUiState(
    val policyConfirmed: Boolean = false,
    val appProxyEnabled: Boolean = false,
    val appProxyMode: String = "blacklist",
    val proxyApps: Set<String> = emptySet(),
    val bypassApps: Set<String> = emptySet(),
    val proxiedApps: Set<String> = emptySet(),
    val allApps: List<AppInfoModel> = emptyList(),
    val masterAppList: List<AppInfoModel> = emptyList(),
    val appSearchQuery: String = "",
    val searchResults: List<AppInfoModel> = emptyList(),
    val showSystemApps: Boolean = false,
    val appSelectedFirst: Boolean = true,
    val appReverseSort: Boolean = false,
    val appShowPackageName: Boolean = true,
    val isLoadingApps: Boolean = false,
    val isFilteringApps: Boolean = false,
    val hasLoadedApps: Boolean = false,
    val hasPendingPolicy: Boolean = false,
    val isSavingPolicy: Boolean = false,
    val requiresPolicyReload: Boolean = false,
    val error: String = ""
)

// 只按包名估算，不读取 APK 或上传应用列表。
data class SmartSelection(val proxy: Set<String>, val bypass: Set<String>)

fun AppsUiState.smartSelection(domestic: Map<String, Boolean>): SmartSelection {
    val proxy = proxyApps.toMutableSet()
    val bypass = bypassApps.toMutableSet()
    for (app in allApps) {
        val local = domestic[app.id] ?: continue
        if (local) {
            bypass.add(app.id)
            proxy.remove(app.id)
        } else {
            proxy.add(app.id)
            bypass.remove(app.id)
        }
    }
    return SmartSelection(proxy, bypass)
}

fun AppsUiState.clipboardSelection(text: String): Set<String> {
    val installed = masterAppList.mapTo(hashSetOf()) { it.id }
    return text.lineSequence().map { it.trim() }.map { if (it in installed || ':' in it) it else "0:$it" }
        .filterTo(linkedSetOf()) { it in installed }
}

fun AppsUiState.orderedApps(items: List<AppInfoModel> = allApps): List<AppInfoModel> {
    if (!appSelectedFirst || proxiedApps.isEmpty()) return items
    val (selected, other) = items.partition { it.id in proxiedApps }
    return if (appReverseSort) other + selected else selected + other
}
