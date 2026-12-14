package com.fanjv.netproxy

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.fanjv.netproxy.core.module.ServiceStatusSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal fun ServiceStatusSnapshot.tileRunning(): Boolean? = when (state) {
    "ready" if coreStartedAtMillis > 0 -> true
    "stopped" if (pid ?: 0) == 0 -> false
    else -> null
}

/** 快捷设置磁贴：一键切换代理服务的启停，并同步磁贴状态。 */
class NetProxyTileService : TileService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var refreshJob: Job? = null
    private var toggleJob: Job? = null
    private var confirmed: Boolean? = null

    private val repository
        get() = (application as NetProxyApplication).container.serviceRepository

    override fun onStartListening() {
        super.onStartListening()
        if (toggleJob?.isActive == true) return
        refreshJob?.cancel()
        applyTileState(null)
        refreshJob = serviceScope.launch { syncTileState() }
    }

    override fun onStopListening() {
        refreshJob?.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (toggleJob?.isActive == true) return
        val expected = confirmed ?: return
        refreshJob?.cancel()
        applyTileState(null)
        toggleJob = serviceScope.launch {
            try {
                // 面板展开后，管理器或其他入口可能已改变服务状态。
                if (repository.status().tileRunning() == expected) {
                    repository.action(if (expected) "stop" else "start")
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                // 写入结果未知时只回读，不能重发。
            }
            syncTileState()
        }
    }

    private suspend fun syncTileState() {
        try {
            var status = repository.status()
            for (attempt in 1..5) {
                if (status.state != "preparing" && status.state != "starting" && status.state != "stopping") break
                delay(500)
                status = repository.status()
            }
            currentCoroutineContext().ensureActive()
            applyTileState(status.tileRunning())
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            currentCoroutineContext().ensureActive()
            applyTileState(null)
        }
    }

    private fun applyTileState(isRunning: Boolean?) {
        confirmed = isRunning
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
