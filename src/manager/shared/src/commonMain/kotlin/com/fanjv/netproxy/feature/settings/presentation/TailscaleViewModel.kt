package com.fanjv.netproxy.feature.settings.presentation

import androidx.lifecycle.ViewModel
import com.fanjv.netproxy.core.api.NetProxyApiClient
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.module.ServiceRepository
import com.fanjv.netproxy.feature.routing.model.MAIN_CONFIG
import com.fanjv.netproxy.feature.routing.model.NativeRules
import com.fanjv.netproxy.feature.routing.model.Tailnet
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class TailDevice(
    val name: String = "",
    val dns: String = "",
    val os: String = "",
    val ips: List<String> = emptyList(),
    val online: Boolean = false,
) {
    val title get() = name.ifBlank { dns.ifBlank { ips.firstOrNull().orEmpty() } }
}

@Serializable
internal data class TailStatus(
    val state: String,
    @SerialName("auth_url") val authUrl: String = "",
    @SerialName("key_auth") val keyAuth: Boolean = false,
    val network: String = "",
    val self: TailDevice? = null,
    val peers: List<TailDevice> = emptyList(),
) {
    // Starting 也可能是在恢复已有会话，不能据此判断未登录。
    fun forDisplay(previous: TailStatus?): TailStatus? = when (state) {
        "Starting", "ServiceStarting" -> previous?.takeIf { it.state == "Running" }
        else -> this
    }
}

internal class TailscaleViewModel(
    private val api: NetProxyApiClient,
    private val config: ConfigRepository,
    private val service: ServiceRepository,
) : ViewModel() {
    private val document = MutableStateFlow<Tailnet?>(null)
    val settings = document.asStateFlow()
    private var revision = ""
    private val refresh = MutableStateFlow(0)

    // 切换登录会话时清空设备和授权链接；同一会话内重载配置则保留设备。
    @OptIn(ExperimentalCoroutinesApi::class)
    val status = refresh.flatMapLatest {
        observeStatus().runningFold<TailStatus, TailStatus?>(null) { previous, next -> next.forDisplay(previous) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeStatus() = service.observe().map { it.getOrNull()?.let { s -> s.state to s.coreStartedAtMillis } }
        .distinctUntilChanged().transformLatest { core ->
            if (core?.first != "ready") {
                emit(TailStatus(when (core?.first) {
                    "stopped", "failed" -> "ServiceStopped"
                    "preparing", "starting", "stopping" -> "ServiceStarting"
                    else -> "Unavailable"
                }))
                return@transformLatest
            }
            emit(TailStatus("ServiceStarting"))
            while (true) {
                val snapshot = try {
                    api.read<TailStatus>("/tailscale")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    TailStatus("Unavailable")
                }
                emit(snapshot)
                delay(when (snapshot.state) {
                    "Running" -> 10_000L
                    "Starting" -> 1_000L
                    else -> 3_000L
                })
            }
        }.distinctUntilChanged().transformLatest { snapshot ->
            // 短暂断连时丢弃旧链接，等下一次轮询；持续未就绪才显示重试。
            val timeout = when (snapshot.state) {
                "Starting", "ServiceStarting" -> 10_000L
                "Unavailable" -> 3_500L
                else -> return@transformLatest emit(snapshot)
            }
            emit(if (snapshot.state == "Unavailable") TailStatus("ServiceStarting") else snapshot)
            delay(timeout)
            emit(TailStatus("Unavailable"))
        }

    suspend fun load() {
        readSettings()
        refresh.update { it + 1 }
    }

    private suspend fun readSettings() {
        val snapshot = config.readSnapshot(MAIN_CONFIG)
        val next = withContext(Dispatchers.Default) { Tailnet(NativeRules.parse(snapshot.content)) }
        revision = snapshot.revision
        document.value = next
    }

    suspend fun change(enabled: Boolean, subnets: Boolean, hostname: String? = null) {
        val current = document.value ?: return
        val content = withContext(Dispatchers.Default) { current.update(enabled, subnets, hostname ?: current.hostname) }
        try {
            config.apply(MAIN_CONFIG, content, revision)
        } finally {
            readSettings()
        }
    }

    suspend fun start() = service.action("start")

    suspend fun session(login: Boolean, key: String? = null) {
        if (login) api.post("/tailscale/session", buildJsonObject { if (key != null) put("auth_key", key) })
        else api.delete("/tailscale/session")
        refresh.update { it + 1 }
    }
}
