package com.fanjv.netproxy.feature.catalog.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NodeFileTest {
    @Test fun utf8AndLimits() = runBlocking {
        assertEquals("节点", readNodeFile { "\uFEFF节点".byteInputStream() })
        assertFailsWith<IOException> { readNodeFile { byteArrayOf(-1).inputStream() } }
        assertFailsWith<IOException> { readNodeFile { ByteArray(NODE_FILE_LIMIT + 1).inputStream() } }
        Unit
    }
}
