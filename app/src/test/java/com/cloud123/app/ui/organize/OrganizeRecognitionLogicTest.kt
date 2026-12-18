package com.cloud123.app.ui.organize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizeRecognitionLogicTest {
    @Test
    fun genericDirectoriesAreNotTitles() {
        assertTrue(isWeakMediaDirectory("动漫"))
        assertTrue(isWeakMediaDirectory("Season 1"))
        assertTrue(isWeakMediaDirectory("电影"))
        assertFalse(isWeakMediaDirectory("葬送的芙莉莲"))
    }

    @Test
    fun animeMarkersAndEpisodeFormatsAreRecognized() {
        assertTrue(looksLikeAnime("【动漫】葬送的芙莉莲 S01E02.mkv"))
        assertEquals(1 to 2, parseEpisode("Show S01E02.mkv", 1))
        assertEquals(2 to 3, parseEpisode("Show 2x03.mkv", 1))
        assertEquals(1 to 12, parseEpisode("Show EP12.mkv", 1))
        assertEquals(3, parseEpisodeSpan("Show S01E02-E04.mkv"))
        assertEquals("Show", parseMediaName("Show EP12 1080p.mkv").first)
        assertEquals("Show", parseMediaName("Show 2x03 WEB-DL.mkv").first)
    }

    @Test
    fun queryVariantsRemoveTechnicalSuffixesAndSeparateLanguages() {
        val queries = buildSearchQueries("葬送的芙莉莲 Sousou no Frieren 1080p WEB-DL")
        assertTrue(queries.contains("葬送的芙莉莲 Sousou no Frieren"))
        assertTrue(queries.contains("葬送的芙莉莲"))
        assertTrue(queries.contains("Sousou no Frieren"))
    }

    @Test
    fun typeAndYearMismatchReduceScore() {
        val exact = similarity("The Movie", "The Movie", "", "2020", "2020", "movie", "movie")
        val wrongType = similarity("The Movie", "The Movie", "", "2020", "2020", "tv", "movie")
        val wrongYear = similarity("The Movie", "The Movie", "", "2020", "2022", "movie", "movie")
        assertEquals(1.0, exact, 0.001)
        assertTrue(wrongType < 0.6)
        assertTrue(wrongYear < exact)
    }
}
