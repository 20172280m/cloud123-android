package com.cloud123.app.ui.components

import com.cloud123.app.model.PanFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FileThumbnailCacheKeyTest {
    private val file = PanFile(
        id = "101", name = "photo.jpg", isFolder = false, size = 100, downloadSize = 100,
        modifiedAt = 10, createdAt = 5, isSystem = false, parentId = "0", etag = "etag-a",
        s3KeyFlag = "", downloadUrl = "https://cdn.example/reused-url", thumbnail = "https://cdn.example/thumb",
        directLink = 0, liveSize = 0, liveLink = "",
    )

    @Test fun cacheIdentityIsStableForTheSameVersion() {
        assertEquals(fileImageCacheKey(file, 96), fileImageCacheKey(file, 96))
    }

    @Test fun changedFileVersionAccountOrSizeCannotReuseTheOldThumbnail() {
        val key = fileImageCacheKey(file, 96, account = "account-a")
        assertNotEquals(key, fileImageCacheKey(file.copy(etag = "etag-b"), 96, account = "account-a"))
        assertNotEquals(key, fileImageCacheKey(file.copy(size = 101), 96, account = "account-a"))
        assertNotEquals(key, fileImageCacheKey(file.copy(modifiedAt = 11), 96, account = "account-a"))
        assertNotEquals(key, fileImageCacheKey(file.copy(id = "202"), 96, account = "account-a"))
        assertNotEquals(key, fileImageCacheKey(file, 192, account = "account-a"))
        assertNotEquals(key, fileImageCacheKey(file, 96, account = "account-b"))
    }
}
