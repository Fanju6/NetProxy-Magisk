package com.fanjv.netproxy.core.api

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ModuleConnectionTest {
    private val connection = ModuleConnection("http://127.0.0.1:9090", "a".repeat(64))

    @Test fun readsAndValidatesDiskOnlyOnce() {
        val reads = AtomicInteger()
        val store = ConnectionStore({ reads.incrementAndGet(); Json.encodeToString(connection) }, {})
        val first = store.read()
        repeat(100) { assertSame(first, store.read()) }
        assertEquals(1, reads.get())
    }

    @Test fun cachesMissingCredentials() {
        val reads = AtomicInteger()
        val store = ConnectionStore({ reads.incrementAndGet(); null }, {})
        repeat(10) { assertNull(store.read()) }
        assertEquals(1, reads.get())
    }

    @Test fun writeImmediatelyPublishesNewCredentials() {
        var persisted = ""
        var reads = 0
        val store = ConnectionStore({ reads++; null }, { persisted = it })
        store.write(connection)
        assertEquals(connection, store.read())
        assertEquals(connection, Json.decodeFromString<ModuleConnection>(persisted))
        assertEquals(0, reads)
    }

    @Test fun corruptSavedCredentialsDoNotBlockSavingAConfirmedConnection() {
        val store = ConnectionStore({ "{broken" }, {})
        assertNull(store.read())
        store.write(connection)
        assertEquals(connection, store.read())
    }

    @Test fun failedPersistenceKeepsLastConfirmedCache() {
        val store = ConnectionStore({ Json.encodeToString(connection) }, { throw IOException("test failure") })
        val old = store.read()
        assertThrows(IOException::class.java) { store.write(connection.copy(secret = "c".repeat(64))) }
        assertSame(old, store.read())
    }

    @Test fun parallelFirstReadsShareOneSnapshot() {
        val reads = AtomicInteger()
        val store = ConnectionStore({ reads.incrementAndGet(); Json.encodeToString(connection) }, {})
        val executor = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            val tasks = (1..8).map { executor.submit<ModuleConnection?> { start.await(); store.read() } }
            start.countDown()
            val snapshots = tasks.map { it.get(3, TimeUnit.SECONDS) }
            snapshots.forEach { assertSame(snapshots.first(), it) }
            assertEquals(1, reads.get())
        } finally { executor.shutdownNow() }
    }

    @Test fun rejectsMalformedSecretsAndNonLoopbackAddresses() {
        listOf("https://127.0.0.1:9090", "http://localhost:9090", "http://192.0.2.1:9090",
            "http://127.0.0.1:9090/", "http://user@127.0.0.1:9090", "http://127.0.0.1:9090?secret=x").forEach {
            assertThrows(IllegalArgumentException::class.java) { connection.copy(address = it).validate() }
        }
        connection.copy(secret = "").validate()
        assertThrows(ModuleApiException::class.java) { connection.copy(secret = "bad").validate() }
        assertThrows(ModuleApiException::class.java) { connection.copy(secret = "invalid").validate() }
        assertEquals(connection.copy(address = "http://[::1]:9090"), connection.copy(address = "http://[::1]:9090").validate())
    }
}
