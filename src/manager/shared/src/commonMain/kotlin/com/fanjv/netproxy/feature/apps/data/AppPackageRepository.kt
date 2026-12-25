package com.fanjv.netproxy.feature.apps.data

import com.fanjv.netproxy.core.api.NetProxyApiClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class AppEntry(
    val identifier: String,
    val label: String,
    val uid: Int? = null,
    val system: Boolean = false,
    @SerialName("version_code") val versionCode: Long? = null,
    @SerialName("last_update_time") val lastUpdateTime: Long? = null,
    @SerialName("icon_key") val iconKey: String,
    val domestic: Boolean? = null,
)

@Serializable
data class UserApps(val id: Int? = null, val name: String = "", val revision: String = "", val apps: List<AppEntry>)
@Serializable
data class AppsSnapshot(val users: List<UserApps>)

class AppPackageRepository(private val client: NetProxyApiClient) {
    private val mutex = Mutex()
    private class Generation {
        val query = Mutex()
        var snapshot: AppsSnapshot? = null
    }
    private var generation = Generation()

    suspend fun classify(): Map<String, Boolean> {
        val result = client.read<AppsSnapshot>("/apps", mapOf("smart" to "true"))
        return buildMap {
            for (user in result.users) for (app in user.apps) {
                put("${requireNotNull(user.id)}:${app.identifier}", requireNotNull(app.domestic))
            }
        }
    }

    suspend fun snapshot(): AppsSnapshot {
        val current = mutex.withLock { generation }
        return current.query.withLock {
            current.snapshot?.let { return@withLock it }
            val result = client.read<AppsSnapshot>("/apps")
            // 旧请求只填充旧代的快照，不得覆盖失效后创建的新缓存。
            current.snapshot = result
            result
        }
    }

    suspend fun icon(key: String): ByteArray = client.image("/apps/icons/$key")

    suspend fun invalidatePackageListingCaches() = mutex.withLock {
        generation = Generation()
    }
}
