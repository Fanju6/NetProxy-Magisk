package com.fanjv.netproxy.core.config

import kotlinx.serialization.Serializable

@Serializable
data class ManagedConfigDocument(
    val id: String,
    val filename: String,
    val category: String,
    val editable: Boolean,
    val section: String = ""
)

@Serializable
data class ConfigSnapshot(val content: String, val revision: String)
