package com.fanjv.netproxy

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun ServiceStatusSnapshot.tileRunning(): Boolean? = when (state) {
    "ready" if coreStartedAtMillis > 0 -> true
    "stopped" if (pid ?: 0) == 0 -> false
    else -> null
}

internal suspend fun readTileRunning(readStatus: suspend () -> ServiceStatusSnapshot): Boolean? {
    repeat(3) { attempt ->
        if (attempt > 0) delay(500)
        val status = try {
            withTimeoutOrNull(2_000) { readStatus() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error !is ModuleApiException || error.resultCode != "api.connection_failed") return null
            null
        }
        if (status != null) {
            status.tileRunning()?.let { return it }
            when (status.state) {
                "preparing", "starting", "ready", "stopping" -> Unit
                else -> return null
            }
        }
    }
    return null
}

internal suspend fun toggleTile(
    expected: Boolean,
    readStatus: suspend () -> ServiceStatusSnapshot,
    action: suspend (String) -> Unit,
): Boolean? {
    val actual = readTileRunning(readStatus)
    if (actual != expected) return actual
    currentCoroutineContext().ensureActive()
    try {
        action(if (expected) "stop" else "start")
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // 写入结果未知时只回读，不能重发。
    }
    return readTileRunning(readStatus)
}

/** 快捷设置磁贴：一键切换代理服务的启停，并同步磁贴状态。 */
class NetProxyTileService : TileService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var refreshJob: Job? = null
    private var toggleJob: Job? = null
    private var listening = false

    private val repository
        get() = (application as NetProxyApplication).container.serviceRepository

    override fun onStartListening() {
        super.onStartListening()
        listening = true
        if (toggleJob?.isActive == true) return
        refreshJob?.cancel()
        refreshJob = serviceScope.launch { applyTileState(readTileRunning(repository::status)) }
    }

    override fun onStopListening() {
        listening = false
        refreshJob?.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (toggleJob?.isActive == true) return
        // 系统保留的颜色只表示用户看到的状态，启停前仍须向 API 核对。
        val expected = when (qsTile?.state) {
            Tile.STATE_ACTIVE -> true
            Tile.STATE_INACTIVE -> false
            else -> return
        }
        refreshJob?.cancel()
        toggleJob = serviceScope.launch {
            val service = repository
            applyTileState(toggleTile(expected, service::status, service::action))
        }
    }

    private suspend fun applyTileState(isRunning: Boolean?) {
        currentCoroutineContext().ensureActive()
        if (!listening) return
        val tile = qsTile ?: return
        tile.state = when (isRunning) {
            true -> Tile.STATE_ACTIVE
            false -> Tile.STATE_INACTIVE
            null -> Tile.STATE_UNAVAILABLE
        }
        tile.icon = Icon.createWithResource(
            this,
            if (isRunning == true) R.drawable.ic_qs_active else R.drawable.ic_qs_inactive
        )
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
