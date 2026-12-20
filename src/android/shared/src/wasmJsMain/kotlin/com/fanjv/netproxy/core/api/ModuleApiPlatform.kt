@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.api

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

actual abstract class ModuleResponseBody {
    internal abstract val text: String
}

actual class ModuleDownloadTarget(val name: String)

internal actual val moduleRequestDispatcher: CoroutineDispatcher get() = Dispatchers.Default

internal actual fun <T> withModuleLock(lock: Any, action: () -> T): T = action()

@JsFun("(value) => encodeURIComponent(value)")
private external fun encodePathSegment(value: String): String

internal actual fun encodeModulePathSegment(value: String): String = encodePathSegment(value)

internal actual fun <T> Json.decodeModuleBody(body: ModuleResponseBody, serializer: KSerializer<T>): T =
    decodeFromString(serializer, body.text)

@JsFun("""(value) => {
    try {
        const url = new URL(value);
        return (url.protocol === 'http:' || url.protocol === 'https:') &&
            !url.username && !url.password && !url.search && !url.hash &&
            url.pathname === '/' && value.trim() === value && !/[?#]/.test(value);
    } catch (_) { return false; }
}""")
private external fun validBrowserAddress(value: String): Boolean

internal actual fun validateConnectionAddress(address: String) {
    require(validBrowserAddress(address))
}
