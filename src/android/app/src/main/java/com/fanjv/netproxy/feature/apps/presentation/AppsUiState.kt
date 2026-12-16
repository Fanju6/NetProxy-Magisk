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
    val id: String get() = "$userId:$packageName"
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
private val domesticPackage = Regex(
    """^(?:cn|com\.(?:tencent|taobao|alibaba|alipay|jingdong|sina|baidu|xiaomi|meituan|autonavi|netease|zhihu|xunmeng|bilibili|bytedance|xiaohongshu)|com\.ss\.android\.ugc\.aweme|tv\.danmaku\.bili|com\.eg\.android\.AlipayGphone)(?:\.|$)"""
)

internal fun AppsUiState.smartSelection(): Set<String> {
    val selected = proxiedApps.toMutableSet()
    for (app in allApps) {
        val domestic = domesticPackage.containsMatchIn(app.packageName)
        if (domestic == (appProxyMode == "blacklist")) selected.add(app.id) else selected.remove(app.id)
    }
    return selected
}

internal fun AppsUiState.clipboardSelection(text: String): Set<String> {
    val installed = masterAppList.mapTo(hashSetOf()) { it.id }
    return text.lineSequence().map { it.trim() }.map { if (':' in it) it else "0:$it" }
        .filterTo(linkedSetOf()) { it in installed }
}

internal fun AppsUiState.orderedApps(items: List<AppInfoModel> = allApps): List<AppInfoModel> {
    if (!appProxyEnabled || !appSelectedFirst) return items
    val (selected, other) = items.partition { it.id in proxiedApps }
    return if (appReverseSort) other + selected else selected + other
}
