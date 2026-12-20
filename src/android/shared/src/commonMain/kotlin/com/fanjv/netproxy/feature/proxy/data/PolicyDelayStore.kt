package com.fanjv.netproxy.feature.proxy.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class PolicyDelays(
    val coreIdentity: Long = 0,
    val groups: Map<String, Map<String, Int>> = emptyMap(),
)

class PolicyDelayStore(
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    fun load(): PolicyDelays = try {
        read()?.let { Json.decodeFromString<PolicyDelays>(it) } ?: PolicyDelays()
    } catch (_: SerializationException) {
        PolicyDelays()
    }

    fun save(delays: PolicyDelays) {
        write(Json.encodeToString(delays))
    }
}
