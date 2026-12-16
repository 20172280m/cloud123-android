package com.cloud123.app.ui

import com.cloud123.app.data.LibraryFile
import com.cloud123.app.ui.medialib.groupLibraryFilesBySeason
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibrarySeasonGroupingTest {
    private fun file(id: String, season: Int, episode: Int, name: String) =
        LibraryFile(id, name, "etag-$id", "folder", 1L, season, episode)

    @Test
    fun groupsAndSortsSeasonZeroAndRegularEpisodes() {
        val groups = groupLibraryFilesBySeason(
            listOf(
                file("s1e10", 1, 10, "episode 10.mkv"),
                file("s0e2", 0, 2, "special 2.mkv"),
                file("s1e2", 1, 2, "episode 2.mkv"),
                file("s0e1", 0, 1, "special 1.mkv"),
            ),
        )
        assertEquals(listOf(0, 1), groups.map { it.season })
        assertEquals(listOf("s0e1", "s0e2"), groups[0].files.map { it.id })
        assertEquals(listOf("s1e2", "s1e10"), groups[1].files.map { it.id })
    }

    @Test
    fun normalizesNegativeSeasonToSpecials() {
        val groups = groupLibraryFilesBySeason(listOf(file("special", -1, 1, "special.mkv")))
        assertEquals(0, groups.single().season)
    }
}
