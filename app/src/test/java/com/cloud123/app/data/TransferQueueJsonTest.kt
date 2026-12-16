package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class TransferQueueJsonTest {
    private fun reject(raw: String) { try { TransferQueueJson.rows(raw); fail("must reject") } catch (_: Exception) { } }
    @Test fun readsFullQueueAndPreservesOrder() {
        assertTrue(TransferQueueJson.rows("[]").isEmpty())
        assertEquals(listOf(2L,1L),TransferQueueJson.rows("""[{"id":2},{"id":1}]""").map { TransferQueueJson.long(it,"id") })
        val raw=(1..10_000).joinToString(",","[","]") { "{\"id\":$it}" }
        assertEquals(10_000,TransferQueueJson.rows(raw).size)
    }
    @Test fun malformedRowsAndDuplicateIdsRejectEntireQueue() {
        for (raw in listOf("null","{}","[false]","[{}]","[{\"id\":1},{\"id\":1}]","[{\"id\":1.5}]","[{\"id\":\"1\"}]")) reject(raw)
        reject((1..10_001).joinToString(",","[","]") { "{\"id\":$it}" })
    }
}
