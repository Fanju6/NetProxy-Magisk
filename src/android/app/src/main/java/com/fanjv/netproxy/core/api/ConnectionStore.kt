package com.fanjv.netproxy.core.api

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException

internal class ConnectionStore internal constructor(
    readContent: () -> String?,
    private val persistContent: (String) -> Unit,
) {
    constructor(context: Context) : this(AtomicFile(File(context.noBackupFilesDir, "module-http.json")))

    private constructor(file: AtomicFile) : this(
        readContent = {
            val input = try { file.openRead() } catch (_: FileNotFoundException) { null }
            input?.use { it.bufferedReader().readText() }
        },
        persistContent = { content ->
            val output = file.startWrite()
            try {
                output.write(content.toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            }
        },
    )

    private val saved by lazy {
        runCatching {
            readContent()?.let {
                require(it.length <= 4096)
                Json.decodeFromString<ModuleConnection>(it).validate()
            }
        }.getOrNull()
    }
    @Volatile private var current: ModuleConnection? = null

    fun read(): ModuleConnection? = current ?: saved

    @Synchronized fun write(connection: ModuleConnection) {
        persistContent(Json.encodeToString(connection.validate()))
        current = connection
    }
}
