package com.fanjv.netproxy.core.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import com.fanjv.netproxy.core.module.AndroidHostEnvironment
import kotlinx.serialization.json.JsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Protocol
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalHttpTransportTest {
    private lateinit var server: MockWebServer
    private lateinit var store: ConnectionStore
    private lateinit var transport: LocalHttpTransport
    private lateinit var credentials: ApiConnection
    private val diskReads = AtomicInteger()

    @Before fun setUp() {
        server = MockWebServer().apply {
            protocols = listOf(Protocol.HTTP_1_1)
            start(InetAddress.getByName("127.0.0.1"), 0)
        }
        credentials = ApiConnection("http://127.0.0.1:${server.port}", "a".repeat(64))
        store = ConnectionStore({ diskReads.incrementAndGet(); Json.encodeToString(credentials) }, {})
        transport = LocalHttpTransport(store, credentials)
    }

    @After fun tearDown() { server.close() }

    @Test fun reusesConnectionAndCachedCredentials() = runBlocking {
        server.enqueue(MockResponse(body = "first"))
        server.enqueue(MockResponse(body = "second"))
        assertEquals("first", read())
        assertEquals("second", read())
        val first = recorded()
        val second = recorded()
        assertEquals(first.connectionIndex, second.connectionIndex)
        assertEquals(1, second.exchangeIndex)
        assertEquals("Bearer ${credentials.secret}", first.headers["Authorization"])
        assertEquals(1, diskReads.get())
    }

    @Test fun cancellationAfterCompletionDoesNotDisconnectReusedConnection() = runBlocking {
        server.enqueue(MockResponse(body = "first"))
        server.enqueue(MockResponse.Builder().body("second").bodyDelay(1, TimeUnit.SECONDS).build())
        val first = async(Dispatchers.IO) { read() }
        assertEquals("first", first.await())
        val firstRequest = recorded()
        val decoding = CountDownLatch(1)
        val second = async(Dispatchers.IO) {
            transport.request("GET", "/info", null, emptyMap(), false) { _, input ->
                decoding.countDown()
                input.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(decoding.await(3, TimeUnit.SECONDS))
        first.cancel()
        assertEquals("second", withTimeout(3_000) { second.await() })
        assertEquals(firstRequest.connectionIndex, recorded().connectionIndex)
    }

    @Test fun cancellationWhileDecodingBodyCancelsOnlyItsCall() = runBlocking {
        server.enqueue(MockResponse.Builder().body("delayed").bodyDelay(1, TimeUnit.SECONDS).build())
        server.enqueue(MockResponse(body = "healthy"))
        val decoding = CountDownLatch(1)
        val released = CountDownLatch(1)
        val job = launch(Dispatchers.IO) {
            transport.request("GET", "/info", null, emptyMap(), false) { _, input ->
                decoding.countDown()
                try { input.readBytes() } finally { released.countDown() }
            }
        }
        assertTrue(decoding.await(3, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue(released.await(1, TimeUnit.SECONDS))
        assertEquals("healthy", read())
        assertEquals(2, server.requestCount)
        assertNotNull(store.read())
    }

    @Test fun decoderFailureClosesResponseAndRetainsCredentials() = runBlocking {
        server.enqueue(MockResponse(body = "first"))
        server.enqueue(MockResponse(body = "second"))
        val failure = IllegalArgumentException("test decoder")
        val result = runCatching {
            transport.request("GET", "/info", null, emptyMap(), false) { _, _ -> throw failure }
        }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(failure.message, result.exceptionOrNull()?.message)
        assertEquals("second", read())
        assertNotNull(store.read())
    }

    @Test fun staleUnauthorizedResponseDoesNotClearNewCredentials() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("denied").headersDelay(300, TimeUnit.MILLISECONDS).build())
        server.enqueue(MockResponse(body = "new credentials"))
        val old = async(Dispatchers.IO) { readStatus() }
        recorded()
        val replacement = credentials.copy(secret = "c".repeat(64))
        store.write(replacement)
        assertEquals(401, old.await())
        assertEquals(replacement, store.read())
        assertEquals("new credentials", read())
        assertEquals("Bearer ${replacement.secret}", recorded().headers["Authorization"])
    }

    @Test fun unauthorizedMutationKeepsCredentialsWithoutResending() = runBlocking {
        server.enqueue(MockResponse(code = 401, body = "denied"))
        val status = transport.request("POST", "/service/start", JsonObject(emptyMap()), emptyMap(), true) { code, input ->
            input.readBytes()
            code
        }
        assertEquals(401, status)
        assertEquals(credentials, store.read())
        assertEquals(1, server.requestCount)
        recorded()
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    private fun info(data: String = "{}") =
        MockResponse(body = """{"schema":1,"ok":true,"code":"api.info","message":"ok","data":$data}""")

    @Test fun firstUseSendsDefaultBearerDirectlyToApi() = runBlocking {
        val missing = ConnectionStore({ null }, {})
        val defaults = ApiConnection.Default.copy(address = credentials.address)
        server.enqueue(info("""{"device_ipv4":"192.168.50.2"}"""))
        val client = NetProxyApiClient(LocalHttpTransport(missing, defaults))
        val environment = AndroidHostEnvironment(client)
        assertEquals("192.168.50.2", environment.availability().deviceIpv4)
        val request = recorded()
        assertEquals("/api/v1/info", request.target)
        assertEquals("GET", request.method)
        assertEquals("Bearer NETPROXY", request.headers["Authorization"])
        assertEquals(1, server.requestCount)
    }

    @Test fun reconnectVerifiesCandidateBeforeSavingAndUsesItAfterRestart() = runBlocking {
        val old = requireNotNull(store.read())
        val candidate = old.copy(secret = "c".repeat(64))
        var saved: String? = null
        val pending = ConnectionStore({ Json.encodeToString(old) }, { saved = it })
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                assertEquals("/api/v1/info", request.target)
                assertEquals("GET", request.method)
                assertEquals("Bearer ${candidate.secret}", request.headers["Authorization"])
                assertEquals(old, pending.read())
                return info("""{"device_ipv4":"10.0.0.2"}""")
            }
        }
        val environment = AndroidHostEnvironment(NetProxyApiClient(LocalHttpTransport(pending)))
        assertEquals("10.0.0.2", environment.reconnect(candidate).deviceIpv4)
        assertEquals(candidate, pending.read())
        assertEquals(candidate, ConnectionStore({ saved }, {}).read())
        assertEquals(1, server.requestCount)
    }

    @Test fun wrongSecretAndNonApiResponsesDoNotReplaceSavedCredentials() = runBlocking {
        val old = requireNotNull(store.read())
        val candidate = old.copy(secret = "test-wrong")
        server.enqueue(MockResponse(code = 401,
            body = """{"schema":1,"ok":false,"code":"api.unauthorized","message":"denied","data":{}}"""))
        server.enqueue(MockResponse(body = """{"schema":1,"ok":true,"code":"other","message":"ok","data":{}}"""))
        val denied = runCatching { transport.reconnect(candidate) }.exceptionOrNull() as ModuleApiException
        assertEquals("api.unauthorized", denied.resultCode)
        assertSame(old, store.read())
        val unexpected = runCatching { transport.reconnect(candidate) }.exceptionOrNull() as ModuleApiException
        assertEquals("api.invalid_response", unexpected.resultCode)
        assertSame(old, store.read())
    }

    @Test fun emptySecretCanConnectWithoutAnAuthorizationHeader() = runBlocking {
        val candidate = credentials.copy(secret = "")
        server.enqueue(info())
        transport.reconnect(candidate)
        assertNull(recorded().headers["Authorization"])
        assertEquals(candidate, store.read())
    }

    @Test fun cancelledReconnectDoesNotDiscardWorkingCredentials() = runBlocking {
        val old = requireNotNull(store.read())
        server.enqueue(MockResponse.Builder().body("{}").headersDelay(1, TimeUnit.SECONDS).build())
        val pairing = launch(Dispatchers.IO) { transport.reconnect(credentials.copy(secret = "test-other")) }
        recorded()
        pairing.cancelAndJoin()
        assertSame(old, store.read())
        server.enqueue(MockResponse(body = "still connected"))
        assertEquals("still connected", read())
    }

    @Test fun cancellationBeforeResponseHeadersDoesNotRetryRead() = runBlocking {
        server.enqueue(MockResponse.Builder().body("late").headersDelay(1, TimeUnit.SECONDS).build())
        val reading = launch(Dispatchers.IO) { read() }
        recorded()
        reading.cancelAndJoin()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertEquals(1, server.requestCount)
        assertNotNull(store.read())
    }

    @Test fun stalePooledConnectionRecoversReadWithoutLosingCredentials() = runBlocking {
        server.enqueue(MockResponse.Builder().body("first").onResponseEnd(SocketEffect.CloseSocket()).build())
        assertEquals("first", read())
        delay(200)
        server.enqueue(MockResponse(body = "recovered"))
        assertEquals("recovered", read())
        assertEquals(2, server.requestCount)
        assertNotNull(store.read())
    }

    @Test fun connectionResetRecoversReadOnceWithoutInvalidatingCredentials() = runBlocking {
        val old = requireNotNull(store.read())
        val attempts = AtomicInteger()
        failBeforeResponse {
            if (attempts.incrementAndGet() == 1) IOException("Read error: Connection reset by peer") else null
        }
        server.enqueue(MockResponse(body = "recovered"))
        assertEquals("recovered", read())
        assertEquals(2, attempts.get())
        assertSame(old, store.read())
        assertEquals(1, server.requestCount)
    }

    @Test fun repeatedTlsConnectionResetDoesNotDiscardCredentialsOrReplayWrites() = runBlocking {
        val old = requireNotNull(store.read())
        val attempts = AtomicInteger()
        failBeforeResponse {
            attempts.incrementAndGet()
            IOException("Read error: Connection reset by peer")
        }
        assertEquals("api.connection_failed", (runCatching { read() }.exceptionOrNull() as ModuleApiException).resultCode)
        assertEquals(2, attempts.get())
        for (method in listOf("POST", "PUT", "DELETE")) {
            val before = attempts.get()
            val error = runCatching {
                transport.request(method, "/service/start", JsonObject(emptyMap()), emptyMap(), true) { _, input -> input.readBytes() }
            }.exceptionOrNull() as ModuleApiException
            assertEquals("api.connection_failed", error.resultCode)
            assertEquals(before + 1, attempts.get())
            assertSame(old, store.read())
        }
    }

    @Test fun protocolFailuresRetainCredentialsWithoutRetry() = runBlocking {
        val old = requireNotNull(store.read())
        for (failure in listOf(java.net.ProtocolException("invalid"))) {
            transport = LocalHttpTransport(store, credentials)
            val attempts = AtomicInteger()
            failBeforeResponse { attempts.incrementAndGet(); failure }
            val error = runCatching { read() }.exceptionOrNull() as ModuleApiException
            assertEquals("api.connection_failed", error.resultCode)
            assertEquals(1, attempts.get())
            assertSame(old, store.read())
        }
    }

    @Test fun responseBodyFailureDoesNotRetryOrInvalidateCredentials() = runBlocking {
        val old = requireNotNull(store.read())
        server.enqueue(MockResponse(body = "response started"))
        val error = runCatching {
            transport.request("GET", "/info", null, emptyMap(), false) { _, _ -> throw IOException("Read reset") }
        }.exceptionOrNull() as ModuleApiException
        assertEquals("api.connection_failed", error.resultCode)
        assertEquals(1, server.requestCount)
        assertSame(old, store.read())
    }

    @Test fun eventFailureKeepsCredentialsWithoutRetryingTheStream() = runBlocking {
        val old = requireNotNull(store.read())
        val attempts = AtomicInteger()
        failBeforeResponse { attempts.incrementAndGet(); IOException("Read reset") }
        val error = runCatching { transport.watch(setOf("status")) {} }.exceptionOrNull() as ModuleApiException
        assertEquals("api.connection_failed", error.resultCode)
        assertEquals(1, attempts.get())
        assertSame(old, store.read())
    }

    @Test fun headerFailureRetriesReadOnlyOnceAndNeverRepeatsWrites() = runBlocking {
        repeat(2) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()) }
        assertEquals("api.connection_failed", (runCatching { read() }.exceptionOrNull() as ModuleApiException).resultCode)
        assertEquals(2, server.requestCount)
        for (method in listOf("POST", "PUT", "DELETE")) {
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
            val before = server.requestCount
            val result = runCatching {
                transport.request(method, "/service/start", JsonObject(emptyMap()), emptyMap(), true) { _, input -> input.readBytes() }
            }
            assertEquals("api.connection_failed", (result.exceptionOrNull() as ModuleApiException).resultCode)
            assertEquals(before + 1, server.requestCount)
        }
    }

    @Test fun bodyFailureIsNotRetriedAfterResponseStarted() = runBlocking {
        server.enqueue(MockResponse.Builder().body("short").setHeader("Content-Length", "100")
            .onResponseEnd(SocketEffect.CloseSocket()).build())
        assertEquals("api.connection_failed", (runCatching { read() }.exceptionOrNull() as ModuleApiException).resultCode)
        assertEquals(1, server.requestCount)
        assertNotNull(store.read())
    }

    @Test fun sseAndIconReadsLeaveControlCapacityAndUseIndependentDispatchers() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.target.startsWith("/api/v1/events")) {
                    MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
                        .body("event: status\ndata: {}\n\n" + ": heartbeat\n\n".repeat(100))
                        .throttleBody(24, 100, TimeUnit.MILLISECONDS).build()
                } else MockResponse(body = "control")
        }
        val subscribed = CountDownLatch(1)
        val entered = java.util.concurrent.Semaphore(0)
        val release = CountDownLatch(1)
        val watching = launch(Dispatchers.IO) {
            transport.watch(setOf("status")) { subscribed.countDown(); awaitCancellation() }
        }
        val reads = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
        fun holdReads() {
            repeat(4) {
                reads += async(Dispatchers.IO) {
                    transport.request("GET", "/android/icons/fixture", null, emptyMap(), false) { _, input ->
                        input.readBytes()
                        entered.release()
                        check(release.await(5, TimeUnit.SECONDS))
                    }
                    Unit
                }
            }
        }
        try {
            assertTrue(subscribed.await(3, TimeUnit.SECONDS))
            holdReads()
            assertTrue(entered.tryAcquire(4, 3, TimeUnit.SECONDS))
            val control = withTimeout(1_000) {
                transport.request("POST", "/service/start", JsonObject(emptyMap()), emptyMap(), true) { _, input ->
                    input.readBytes().toString(Charsets.UTF_8)
                }
            }
            assertEquals("control", control)
            holdReads()
            assertTrue("SSE 不应占用普通请求的八个名额", entered.tryAcquire(4, 3, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            reads.forEach { it.await() }
            watching.cancelAndJoin()
        }
    }

    @Test fun savedConnectionRemainsUsableWhileCandidateIsBeingVerified() = runBlocking {
        val entered = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val candidate = credentials.copy(secret = "test-other")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.headers["Authorization"] == "Bearer ${candidate.secret}") {
                    entered.countDown()
                    check(finish.await(3, TimeUnit.SECONDS))
                    return info()
                }
                return MockResponse(body = "cached")
            }
        }
        val reconnect = async(Dispatchers.IO) { transport.reconnect(candidate) }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertEquals("cached", withTimeout(1_000) { read() })
        } finally {
            finish.countDown()
            reconnect.await()
        }
    }

    @Test fun redirectsAreReturnedWithoutFollowingOrLeakingBearer() = runBlocking {
        MockWebServer().use { target ->
            target.start()
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", target.url("/leak")).build())
            assertEquals(302, readStatus())
            assertEquals(1, server.requestCount)
            assertEquals(0, target.requestCount)
        }
    }

    @Test fun ignoresSystemProxySelector() = runBlocking {
        val original = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> = error("must not select system proxy")
            override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
        })
        try {
            server.enqueue(MockResponse(body = "direct"))
            assertEquals("direct", read())
        } finally { ProxySelector.setDefault(original) }
    }

    @Test fun serviceUnavailableWithImmediateRetryDoesNotResendMutation() = runBlocking {
        server.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").body("unavailable").build())
        server.enqueue(MockResponse(body = "next request"))
        val status = transport.request("POST", "/service/start", JsonObject(emptyMap()), emptyMap(), true) { code, input ->
            input.readBytes()
            code
        }
        assertEquals(503, status)
        assertEquals(1, server.requestCount)
        assertEquals("next request", read())
    }

    @Test fun queryUsesUrlEncodingWithoutChangingPath() = runBlocking {
        server.enqueue(MockResponse(body = "ok"))
        transport.request("GET", "/info", null, mapOf("value" to "a b,&?#"), false) { _, input -> input.readBytes() }
        val request = recorded()
        assertEquals("/api/v1/info", request.url.encodedPath)
        assertEquals("a b,&?#", request.url.queryParameter("value"))
    }

    @Test fun responseAndImageLimitsAreEnforced() = runBlocking {
        server.enqueue(MockResponse(body = "x".repeat(8 * 1024 * 1024 + 1)))
        assertEquals("api.connection_failed", (runCatching { read() }.exceptionOrNull() as ModuleApiException).resultCode)
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "image/png").body("x".repeat(256 * 1024)).build())
        assertEquals(256 * 1024, transport.image("/android/icons/test").size)
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "image/png").body("x".repeat(256 * 1024 + 1)).build())
        assertEquals("api.connection_failed", (runCatching { transport.image("/android/icons/test") }.exceptionOrNull() as ModuleApiException).resultCode)
    }

    @Test fun downloadOnlyReplacesDestinationAfterCompleteResponse() = runBlocking {
        val parent = File("build/tmp").apply { mkdirs() }.toPath()
        val directory = Files.createTempDirectory(parent, "transport-download-").toFile()
        val destination = File(directory, "report.gz")
        try {
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/gzip").body("archive").build())
            transport.download("/logs/export", emptyMap(), destination)
            assertEquals("archive", destination.readText())
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/gzip")
                .body("oversized").setHeader("Content-Length", "67108865").build())
            assertTrue(runCatching { transport.download("/logs/export", emptyMap(), destination) }.isFailure)
            assertEquals("archive", destination.readText())
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/gzip").body("x".repeat(100))
                .throttleBody(1, 100, TimeUnit.MILLISECONDS).build())
            val downloading = launch(Dispatchers.IO) { transport.download("/logs/export", emptyMap(), destination) }
            withTimeout(3_000) {
                while (directory.listFiles()!!.none { it.extension == "part" && it.length() > 0 }) delay(10)
                assertEquals("archive", destination.readText())
            }
            downloading.cancelAndJoin()
            withTimeout(2_000) {
                while (directory.listFiles()!!.any { it.extension == "part" }) delay(10)
            }
            assertEquals("archive", destination.readText())
            assertNotNull(store.read())
        } finally { destination.delete(); directory.delete() }
    }

    @Test fun sseCancellationDoesNotInterruptPooledShortRequests() = runBlocking {
        server.enqueue(MockResponse(body = "before"))
        assertEquals("before", read())
        val before = recorded()
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
            .body("event: status\ndata: {}\n\n" + ": heartbeat\n\n".repeat(10))
            .throttleBody(24, 100, TimeUnit.MILLISECONDS).build())
        server.enqueue(MockResponse(body = "after"))
        val consumed = CountDownLatch(1)
        val watching = launch(Dispatchers.IO) {
            transport.watch(setOf("status")) {
                assertEquals(ModuleEvent("status", "{}"), it)
                consumed.countDown()
                awaitCancellation()
            }
        }
        assertTrue(consumed.await(3, TimeUnit.SECONDS))
        val events = recorded()
        watching.cancelAndJoin()
        assertEquals("after", read())
        val after = recorded()
        assertEquals("close", events.headers["Connection"])
        assertNotEquals(before.connectionIndex, events.connectionIndex)
        assertEquals(before.connectionIndex, after.connectionIndex)
    }

    @Test fun sseEndOfStreamIsAnExplicitFailure() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(": heartbeat\n\n").build())
        val error = runCatching { transport.watch(setOf("status")) {} }.exceptionOrNull() as ModuleApiException
        assertEquals("api.disconnected", error.resultCode)
    }

    @Test fun limitedStreamBoundsSingleBulkAndSkipReads() {
        val exact = LimitedInputStream(ByteArrayInputStream(ByteArray(4)), 4)
        assertEquals(4, exact.readBytes().size)
        val bulk = LimitedInputStream(ByteArrayInputStream(ByteArray(5)), 4)
        assertThrows(IOException::class.java) { bulk.readBytes() }
        val single = LimitedInputStream(ByteArrayInputStream(ByteArray(5)), 4)
        repeat(4) { assertEquals(0, single.read()) }
        assertThrows(IOException::class.java) { single.read() }
        val skip = LimitedInputStream(ByteArrayInputStream(ByteArray(5)), 4)
        assertThrows(IOException::class.java) { skip.skip(5) }
        assertFalse(exact.markSupported())
        assertThrows(IOException::class.java) { exact.reset() }
    }

    private suspend fun read(): String = transport.request("GET", "/info", null, emptyMap(), false) { _, input ->
        input.readBytes().toString(Charsets.UTF_8)
    }

    private suspend fun readStatus(): Int = transport.request("GET", "/info", null, emptyMap(), false) { status, input ->
        input.readBytes()
        status
    }

    private fun recorded(): RecordedRequest = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))

    private fun failBeforeResponse(failure: () -> IOException?) {
        val field = LocalHttpTransport::class.java.getDeclaredField("httpClient").apply { isAccessible = true }
        val client = field.get(transport) as okhttp3.OkHttpClient
        val failing = client.newBuilder().addNetworkInterceptor { chain ->
            failure()?.let { throw it }
            chain.proceed(chain.request())
        }.build()
        field.set(transport, failing)
    }
}
