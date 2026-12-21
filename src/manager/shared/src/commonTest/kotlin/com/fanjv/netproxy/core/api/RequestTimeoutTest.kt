package com.fanjv.netproxy.core.api

import kotlin.test.Test
import kotlin.test.assertEquals

class RequestTimeoutTest {
    @Test fun bulkAndSingleSubscriptionUpdatesCanFinishBeforeClientTimeout() {
        for (path in listOf("/catalog/update", "/catalog/groups/1/update")) {
            assertEquals(615_000, moduleRequestTimeout(path, mutation = true))
        }
        assertEquals(30_000, moduleRequestTimeout("/catalog/groups/1/progress", mutation = false))
    }
}
