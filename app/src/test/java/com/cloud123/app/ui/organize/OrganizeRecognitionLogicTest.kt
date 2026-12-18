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
    fun bareEpisodeNumbersAreRecognizedWithoutTreatingYearsAsEpisodes() {
        assertEquals(1 to 1, parseEpisode("01.mkv", 1))
        assertEquals(1 to 1, parseEpisode("[01].mkv", 1))
        assertEquals(1 to 1, parseEpisode("Title - 01 [1080p].mkv", 1))
        assertEquals(1 to 1, parseEpisode("Title - 01 WEB-DL 1080p.mkv", 1))
        assertEquals(1 to 1, parseOrganizeEpisodeMarker("01.mkv", 1, emptyList())?.let { it.season to it.episode })
        assertEquals(null, parseEpisode("1917.mkv", 1))
        assertEquals(null, parseBareEpisodeNumber("1917.mkv"))
        assertEquals("Title", parseMediaName("Title - 01 [1080p].mkv").first)
        assertEquals("", parseMediaName("[01].mkv").first)
        assertEquals("", parseMediaName("01.mkv").first)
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

    @Test
    fun specialEpisodeMarkersAlwaysUseTmdbSpecialSeason() {
        val kinds = com.cloud123.app.core.OrganizePrefs.DEFAULT_SPECIAL_KINDS
        assertEquals(0, parseOrganizeEpisodeMarker("Show S01E02 OVA.mkv", 1, kinds)?.season)
        assertEquals(2, parseOrganizeEpisodeMarker("Show SP02.mkv", 1, kinds)?.episode)
        assertEquals(0, parseOrganizeEpisodeMarker("Show NCOP.mkv", 1, kinds)?.season)
        assertEquals(0, parseOrganizeEpisodeMarker("Show Trailer.mkv", 1, kinds)?.season)
        assertEquals(1 to 2, parseEpisodeMarkerCoordinates("Show S01E02.mkv", 1, kinds))
    }

    private fun parseEpisodeMarkerCoordinates(name: String, season: Int, kinds: List<String>): Pair<Int, Int>? =
        parseOrganizeEpisodeMarker(name, season, kinds)?.let { it.season to it.episode }
}
