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
)

internal class TailscaleViewModel(
    private val api: NetProxyApiClient,
    private val config: ConfigRepository,
    private val service: ServiceRepository,
) : ViewModel() {
    private val document = MutableStateFlow<Tailnet?>(null)
    val settings = document.asStateFlow()
    private var revision = ""
    private val refresh = MutableStateFlow(0)

    // 只在页面可见且核心运行时读取组网信息；切换核心实例后不复用旧登录地址。
    @OptIn(ExperimentalCoroutinesApi::class)
    val status = refresh.flatMapLatest {
        service.observe().map { it.getOrNull()?.let { s -> s.state to s.coreStartedAtMillis } }
            .distinctUntilChanged().flatMapLatest { core ->
                flow {
                    if (core?.first != "ready") {
                        emit(TailStatus(when (core?.first) {
                            "stopped", "failed" -> "ServiceStopped"
                            "starting", "stopping" -> "ServiceStarting"
                            else -> "Unavailable"
                        }))
                        return@flow
                    }
                    while (true) {
                        val snapshot = try {
                            api.read<TailStatus>("/tailscale")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            TailStatus("Unavailable")
                        }
                        emit(snapshot)
                        delay(if (snapshot.state == "Running") 10_000L else 3_000L)
                    }
                }
            }
    }

    suspend fun load() {
        val snapshot = config.readSnapshot(MAIN_CONFIG)
        val next = withContext(Dispatchers.Default) { Tailnet(NativeRules.parse(snapshot.content)) }
        revision = snapshot.revision
        document.value = next
        refresh.update { it + 1 }
    }

    suspend fun change(enabled: Boolean, subnets: Boolean, hostname: String? = null) {
        val current = document.value ?: return
        val content = withContext(Dispatchers.Default) { current.update(enabled, subnets, hostname ?: current.hostname) }
        try {
            config.apply(MAIN_CONFIG, content, revision)
        } finally {
            load()
        }
    }

    suspend fun start() = service.action("start")

    suspend fun session(login: Boolean, key: String? = null) {
        if (login) api.post("/tailscale/session", buildJsonObject { if (key != null) put("auth_key", key) })
        else api.delete("/tailscale/session")
        refresh.update { it + 1 }
    }
}
