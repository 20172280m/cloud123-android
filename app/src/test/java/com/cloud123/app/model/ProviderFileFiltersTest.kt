package com.cloud123.app.model

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.baidu.BaiduFileBackend
import com.cloud123.app.data.guangya.GuangyaFileBackend
import com.cloud123.app.data.pan115.Pan115Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderFileFiltersTest {
    private fun fakeFile(name: String, folder: Boolean = false) = PanFile(
        id = "1",
        name = name,
        isFolder = folder,
        size = 1024L,
        downloadSize = 1024L,
        modifiedAt = 0L,
        createdAt = 0L,
        isSystem = false,
        parentId = "0",
        etag = "",
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    @Test
    fun cloud123ExposesAll15CategoriesAndCompactHomePrimaryList() {
        val all = ProviderFileFilters.categoriesFor(CloudProvider.CLOUD123)
        val home = ProviderFileFilters.homeCategoriesFor(CloudProvider.CLOUD123)

        assertEquals(15, all.size)
        assertEquals(all.size, all.map { it.filter }.distinct().size)
        assertEquals(7, home.size)
        assertEquals(
            listOf(
                FileTypeFilter.IMAGE,
                FileTypeFilter.VIDEO,
                FileTypeFilter.AUDIO,
                FileTypeFilter.DOCUMENT,
                FileTypeFilter.FOLDER,
                FileTypeFilter.ARCHIVE,
                FileTypeFilter.TORRENT,
            ),
            home.map { it.filter },
        )
        assertTrue(ProviderFileFilters.hasMoreHomeCategories(CloudProvider.CLOUD123))
        assertTrue(ProviderFileFilters.supportsFileTypeFilter(CloudProvider.CLOUD123))
        assertEquals(all, ProviderFileFilters.fileMenuOptionsFor(CloudProvider.CLOUD123))
        assertEquals("程序", ProviderFileFilters.labelFor(CloudProvider.CLOUD123, FileTypeFilter.APPLICATION))
        assertFalse(ProviderFileFilters.supports(CloudProvider.CLOUD123, FileTypeFilter.BOOK))
        assertFalse(ProviderFileFilters.supports(CloudProvider.CLOUD123, FileTypeFilter.STARRED))
    }

    @Test
    fun pan115MatchesPan115CategoryEntriesAndAddsStarredInFileMenu() {
        val categories = ProviderFileFilters.categoriesFor(CloudProvider.PAN115)
        val menu = ProviderFileFilters.fileMenuOptionsFor(CloudProvider.PAN115)

        assertEquals(Pan115Category.entries.map { it.filter }, categories.map { it.filter })
        assertEquals(Pan115Category.entries.map { it.title }, categories.map { it.label })
        assertEquals(8, categories.size)
        assertEquals(9, menu.size)
        assertEquals(FileTypeFilter.STARRED, menu.last().filter)
        assertEquals("星标文件", menu.last().label)
        assertFalse(ProviderFileFilters.hasMoreHomeCategories(CloudProvider.PAN115))
        assertEquals("软件", ProviderFileFilters.labelFor(CloudProvider.PAN115, FileTypeFilter.APPLICATION))
        assertTrue(ProviderFileFilters.supports(CloudProvider.PAN115, FileTypeFilter.STARRED))
        assertFalse(ProviderFileFilters.supports(CloudProvider.PAN115, FileTypeFilter.TORRENT))
    }

    @Test
    fun baiduAndGuangyaMatchServerCapabilitiesExactly() {
        val baidu = ProviderFileFilters.categoriesFor(CloudProvider.BAIDU)
        assertEquals(
            listOf(
                FileTypeFilter.IMAGE,
                FileTypeFilter.VIDEO,
                FileTypeFilter.AUDIO,
                FileTypeFilter.DOCUMENT,
                FileTypeFilter.APPLICATION,
                FileTypeFilter.TORRENT,
                FileTypeFilter.OTHER,
            ),
            baidu.map { it.filter },
        )
        assertEquals(baidu, ProviderFileFilters.homeCategoriesFor(CloudProvider.BAIDU))
        assertFalse(ProviderFileFilters.hasMoreHomeCategories(CloudProvider.BAIDU))
        assertEquals("应用", ProviderFileFilters.labelFor(CloudProvider.BAIDU, FileTypeFilter.APPLICATION))
        assertFalse(ProviderFileFilters.supports(CloudProvider.BAIDU, FileTypeFilter.ARCHIVE))

        val guangya = ProviderFileFilters.categoriesFor(CloudProvider.GUANGYA)
        assertEquals(
            listOf(
                FileTypeFilter.IMAGE,
                FileTypeFilter.VIDEO,
                FileTypeFilter.AUDIO,
                FileTypeFilter.DOCUMENT,
            ),
            guangya.map { it.filter },
        )
        assertEquals(guangya, ProviderFileFilters.homeCategoriesFor(CloudProvider.GUANGYA))
        assertFalse(ProviderFileFilters.hasMoreHomeCategories(CloudProvider.GUANGYA))
        assertTrue(ProviderFileFilters.supportsFileTypeFilter(CloudProvider.GUANGYA))
        assertFalse(ProviderFileFilters.supports(CloudProvider.GUANGYA, FileTypeFilter.OTHER))
    }

    @Test
    fun quarkAndPikpakExposeNoFileTypeFilters() {
        listOf(CloudProvider.QUARK, CloudProvider.PIKPAK).forEach { provider ->
            assertTrue(ProviderFileFilters.categoriesFor(provider).isEmpty())
            assertTrue(ProviderFileFilters.fileMenuOptionsFor(provider).isEmpty())
            assertTrue(ProviderFileFilters.homeCategoriesFor(provider).isEmpty())
            assertFalse(ProviderFileFilters.hasMoreHomeCategories(provider))
            assertFalse(ProviderFileFilters.supportsFileTypeFilter(provider))
            FileTypeFilter.entries.forEach { filter ->
                assertFalse(ProviderFileFilters.supports(provider, filter))
            }
        }
    }

    @Test
    fun baiduOtherFilterExcludesKnownBaiduCategoriesAndFolders() {
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("photo.jpg"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("movie.mkv"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("song.flac"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("report.pdf"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("installer.apk"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("ubuntu.torrent"), FileTypeFilter.OTHER))
        assertFalse(BaiduFileBackend.matchesBaiduFilter(fakeFile("docs", folder = true), FileTypeFilter.OTHER))

        assertTrue(BaiduFileBackend.matchesBaiduFilter(fakeFile("backup.zip"), FileTypeFilter.OTHER))
        assertTrue(BaiduFileBackend.matchesBaiduFilter(fakeFile("firmware.bin"), FileTypeFilter.OTHER))
    }

    @Test
    fun guangyaLocalFilterMatchesFourPrimaryCategoriesDuringKeywordSearch() {
        assertTrue(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("cover.png"), FileTypeFilter.IMAGE))
        assertFalse(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("movie.mp4"), FileTypeFilter.IMAGE))
        assertTrue(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("movie.mp4"), FileTypeFilter.VIDEO))
        assertTrue(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("track.mp3"), FileTypeFilter.AUDIO))
        assertTrue(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("notes.pdf"), FileTypeFilter.DOCUMENT))
        assertFalse(GuangyaFileBackend.matchesGuangyaFilter(fakeFile("folder", folder = true), FileTypeFilter.DOCUMENT))
    }
}
