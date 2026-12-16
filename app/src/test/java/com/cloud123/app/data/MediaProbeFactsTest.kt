package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class MediaProbeFactsTest {
    @Test fun shorterLaterTrackCannotReduceDuration() {
        assertEquals(120_000L, MediaProbeFacts.durationMs(MediaProbeFacts.durationMs(0, 120_000_000), 90_000_000))
        assertEquals(180_000L, MediaProbeFacts.durationMs(120_000, 180_000_000))
        assertEquals(120_000L, MediaProbeFacts.durationMs(120_000, -1))
        assertEquals(Long.MAX_VALUE / 1000, MediaProbeFacts.durationMs(0, Long.MAX_VALUE))
    }
    @Test fun acceptsOnlyBoundedPrefixRanges() {
        MediaProbeFacts.validatePrefixRange("bytes 0-9/10", 10)
        for (range in listOf("bytes 1-9/10", "bytes 0-10/11", "bytes 0-9/9", "bytes 0-9/*", "bytes 0-9223372036854775808/10")) {
            try { MediaProbeFacts.validatePrefixRange(range, 10); fail("reject") }
            catch (_: Exception) { }
        }
    }
}
