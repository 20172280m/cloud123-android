package com.cloud123.app.ui.files

import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderListingCacheTest {
    private fun file(id: String, isFolder: Boolean = false) = PanFile(
        id, "item-$id", isFolder, 10, 10, 0, 0, false, "0", "", "", "", "", 0, 0, "",
        folderSize = if (isFolder) 42 else null, folderFileCount = if (isFolder) 3 else null,
    )

    private fun key(account: String = "a", folder: String = "0", filter: FileTypeFilter? = null) =
        FolderListingCache.Key(account, folder, SortKey.NAME, true, filter, "")

    @Test fun returnsCachedFolderForOneHourThenExpires() {
        var now = 1_000L
        val cache = FolderListingCache(nowMillis = { now })
        val key = key()
        cache.put(key, FolderListingCache.Snapshot(listOf(file("1")), false, 1))

        assertEquals(listOf("1"), cache.get(key)?.files?.map { it.id })
        now += FolderListingCache.DEFAULT_TTL_MILLIS
        assertNull(cache.get(key))
        assertEquals(0, cache.size())
    }

    @Test fun cacheSeparatesAccountsAndQueryOptions() {
        var now = 10L
        val cache = FolderListingCache(nowMillis = { now })
        cache.put(key(), FolderListingCache.Snapshot(listOf(file("1")), false, 1))
        assertNull(cache.get(key(account = "b")))
        assertNull(cache.get(key(folder = "2")))
        assertNull(cache.get(key(filter = FileTypeFilter.AUDIO)))
        assertEquals(listOf("1"), cache.get(key())?.files?.map { it.id })
        cache.invalidateAccount("a")
        assertNull(cache.get(key()))
    }

    @Test fun stripsFolderSizesBecauseTheyHaveAnIndependentTtl() {
        val cache = FolderListingCache(nowMillis = { 100 })
        cache.put(key(), FolderListingCache.Snapshot(listOf(file("1", isFolder = true)), false, 1))
        val folder = cache.get(key())!!.files.single()
        assertNull(folder.folderSize)
        assertNull(folder.folderFileCount)
    }

    @Test fun lruCapacityIsBounded() {
        val cache = FolderListingCache(nowMillis = { 100 }, maxFolders = 2, maxFiles = 10)
        cache.put(key(folder = "1"), FolderListingCache.Snapshot(listOf(file("1")), false, 1))
        cache.put(key(folder = "2"), FolderListingCache.Snapshot(listOf(file("2")), false, 1))
        cache.get(key(folder = "1")) // make folder 2 least-recently used
        cache.put(key(folder = "3"), FolderListingCache.Snapshot(listOf(file("3")), false, 1))
        assertTrue(cache.get(key(folder = "1")) != null)
        assertNull(cache.get(key(folder = "2")))
    }
}
