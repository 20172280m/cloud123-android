package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStoreSafetyTest {
    @Test
    fun malformedJsonIsPreservedAndNotWritable() {
        val raw = "[{\"etag\":\"older-record\"}, broken]"
        val decoded = decodePlaybackHistory(raw)

        assertTrue(decoded.records.isEmpty())
        assertEquals(raw, decoded.corruptRaw)
        assertFalse(decoded.writable)
    }

    @Test
    fun validJsonRemainsWritable() {
        val decoded = decodePlaybackHistory("[{\"etag\":\"file-etag\",\"positionMs\":123}]")

        assertTrue(decoded.writable)
        assertEquals(null, decoded.corruptRaw)
        assertEquals(1, decoded.records.size)
        assertEquals(123L, decoded.records.single().positionMs)
    }

    @Test
    fun duplicateEtagsDeduplicateKeepingLatestUpdatedAt() {
        val raw = """
            [
              {"etag":"dup","fileId":"old","positionMs":10,"updatedAt":100},
              {"etag":"other","fileId":"mid","positionMs":20,"updatedAt":150},
              {"etag":"dup","fileId":"newest","positionMs":30,"updatedAt":300},
              {"etag":"dup","fileId":"stale","positionMs":40,"updatedAt":200}
            ]
        """.trimIndent()
        val decoded = decodePlaybackHistory(raw)

        assertTrue(decoded.writable)
        assertEquals(2, decoded.records.size)
        val dup = decoded.records.first { it.etag == "dup" }
        assertEquals("newest", dup.fileId)
        assertEquals(30L, dup.positionMs)
        assertEquals(300L, dup.updatedAt)
    }
}
