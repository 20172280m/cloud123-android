package com.cloud123.app.ui.player

import org.junit.Assert.*
import org.junit.Test

class SeekPreviewTest {
    @Test fun usesActualClampedMovement() {
        assertEquals("+4s", seekPreview(162000, 166000, 5488000).detail)
        assertEquals("02:46", seekPreview(162000, 166000, 5488000).text)
        assertEquals("−2s", seekPreview(2000, -8000, 12000).detail)
        assertEquals("+1s", seekPreview(11000, 19000, 12000).detail)
        assertEquals("", seekPreview(12000, 19000, 12000).detail)
        assertEquals("1:05:00", seekPreview(0, 3900000, 0).text)
    }
}
