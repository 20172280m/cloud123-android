package com.cloud123.app.ui.storage

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.*
import org.junit.Assert.*
import org.junit.Test

class RecentCoverTest {
    private val file = PanFile("20", "demo.mp4", false, 90, 90, 34, 30, false, "4", "etag", "privateKey",
        "https://example.org/temporary", "https://example.org/preview", 0, 0, "")

    @Test fun recentReopenMovesToFrontAndLimitsToTwenty() {
        val items = (1..24).fold(emptyList<OpenedFile>()) { list, i ->
            mergeRecentFile(list, OpenedFile(file.copy(id = i.toString()), i.toLong(), "cloud123", "acc-a"))
        }
        val newer = mergeRecentFile(items, OpenedFile(file, 123L, "cloud123", "acc-a"))
        assertEquals(20, newer.size)
        assertEquals(20, newer.distinctBy { it.key }.size)
        assertEquals("20", newer.first().file.id)
        assertEquals(123L, newer.first().opened)
    }

    @Test fun recentKeepsSameFileIdAcrossDifferentProviders() {
        val from123 = OpenedFile(file, 100L, CloudProvider.CLOUD123.id, "ns-123")
        val from115 = OpenedFile(file.copy(name = "other.mp4"), 200L, CloudProvider.PAN115.id, "ns-115")
        val merged = mergeRecentFile(listOf(from123), from115)
        assertEquals(2, merged.size)
        assertEquals(CloudProvider.PAN115, merged.first().provider)
        assertEquals(CloudProvider.CLOUD123, merged.last().provider)
        assertEquals("ns-115", merged.first().owner)
        assertEquals("ns-123", merged.last().owner)
    }

    @Test fun persistedRowsExcludeTransientLinksAndRecoverFromBadInput() {
        val raw = encodeRecentFiles(listOf(OpenedFile(file, 123L, CloudProvider.QUARK.id, "ns-q")))
        assertFalse(raw.contains("privateKey"))
        assertFalse(raw.contains("example.org"))
        val item = decodeRecentFiles(raw).single()
        assertTrue(matchesHistoryFile(file, item.file))
        assertEquals(123L, item.opened)
        assertEquals(CloudProvider.QUARK, item.provider)
        assertEquals("ns-q", item.owner)
        val legacy = decodeRecentFiles("""[{"id":"20","name":"demo.mp4","size":90,"parent":"4","etag":"etag","time":55,"modified":34}]""").single()
        assertNull(legacy.provider)
        assertEquals("", legacy.owner)
        assertTrue(decodeRecentFiles("broken").isEmpty())
    }

    @Test fun coverIdentityRequiresSameAccountAndSameFileVersion() {
        assertNotEquals(previewKey("one",file), previewKey("two",file))
        assertEquals(previewKey("one",file), previewKey("one",file.copy(thumbnail="",downloadUrl="")))
        assertFalse(matchesHistoryFile(file, file.copy(size=91)))
        assertFalse(matchesHistoryFile(file, file.copy(etag="new")))
        assertFalse(matchesHistoryFile(file, file.copy(trashed=true)))
        assertFalse(matchesHistoryFile(file, file.copy(isFolder=true)))
        assertTrue(matchesHistoryFile(file.copy(etag=file.id), file))
    }

    @Test fun coverKeysShareSignedUrlsButKeepAccountsVersionsAndSourcesSeparate() {
        fun keys(item: PanFile = file, owner: String = "owner", provider: CloudProvider = CloudProvider.PAN115, legacy: Boolean = false) =
            HistoryCoverKeys(provider, previewKey(owner, item), legacy)
        val original = keys()
        val refreshed = keys(file.copy(thumbnail = "https://example.org/new", downloadUrl = "", modifiedAt = 999))
        assertEquals(original.thumbnail, refreshed.thumbnail)
        assertNotEquals(original.frame, original.thumbnail)
        assertNotEquals(original.poster, original.thumbnail)
        assertNotEquals(original.frame, keys(legacy = true).frame)
        assertNotEquals(original.frame, keys(provider = CloudProvider.QUARK).frame)
        assertNotEquals(original.thumbnail, keys(owner = "another").thumbnail)
        assertNotEquals(original.thumbnail, keys(file.copy(etag = "new")).thumbnail)
        assertNotEquals(original.thumbnail, keys(file.copy(size = 100)).thumbnail)
    }

    @Test fun memoryHitPrefersPlaybackFrameAndDoesNotReuseUnauthorizedCloudThumbnails() {
        val keys = HistoryCoverKeys(CloudProvider.QUARK, "preview", false)
        val cache = mutableMapOf(keys.thumbnail to "cloud", keys.poster to "poster")
        assertEquals("cloud", keys.lookup(authorized = true, cache::get))
        assertEquals("poster", keys.lookup(authorized = false, cache::get))
        cache.remove(keys.poster)
        assertNull(keys.lookup(authorized = false, cache::get))
        cache[keys.frame] = "frame"
        assertEquals("frame", keys.lookup(authorized = true, cache::get))
        cache.clear()
        assertNull(keys.lookup(authorized = true, cache::get))
    }

    @Test fun previewSkipsSolidBlackAndNeverSeeksBeyondShortClips() {
        assertFalse(hasColorRange(IntArray(50)))
        assertFalse(hasColorRange(intArrayOf(0,1,2,3)))
        assertTrue(hasColorRange(intArrayOf(0,0xffffff)))
        assertEquals(2400L, previewPositions(800000).first())
        assertTrue(previewPositions(50).all { it in 0L until 50L })
    }

    @Test fun legacyRecentRowFindsCachedFrameAcrossReadyAccounts() {
        val dir = kotlin.io.path.createTempDirectory("yunhe-frames").toFile()
        try {
            val saved = java.io.File(dir, "v2-${previewKey("account-123", file)}.jpg")
            saved.writeBytes(byteArrayOf(1, 2, 3))
            val hit = findExistingFrameFile(dir, file, listOf("account-quark", "account-123"))
            assertEquals(saved.absolutePath, hit?.absolutePath)
            assertNull(findExistingFrameFile(dir, file, listOf("account-quark")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun coverStageFallbackContinuesLocalLibraryWhenBackgroundUnauthorized() {
        assertTrue(canAdvanceHistoryStage(0, authorized = false))
        assertTrue(canAdvanceHistoryStage(1, authorized = false))
        assertFalse(canAdvanceHistoryStage(2, authorized = false))
        assertTrue(canAdvanceHistoryStage(2, authorized = true))
        assertTrue(canAdvanceHistoryStage(3, authorized = true))
        assertFalse(canAdvanceHistoryStage(3, authorized = false))
    }
}
