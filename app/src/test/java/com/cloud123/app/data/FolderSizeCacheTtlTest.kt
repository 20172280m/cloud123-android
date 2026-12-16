package com.cloud123.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSizeCacheTtlTest {
    @Test fun cacheIsFreshOnlyForOneHour() {
        val savedAt = 10_000L
        assertTrue(isFolderSizeCacheFresh(savedAt, savedAt))
        assertTrue(isFolderSizeCacheFresh(savedAt, savedAt + FolderSizeStore.CACHE_TTL_MILLIS - 1))
        assertFalse(isFolderSizeCacheFresh(savedAt, savedAt + FolderSizeStore.CACHE_TTL_MILLIS))
        assertFalse(isFolderSizeCacheFresh(savedAt, savedAt - 1))
        assertFalse(isFolderSizeCacheFresh(0, savedAt))
    }
}
