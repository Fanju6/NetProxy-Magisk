package com.fanjv.netproxy.feature.apps.data

import androidx.collection.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.fanjv.netproxy.core.api.withModuleLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal expect fun decodeAppIcon(bytes: ByteArray): ImageBitmap?

object AppIconCache {
    private val slots = Semaphore(4)
    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height * 4 + 1023) / 1024).coerceAtLeast(1).toInt()
    }
    private var cacheRevision by mutableLongStateOf(0L)
    private var cacheGeneration by mutableLongStateOf(0L)
    val revision: Long get() = cacheRevision
    val generation: Long get() = cacheGeneration

    fun cachedIcon(key: String): ImageBitmap? = withModuleLock(cache) { cache[key] }

    suspend fun loadMissing(keys: Collection<String>, repository: AppPackageRepository) {
        val expectedGeneration = generation
        coroutineScope {
            keys.distinct().filter { it.isNotEmpty() && cachedIcon(it) == null }.map { key ->
                async {
                    slots.withPermit {
                        if (generation != expectedGeneration || cachedIcon(key) != null) return@withPermit
                        try {
                            val bytes = repository.icon(key)
                            val image = withContext(Dispatchers.Default) { decodeAppIcon(bytes) } ?: return@withPermit
                            currentCoroutineContext().ensureActive()
                            withModuleLock(cache) {
                                if (generation == expectedGeneration) {
                                    cache.put(key, image)
                                    cacheRevision++
                                }
                            }
                        } catch (error: CancellationException) { throw error }
                        catch (_: Exception) { }
                    }
                }
            }.awaitAll()
        }
    }

    fun clear() = withModuleLock(cache) {
        cacheGeneration++
        cacheRevision++
        cache.evictAll()
    }
}
