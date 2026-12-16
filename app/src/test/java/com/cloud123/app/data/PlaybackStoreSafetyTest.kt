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
}
