package com.cloud123.app.ui

import com.cloud123.app.data.LibraryItem
import com.cloud123.app.ui.medialib.ratingSortComparator
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibraryRatingSortTest {
    @Test
    fun sortsRatingsAscendingAndKeepsUnratedItemsLast() {
        val sorted = items().sortedWith(ratingSortComparator(ascending = true))

        assertEquals(listOf("low", "high", "unrated"), sorted.map { it.key })
    }

    @Test
    fun sortsRatingsDescendingAndKeepsUnratedItemsLast() {
        val sorted = items().sortedWith(ratingSortComparator(ascending = false))

        assertEquals(listOf("high", "low", "unrated"), sorted.map { it.key })
    }

    private fun items() = listOf(
        item("unrated", 0.0),
        item("high", 8.5),
        item("low", 3.2),
    )

    private fun item(key: String, rating: Double) = LibraryItem(
        key = key,
        tmdbId = 0,
        mediaType = "movie",
        title = key,
        originalTitle = "",
        year = "",
        posterPath = "",
        backdropPath = "",
        overview = "",
        rating = rating,
        genres = "",
        runtimeMinutes = 0,
        seasonCount = 0,
        collectionName = "",
        folderId = "",
        folderName = "",
        parentId = "",
        isFolder = false,
        files = emptyList(),
        addedAt = 0L,
        updatedAt = 0L,
    )
}