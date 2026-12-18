package com.cloud123.app.ui.organize

import com.cloud123.app.data.TmdbApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizeTmdbMatchingIntegrationTest {
    private class FakeLookup(
        private val results: Map<String, List<TmdbApi.Match>>,
        private val detailsById: Map<Int, TmdbApi.Details>,
    ) : OrganizeTmdbLookup {
        val requestedTypes = mutableListOf<String>()

        override suspend fun search(
            query: String,
            year: String?,
            mediaType: String,
            language: String,
        ): List<TmdbApi.Match> {
            requestedTypes += mediaType
            return results[mediaType].orEmpty()
        }

        override suspend fun details(id: Int, mediaType: String): TmdbApi.Details = detailsById.getValue(id)
    }

    private fun match(id: Int, title: String, type: String, year: String) = TmdbApi.Match(
        id = id,
        title = title,
        originalTitle = title,
        year = year,
        mediaType = type,
        popularity = 10.0,
    )

    private fun details(id: Int, title: String, type: String, year: String) = TmdbApi.Details(
        id = id,
        title = title,
        originalTitle = title,
        year = year,
        mediaType = type,
        posterPath = "",
        backdropPath = "",
        overview = "",
        rating = 0.0,
        genres = "",
        runtimeMinutes = 0,
        seasonCount = 0,
        collectionName = "",
    )

    @Test
    fun movieClassificationQueriesAndSelectsMovieWhenTitleAlsoExistsAsTv() = runBlocking {
        val lookup = FakeLookup(
            results = mapOf(
                "movie" to listOf(
                    match(1, "Shared Title", "movie", "2022"),
                    // A malformed or unexpectedly mixed search response must not override the requested type.
                    match(2, "Shared Title", "tv", "2022"),
                ),
            ),
            detailsById = mapOf(1 to details(1, "Shared Title", "movie", "2022")),
        )

        val found = matchTmdb(
            apiKey = "test",
            query = "Shared Title",
            year = "2022",
            expectedType = "movie",
            lookup = lookup,
        )

        assertEquals(listOf("movie"), lookup.requestedTypes.distinct())
        assertEquals("movie", found?.mediaType)
        assertTrue(found?.automaticSelectionAllowed == true)
    }

    @Test
    fun unknownTypeSearchesBothKindsAndNeverAutomaticallySelects() = runBlocking {
        val lookup = FakeLookup(
            results = mapOf(
                "tv" to listOf(match(1, "Shared Title", "tv", "2022")),
                "movie" to listOf(match(2, "Shared Title", "movie", "2022")),
            ),
            detailsById = mapOf(
                1 to details(1, "Shared Title", "tv", "2022"),
                2 to details(2, "Shared Title", "movie", "2022"),
            ),
        )

        val found = matchTmdb(
            apiKey = "test",
            query = "Shared Title",
            year = "2022",
            allowUnknown = true,
            lookup = lookup,
        )

        assertEquals(setOf("tv", "movie"), lookup.requestedTypes.toSet())
        assertFalse(found?.automaticSelectionAllowed == true)
    }

    @Test
    fun detailsYearIsUsedForFinalAutomaticSelection() = runBlocking {
        val lookup = FakeLookup(
            results = mapOf("movie" to listOf(match(1, "Shared Title", "movie", "2021"))),
            detailsById = mapOf(1 to details(1, "Shared Title", "movie", "2022")),
        )

        val found = matchTmdb(
            apiKey = "test",
            query = "Shared Title",
            year = "2022",
            expectedType = "movie",
            lookup = lookup,
        )

        assertEquals("2022", found?.year)
        assertTrue(found?.automaticSelectionAllowed == true)
    }
}
