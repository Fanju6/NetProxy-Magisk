package com.fanjv.netproxy.core.api

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import com.fanjv.netproxy.feature.catalog.data.SubscriptionRepository

class ModuleApiClientTest {
    @Test fun successfulReconnectRestartsActiveEventsWithTheNewConnection() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val next = CompletableDeferred<Unit>()
        val candidate = ModuleConnection("http://127.0.0.1:9092", "test-reconnect")
        var current = ModuleConnection.Default
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val client = ModuleApiClient(object : TestApiTransport() {
            override suspend fun reconnect(candidate: ModuleConnection): ModuleApiResponse {
                current = candidate
                return ModuleApiResponse("api.info", "", JsonObject(emptyMap()))
            }
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = error("Unexpected API call")
            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                if (current == candidate) next.complete(Unit) else first.complete(Unit)
                awaitCancellation()
            }
        }, scope)
        val listening = scope.launch { client.observe(setOf("status")).first() }
        try {
            withTimeout(3_000) {
                first.await()
                client.reconnect(candidate)
                next.await()
            }
        } finally {
            listening.cancelAndJoin()
            scope.cancel()
        }
    }

    @Test fun subscriptionListAndStreamUseTheSameSummaryContract() = runBlocking {
        val content = """[{"id":"sample","name":"Example","type":"subscription","active":true}]"""
        val repository = SubscriptionRepository(ModuleApiClient(object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
                assertEquals("GET", request.method)
                assertEquals("/catalog/groups", request.path)
                return apiSuccess(content)
            }
            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                assertEquals(setOf("subscriptions"), topics)
                consume(ModuleEvent("subscriptions", apiSuccess(content).content))
                awaitCancellation()
            }
        }))
        withTimeout(5_000) { assertEquals(repository.list(), repository.observe().first().getOrThrow()) }
    }

    @Test fun subscriberAfterReconnectNeverReceivesPreviousSnapshot() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var connected = false
        val client = ModuleApiClient(object : TestApiTransport() {
            override suspend fun reconnect(candidate: ModuleConnection): ModuleApiResponse {
                connected = true
                return ModuleApiResponse("api.info", "", JsonObject(emptyMap()))
            }
            override suspend fun respond(request: ApiTestRequest) = error("Unexpected request")
            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                consume(ModuleEvent("status", apiSuccess(if (connected) "2" else "1").content))
                awaitCancellation()
            }
        }, scope)
        suspend fun firstStatus() = client.observe(setOf("status")).first().getOrThrow().getValue("status").decode<Int>()
        try {
            withTimeout(3_000) {
                assertEquals(1, firstStatus())
                client.reconnect(ModuleConnection.Default)
                assertEquals(2, firstStatus())
            }
        } finally { scope.cancel() }
    }

    private val codec = ModuleApiCodec(Json)

    @Test fun responseTypesAndHTTPStatusAreStrict() {
        for (content in listOf("[]", "null", "{}",
            """{"schema":"1","ok":true,"code":"ok","message":""}""",
            """{"schema":{},"ok":true,"code":"ok","message":""}""",
            """{"schema":1,"ok":"true","code":"ok","message":""}""",
            """{"schema":1,"ok":{},"code":"ok","message":""}""",
            """{"schema":1,"ok":true,"code":1,"message":""}""",
            """{"schema":1,"ok":true,"message":""}""")) {
            assertThrows(ModuleApiException::class.java) { codec.decode(200, content) }
        }
        val content = """{"schema":1,"ok":false,"code":"config.conflict","message":"changed","data":{"persisted":true}}"""
        val error = assertThrows(ModuleApiException::class.java) { codec.decode(409, content) }
        assertEquals("config.conflict", error.resultCode)
        assertTrue(error.persisted)
        assertThrows(ModuleApiException::class.java) { codec.decode(503, apiSuccess("{}").content) }
    }

    @Test fun connectionOnlyAllowsPinnedNumericLoopback() {
        val secret = "NETPROXY"
        for (address in listOf("http://127.0.0.1:9090", "http://[::1]:9090")) {
            ModuleConnection(address, secret).validate()
        }
        for (address in listOf("https://127.0.0.1:9090", "http://localhost:9090", "http://192.168.1.1:9090",
            "http://127.0.0.1:9090/", "http://127.0.0.1:9090?secret=x", "http://user@127.0.0.1:9090")) {
            assertThrows(IllegalArgumentException::class.java) { ModuleConnection(address, secret).validate() }
        }
    }

    @Test fun acceptedWriteFinishesButReadCancels() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val completed = CompletableDeferred<Unit>()
        val client = ModuleApiClient(TestApiTransport {
            entered.complete(Unit)
            release.await()
            completed.complete(Unit)
            apiSuccess("{}")
        })
        val write = launch { client.post("/service/stop") }
        entered.await()
        write.cancel()
        release.complete(Unit)
        withTimeout(5_000) { write.join(); completed.await() }
        val readEntered = CompletableDeferred<Unit>()
        val readClient = ModuleApiClient(TestApiTransport { readEntered.complete(Unit); awaitCancellation() })
        val read = launch { readClient.read<com.fanjv.netproxy.core.module.ServiceStatusSnapshot>("/service") }
        readEntered.await()
        withTimeout(5_000) { read.cancelAndJoin() }
    }

    @Test fun consumersShareOneStreamAndLastConsumerClosesIt() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val client = ModuleApiClient(object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest) = apiSuccess("{}")
            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                peak.updateAndGet { maxOf(it, active.incrementAndGet()) }
                try {
                    topics.forEach { consume(ModuleEvent(it, apiSuccess("{}").content)) }
                    awaitCancellation()
                } finally { active.decrementAndGet() }
            }
        })
        val first = async { client.observe(setOf("status")).first().getOrThrow() }
        val second = async { client.observe(setOf("groups")).first().getOrThrow() }
        withTimeout(5_000) {
            assertTrue(first.await().containsKey("status"))
            assertTrue(second.await().containsKey("groups"))
            while (active.get() != 0) delay(10)
        }
        assertEquals(1, peak.get())
    }
}
