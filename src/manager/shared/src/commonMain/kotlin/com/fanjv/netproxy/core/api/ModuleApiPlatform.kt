package com.fanjv.netproxy.core.api

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

expect abstract class ModuleResponseBody
expect class ModuleDownloadTarget

internal expect val moduleRequestDispatcher: CoroutineDispatcher
internal expect fun <T> withModuleLock(lock: Any, action: () -> T): T
internal expect fun <T> Json.decodeModuleBody(body: ModuleResponseBody, serializer: KSerializer<T>): T
internal expect fun validateConnectionAddress(address: String)
internal expect fun encodeModulePathSegment(value: String): String
