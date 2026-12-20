@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.core.api

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BrowserModuleTransport : ModuleApiTransport {
    private val codec = ModuleApiCodec(Json { ignoreUnknownKeys = true; explicitNulls = false })
    private var connection: ModuleConnection? = null
    private val deviceAddress = MutableStateFlow("")
    val localAddresses = deviceAddress.asStateFlow()

    override suspend fun reconnect(candidate: ModuleConnection) {
        val validated = candidate.validate()
        val response = fetch(validated, "/info", method = "GET")
        val info = codec.decode(response.status, response)
        if (info.code != "api.info") throw ModuleApiException("api.invalid_response", "Not a NetProxy API")
        deviceAddress.value = ((info.data as? JsonObject)?.get("device_ipv4") as? JsonPrimitive)?.contentOrNull.orEmpty()
        connection = validated
    }

    override suspend fun <T> request(
        method: String, path: String, body: JsonObject?, query: Map<String, String>,
        mutation: Boolean, decode: (Int, ModuleResponseBody) -> T,
    ): T {
        val response = fetch(activeConnection(), path, query, method, body, timeout = moduleRequestTimeout(path, mutation))
        return decode(response.status, response)
    }

    override suspend fun image(path: String): ByteArray {
        val response = fetch(activeConnection(), path, kind = "image", timeout = 15_000)
        val bytes = response.bytes ?: run {
            codec.decode(response.status, response)
            throw ModuleApiException("api.image_failed", "Cannot read application icon")
        }
        return ByteArray(byteLength(bytes)) { byteAt(bytes, it).toByte() }
    }

    override suspend fun download(path: String, query: Map<String, String>, destination: ModuleDownloadTarget) {
        val response = fetch(activeConnection(), path, query, kind = "download", filename = destination.name, timeout = 150_000)
        if (response.status !in 200..299) codec.decode(response.status, response)
    }

    override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
        val target = activeConnection()
        val url = endpoint(target, "/events", mapOf("topics" to topics.sorted().joinToString(",")))
        callbackFlow {
            val handle = watchBrowser(url, target.secret,
                { name, content -> trySend(ModuleEvent(name, content)).isSuccess },
                { close(ModuleApiException("api.disconnected", "The event stream disconnected")) })
            awaitClose { abort(handle) }
        }.buffer(8).collect { consume(it) }
    }

    private fun activeConnection(): ModuleConnection =
        connection ?: throw ModuleApiException("api.connection_failed", "Connect to a NetProxy API first")

    private suspend fun fetch(
        target: ModuleConnection, path: String, query: Map<String, String> = emptyMap(), method: String = "GET",
        body: JsonObject? = null, kind: String = "json", filename: String = "", timeout: Int = 5_000,
    ): BrowserResponse = suspendCancellableCoroutine { continuation ->
        val handle = requestBrowser(endpoint(target, path, query), target.secret, method, body?.toString(), kind, filename, timeout,
            { status, content, bytes -> continuation.resume(BrowserResponse(status, content, bytes)) },
            { continuation.resumeWithException(ModuleApiException("api.connection_failed", "Cannot connect to the NetProxy API")) })
        continuation.invokeOnCancellation { abort(handle) }
    }

    private fun endpoint(target: ModuleConnection, path: String, query: Map<String, String>): String {
        require(path.startsWith('/') && '?' !in path && '#' !in path)
        val url = target.address.trimEnd('/') + "/api/v1" + path
        return if (query.isEmpty()) url else url + query.entries.joinToString(prefix = "?", separator = "&") {
            encodeModulePathSegment(it.key) + "=" + encodeModulePathSegment(it.value)
        }
    }

    private class BrowserResponse(val status: Int, override val text: String, val bytes: JsAny?) : ModuleResponseBody()
}


@JsFun("(handle) => handle.abort()")
private external fun abort(handle: JsAny)

@JsFun("(bytes) => bytes.length")
private external fun byteLength(bytes: JsAny): Int

@JsFun("(bytes, index) => bytes[index]")
private external fun byteAt(bytes: JsAny, index: Int): Int

@JsFun("""(url, secret, method, body, kind, filename, timeout, receive, fail) => {
    const controller = new AbortController();
    const headers = {};
    if (secret) headers.Authorization = 'Bearer ' + secret;
    if (body !== null) headers['Content-Type'] = 'application/json';
    const timer = setTimeout(() => controller.abort(), timeout);
    (async () => {
        const response = await fetch(url, {
            method, headers, body, credentials: 'omit', redirect: 'error', signal: controller.signal
        });
        const output = response.ok ? kind : 'json';
        const mime = (response.headers.get('Content-Type') || '').split(';')[0].trim();
        if ((output === 'image' && mime !== 'image/png') ||
            (output === 'download' && mime !== 'application/gzip')) throw new Error('Invalid response type');
        const limit = output === 'image' ? 262144 : output === 'download' ? 67108864 : 8388608;
        if (!response.body || Number(response.headers.get('Content-Length')) > limit) throw new Error('Invalid length');
        const reader = response.body.getReader();
        const chunks = [];
        let length = 0;
        try {
            for (;;) {
                const {value, done} = await reader.read();
                if (done) break;
                length += value.byteLength;
                if (length > limit) throw new Error('Response too large');
                chunks.push(value);
            }
        } finally { reader.releaseLock(); }
        const blob = new Blob(chunks, {type: mime});
        if (output === 'download') {
            if (!length) throw new Error('Empty response');
            const link = document.createElement('a');
            link.href = URL.createObjectURL(blob);
            link.download = filename;
            link.click();
            setTimeout(() => URL.revokeObjectURL(link.href), 1000);
            receive(response.status, '', null);
        } else if (output === 'image') {
            receive(response.status, '', new Uint8Array(await blob.arrayBuffer()));
        } else {
            receive(response.status, await blob.text(), null);
        }
    })().catch(() => { controller.abort(); fail(); }).finally(() => clearTimeout(timer));
    return controller;
}""")
private external fun requestBrowser(
    url: String, secret: String, method: String, body: String?, kind: String, filename: String, timeout: Int,
    receive: (Int, String, JsAny?) -> Unit, fail: () -> Unit,
): JsAny

@JsFun("""(url, secret, receive, finish) => {
    const controller = new AbortController();
    const headers = secret ? {Authorization: 'Bearer ' + secret} : {};
    let timer;
    const resetTimeout = () => {
        clearTimeout(timer);
        timer = setTimeout(() => controller.abort(), 30000);
    };
    resetTimeout();
    (async () => {
        const response = await fetch(url, {headers, credentials: 'omit', redirect: 'error', signal: controller.signal});
        if (!response.ok || !response.body || !/^text\/event-stream(?:;|$)/i.test(response.headers.get('Content-Type') || '')) return;
        const decoder = new TextDecoder('utf-8', {fatal: true});
        const encoder = new TextEncoder();
        const reader = response.body.getReader();
        const limit = 4194304;
        const topics = ['status', 'traffic', 'groups', 'subscriptions'];
        let pending = '', name = '', data = '';
        try {
            for (;;) {
                const {value, done} = await reader.read();
                if (done) return;
                resetTimeout();
                pending += decoder.decode(value, {stream: true});
                let start = 0, end;
                while ((end = pending.indexOf('\n', start)) >= 0) {
                    const line = pending.slice(start, end).replace(/\r$/, '');
                    start = end + 1;
                    if (line.length > limit) return;
                    if (line === '') {
                        if (data && (!topics.includes(name) || encoder.encode(data).length > limit || !receive(name, data))) return;
                        name = data = '';
                    } else if (line.startsWith('event:')) {
                        name = line.slice(6).replace(/^ /, '');
                    } else if (line.startsWith('data:')) {
                        data += (data ? '\n' : '') + line.slice(5).replace(/^ /, '');
                    }
                    if (data.length > limit) return;
                }
                pending = pending.slice(start);
                if (pending.length > limit) return;
            }
        } finally { reader.releaseLock(); }
    })().catch(() => {}).finally(() => { clearTimeout(timer); controller.abort(); finish(); });
    return controller;
}""")
private external fun watchBrowser(url: String, secret: String, receive: (String, String) -> Boolean, finish: () -> Unit): JsAny
