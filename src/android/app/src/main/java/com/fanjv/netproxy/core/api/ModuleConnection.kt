package com.fanjv.netproxy.core.api

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.net.URI

@Serializable
internal data class ModuleConnection(
    val address: String,
    val secret: String,
) {
    fun validate(): ModuleConnection {
        validateModuleAddress(address)
        if (!isValidSecret(secret)) throw ModuleApiException("api.secret_invalid", "API 密钥格式无效")
        return this
    }

    override fun toString() = "ModuleConnection(address=$address)"

    companion object {
        val Default = ModuleConnection("http://127.0.0.1:9090", "NETPROXY")
        private val secretPattern = Regex("[A-Za-z0-9._~+/-]{8,256}")
        fun isValidSecret(secret: String) = secret.isEmpty() || secret.matches(secretPattern)
    }
}

internal fun validateModuleAddress(address: String) {
    val uri = URI(address)
    require(uri.scheme == "http" && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
    require(uri.path.isNullOrEmpty() && uri.port in 1..65535)
    val host = requireNotNull(uri.host).removeSurrounding("[", "]")
    require(host == "127.0.0.1" || host == "::1")
}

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
