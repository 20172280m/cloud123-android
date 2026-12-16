package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteModelsTest {
    private fun favorite(
        id: String,
        name: String,
        isFolder: Boolean = false,
        size: Long = 0,
        note: String = "",
        groupId: String = "",
        favoritedAt: Long = 1000,
        parentId: String = "0",
    ) = FavoriteEntry(id, name, isFolder, size, parentId, note, favoritedAt, groupId)

    private fun group(id: String, name: String, parentId: String = "", createdAt: Long = 0) =
        FavoriteGroup(id, name, parentId, createdAt)

    @Test
    fun nameSortIgnoresCaseAndKeepsFoldersFirst() {
        val items = listOf(
            favorite("1", "Night.at.the.museum.2006", isFolder = true),
            favorite("2", "Night.at.the.Museum.Secret", isFolder = true),
            favorite("3", "a.txt"),
        )

        val ascending = sortFavorites(items, FavoriteSort(FavoriteSortKey.NAME, true))
        assertEquals(listOf("1", "2", "3"), ascending.map { it.fileId })

        val descending = sortFavorites(items, FavoriteSort(FavoriteSortKey.NAME, false))
        assertEquals(listOf("2", "1", "3"), descending.map { it.fileId })
        assertTrue(descending.take(2).all { it.isFolder })
    }

    @Test
    fun timeAndSizeSortToggleDirection() {
        val items = listOf(
            favorite("old-small", "Old", size = 10, favoritedAt = 100),
            favorite("new-big", "New", size = 30, favoritedAt = 300),
            favorite("mid", "Mid", size = 20, favoritedAt = 200),
        )

        assertEquals(
            listOf("new-big", "mid", "old-small"),
            sortFavorites(items, FavoriteSort(FavoriteSortKey.TIME, false)).map { it.fileId },
        )
        assertEquals(
            listOf("new-big", "mid", "old-small"),
            sortFavorites(items, FavoriteSort(FavoriteSortKey.SIZE, false)).map { it.fileId },
        )
        assertEquals(
            listOf("old-small", "mid", "new-big"),
            sortFavorites(items, FavoriteSort(FavoriteSortKey.TIME, true)).map { it.fileId },
        )
    }

    @Test
    fun searchMatchesNameAndNoteIgnoreCase() {
        val item = favorite("1", "Movie", note = "周末重看")
        assertTrue(favoriteMatches(item, "movie"))
        assertTrue(favoriteMatches(item, "周末"))
        assertTrue(favoriteMatches(item, "  "))
        assertTrue(!favoriteMatches(item, "music"))
    }

    @Test
    fun groupScopeIncludesAllDescendants() {
        val groups = listOf(
            group("root", "影视"),
            group("child", "电影", "root"),
            group("grand", "喜剧", "child"),
            group("other", "工作"),
        )

        assertEquals(setOf("root", "child", "grand"), favoriteGroupScope(groups, "root"))
        assertEquals(setOf("child", "grand"), favoriteGroupScope(groups, "child"))
        assertEquals(setOf(""), favoriteGroupScope(groups, ""))
        assertEquals(setOf("missing"), favoriteGroupScope(groups, "missing"))
    }

    @Test
    fun groupTreePromotesOrphansAndBreaksCycles() {
        val groups = listOf(
            group("a", "A", "b", 1),
            group("b", "B", "a", 2),
            group("orphan", "Orphan", "missing", 3),
        )
        val tree = flattenFavoriteGroups(groups)

        assertEquals(3, tree.size)
        assertTrue(tree.all { it.depth == 1 })
        assertEquals(setOf("A", "B", "Orphan"), tree.map { it.group.name }.toSet())
    }

    @Test
    fun groupTreeIsPreOrderWithPathsAndDepth() {
        val groups = listOf(
            group("root", "影视", "", 1),
            group("child", "电影", "root", 2),
            group("grand", "喜剧", "child", 3),
            group("sibling", "纪录", "root", 4),
        )
        val tree = flattenFavoriteGroups(groups)

        assertEquals(listOf("root", "child", "grand", "sibling"), tree.map { it.group.id })
        assertEquals(listOf(1, 2, 3, 2), tree.map { it.depth })
        assertEquals("影视 / 电影 / 喜剧", tree[2].path)
    }

    @Test
    fun statsAndUsageSeparateFoldersFilesAndBytes() {
        val items = listOf(
            favorite("f1", "Folder", isFolder = true, size = 999, groupId = ""),
            favorite("f2", "File", size = 100, groupId = "g1"),
            favorite("f3", "Zero", size = 0, groupId = "g1"),
        )
        val stats = favoriteStats(items, 2)

        assertEquals(3, stats.total)
        assertEquals(1, stats.folderCount)
        assertEquals(2, stats.fileCount)
        assertEquals(100, stats.totalBytes)
        assertEquals(2, stats.groupCount)
        assertEquals(2, favoriteGroupUsage(items, "g1"))
        assertEquals(1, favoriteGroupUsage(items, ""))
    }

    @Test
    fun groupNameValidationRejectsReservedAndDuplicates() {
        assertEquals("请输入分组名称", favoriteGroupNameError("", emptyList()))
        assertEquals("已存在同名分组", favoriteGroupNameError("Movies", listOf("movies")))
        assertTrue(favoriteGroupNameError("全部", emptyList()).contains("固定筛选项"))
        assertEquals("", favoriteGroupNameError("电影", listOf("纪录片")))
        assertEquals("Movies", normalizeFavoriteGroupName("  Movies  "))
        assertEquals("A B", normalizeFavoriteGroupName("A   B"))
    }

    @Test
    fun snapshotFileKeepsIdAndParentForOfflineRender() {
        val item = favorite("42", "Movie.mkv", size = 123, parentId = "7")
        val file = favoriteSnapshotFile(item)

        assertEquals("42", file.id)
        assertEquals("7", file.parentId)
        assertEquals("Movie.mkv", file.name)
        assertEquals(123L, file.size)
    }
}
