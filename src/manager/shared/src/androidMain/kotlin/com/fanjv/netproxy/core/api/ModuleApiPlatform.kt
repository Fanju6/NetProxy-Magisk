package com.fanjv.netproxy.core.api

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder

actual typealias ModuleResponseBody = InputStream
actual typealias ModuleDownloadTarget = File

internal actual val moduleRequestDispatcher: CoroutineDispatcher get() = Dispatchers.IO

internal actual fun <T> withModuleLock(lock: Any, action: () -> T): T = synchronized(lock, action)
internal actual fun encodeModulePathSegment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

@OptIn(ExperimentalSerializationApi::class)
internal actual fun <T> Json.decodeModuleBody(body: ModuleResponseBody, serializer: KSerializer<T>): T =
    decodeFromStream(serializer, body)

internal actual fun validateConnectionAddress(address: String) {
    val uri = URI.create(address)
    require(uri.scheme == "http" && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
    require(uri.path.isNullOrEmpty() && uri.port in 1..65535)
    val host = requireNotNull(uri.host).removeSurrounding("[", "]")
    require(host == "127.0.0.1" || host == "::1")
}
