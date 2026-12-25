package com.fanjv.netproxy.feature.apps.presentation

import androidx.compose.runtime.Immutable

@Immutable
data class AppInfoModel(
    val packageName: String,
    val label: String,
    val userId: String = "0",
    val isSystem: Boolean = false,
    val iconKey: String = "",
) {
    val id: String get() = if (userId.isEmpty()) packageName else "$userId:$packageName"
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
    if (!appSelectedFirst) return items
    val (selected, other) = items.partition { it.id in proxiedApps }
    return if (appReverseSort) other + selected else selected + other
}
