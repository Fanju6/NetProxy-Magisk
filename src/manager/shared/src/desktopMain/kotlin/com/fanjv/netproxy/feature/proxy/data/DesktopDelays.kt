package com.fanjv.netproxy.feature.proxy.data

import java.io.ByteArrayOutputStream
import java.util.prefs.Preferences

// 单条偏好最多 8192 个字符，按字节分块以免在多字节节点名中间截断文本。
fun desktopDelays(cache: Preferences) = PolicyDelayStore(
    read = {
        runCatching {
            val data = ByteArrayOutputStream()
            repeat(cache.getInt("count", 0)) {
                data.write(cache.getByteArray(it.toString(), null) ?: return@runCatching null)
            }
            data.toString(Charsets.UTF_8).ifEmpty { null }
        }.getOrNull()
    },
    write = { json ->
        runCatching {
            val data = json.encodeToByteArray()
            val size = Preferences.MAX_VALUE_LENGTH / 4 * 3
            val count = (data.size + size - 1) / size
            val old = cache.getInt("count", 0)
            cache.remove("count")
            repeat(count) { i ->
                cache.putByteArray(i.toString(), data.copyOfRange(i * size, minOf((i + 1) * size, data.size)))
            }
            for (i in count until old) cache.remove(i.toString())
            cache.putInt("count", count)
        }
    },
)
