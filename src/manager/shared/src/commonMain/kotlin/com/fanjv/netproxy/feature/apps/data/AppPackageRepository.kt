package com.fanjv.netproxy.feature.apps.data

import com.fanjv.netproxy.core.api.NetProxyApiClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class AndroidApp(
    @SerialName("package_name") val packageName: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    @SerialName("version_code") val versionCode: Long,
    @SerialName("last_update_time") val lastUpdateTime: Long,
    @SerialName("icon_key") val iconKey: String,
    val domestic: Boolean? = null,
)

@Serializable
data class AndroidUserApps(val id: Int, val name: String, val revision: String, val apps: List<AndroidApp>)
@Serializable
data class AndroidAppsSnapshot(val users: List<AndroidUserApps>)

class AppPackageRepository(private val client: NetProxyApiClient) {
    private val mutex = Mutex()
    private class Generation {
        val query = Mutex()
        var snapshot: AndroidAppsSnapshot? = null
    }
    private var generation = Generation()

    suspend fun processes(): List<String> = client.read("/desktop/apps")

    suspend fun classify(): Map<String, Boolean> {
        val result = client.read<AndroidAppsSnapshot>("/android/apps", mapOf("smart" to "true"))
        return buildMap {
            for (user in result.users) for (app in user.apps) {
                put("${user.id}:${app.packageName}", requireNotNull(app.domestic))
            }
        }
    }

    suspend fun snapshot(): AndroidAppsSnapshot {
        val current = mutex.withLock { generation }
        return current.query.withLock {
            current.snapshot?.let { return@withLock it }
            val result = client.read<AndroidAppsSnapshot>("/android/apps")
            // 旧请求只填充旧代的快照，不得覆盖失效后创建的新缓存。
            current.snapshot = result
            result
        }
    }

    suspend fun icon(key: String): ByteArray = client.image("/android/icons/$key")

    suspend fun invalidatePackageListingCaches() = mutex.withLock {
        generation = Generation()
    }
}
