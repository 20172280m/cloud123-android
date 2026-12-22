package com.cloud123.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSizeCacheTtlTest {
    @Test fun persistedCacheDoesNotExpireByTime() {
        val savedAt = 10_000L
        assertTrue(isFolderSizeCacheFresh(savedAt, savedAt))
        assertTrue(isFolderSizeCacheFresh(savedAt, savedAt + 30L * 24L * 60L * 60L * 1000L))
        assertTrue(isFolderSizeCacheFresh(0, savedAt))
        assertFalse(isFolderSizeCacheFresh(-1, savedAt))
    }
}
