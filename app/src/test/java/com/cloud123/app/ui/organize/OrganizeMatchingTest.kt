package com.cloud123.app.ui.organize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizeMatchingTest {
    @Test
    fun alternativeTitleCanWinCandidateScoring() {
        val score = scoreOrganizeCandidate(
            query = "Sousou no Frieren",
            queryYear = "2023",
            resultYear = "2023",
            requestedType = "tv",
            resultType = "tv",
            titles = listOf("Frieren Beyond Journey's End", "葬送的芙莉莲", "Sousou no Frieren"),
        )

        assertEquals(1.0, score, 0.001)
    }

    @Test
    fun missingTargetSeasonLowersConfidenceBelowAutomaticSelectionThreshold() {
        val penalized = penalizeMissingTargetSeasons(
            score = 0.98,
            targetSeasons = setOf(1, 2),
            availableSeasons = setOf(1),
        )

        assertTrue(penalized < 0.72)
    }

    @Test
    fun specialsDoNotRequireRegularSeasonMetadata() {
        assertEquals(0.95, penalizeMissingTargetSeasons(0.95, setOf(0), setOf(1, 2)), 0.001)
    }
}

class OrganizeGroupingTest {
    private data class File(val parent: String, val id: String, val title: String, val year: String)

    @Test
    fun groupsSameTitleAndYearButSeparatesSequelsAndParents() {
        val files = listOf(
            File("folder-a", "1", "Series Name", "2020"),
            File("folder-a", "2", "series-name", "2020"),
            File("folder-a", "3", "Series Name", "2022"),
            File("folder-b", "4", "Series Name", "2020"),
        )

        val groups = groupOrganizeMediaFiles(files, File::parent, File::id, File::title, File::year)

        assertEquals(3, groups.size)
        assertEquals(setOf("1", "2"), groups.first { it.size == 2 }.map { it.id }.toSet())
    }

    @Test
    fun weakDirectoryNamesRemainSeparateFiles() {
        val files = listOf(
            File("folder-a", "1", "Season 1", ""),
            File("folder-a", "2", "Season 1", ""),
        )

        assertEquals(2, groupOrganizeMediaFiles(files, File::parent, File::id, File::title, File::year).size)
    }

    @Test
    fun tvRequiresAtLeastHalfExplicitEpisodeMarkers() {
        assertTrue(hasTvEpisodeMajority(3, 2))
        assertTrue(hasTvEpisodeMajority(2, 1))
        assertFalse(hasTvEpisodeMajority(3, 1))
        assertFalse(hasTvEpisodeMajority(0, 0))
    }
}
