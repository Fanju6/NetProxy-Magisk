package com.fanjv.netproxy.core.api

import kotlinx.serialization.json.Json

class ConnectionStore(
    readContent: () -> String?,
    private val persistContent: (String) -> Unit,
) {
    private val saved by lazy {
        runCatching {
            readContent()?.let {
                require(it.length <= 4096)
                Json.decodeFromString<ApiConnection>(it).validate()
            }
        }.getOrNull()
    }
    @Volatile private var current: ApiConnection? = null

    fun read(): ApiConnection? = current ?: saved

    @Synchronized fun write(connection: ApiConnection) {
        persistContent(Json.encodeToString(connection.validate()))
        current = connection
    }
}
