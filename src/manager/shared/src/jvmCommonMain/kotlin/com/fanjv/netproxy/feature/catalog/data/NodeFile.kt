package com.fanjv.netproxy.feature.catalog.data

import com.fanjv.netproxy.core.api.LimitedInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader

suspend fun readNodeFile(open: () -> InputStream?): String = withContext(Dispatchers.IO) {
    val input = LimitedInputStream(requireNotNull(open()), NODE_FILE_LIMIT)
    InputStreamReader(input, Charsets.UTF_8.newDecoder()).use { reader ->
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        buildString {
            while (true) {
                ensureActive()
                val count = reader.read(buffer)
                if (count < 0) break
                append(buffer, 0, count)
            }
        }.removePrefix("\uFEFF")
    }
}
