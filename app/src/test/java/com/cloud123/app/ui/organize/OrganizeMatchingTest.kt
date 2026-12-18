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

    @Test
    fun emptySeasonDetailsLowerConfidenceWhenASeasonIsRequested() {
        assertEquals(0.68, penalizeMissingTargetSeasons(0.98, setOf(2), emptySet()), 0.001)
    }

    @Test
    fun typeMismatchNeverAutoSelects() {
        assertFalse(canAutoSelectOrganizeMatch(0.99, null, "movie", "tv", "2020", "2020", true, false, true))
    }

    @Test
    fun closeRunnerUpPreventsAutomaticSelection() {
        assertFalse(canAutoSelectOrganizeMatch(0.91, 0.87, "movie", "movie", "2020", "2020", true, false, true))
    }

    @Test
    fun containmentAndAliasOnlyMatchesNeedYearOrSeasonEvidence() {
        assertFalse(canAutoSelectOrganizeMatch(0.86, null, "tv", "tv", "", "2022", false, false, true))
        assertFalse(canAutoSelectOrganizeMatch(1.0, null, "tv", "tv", "", "2022", false, false, true))
        assertTrue(canAutoSelectOrganizeMatch(0.86, null, "tv", "tv", "2022", "2022", false, false, true))
        assertTrue(canAutoSelectOrganizeMatch(0.86, null, "tv", "tv", "", "2022", false, true, true))
    }

    @Test
    fun conflictingYearRequiresSeasonConfirmation() {
        assertFalse(canAutoSelectOrganizeMatch(1.0, null, "movie", "movie", "2020", "2022", true, false, true))
        assertTrue(canAutoSelectOrganizeMatch(1.0, null, "tv", "tv", "2020", "2022", true, true, true))
    }

    @Test
    fun unverifiedDetailsNeverAutoSelect() {
        assertFalse(canAutoSelectOrganizeMatch(1.0, null, "movie", "movie", "2020", "2020", true, false, false))
    }

    @Test
    fun bulkSelectionExcludesUnconfirmedAndUnknownTypes() {
        assertTrue(isSafeBulkOrganizeCandidate(4, "movie", "已匹配"))
        assertTrue(isSafeBulkOrganizeCandidate(4, "tv", "手动修改"))
        assertFalse(isSafeBulkOrganizeCandidate(4, "", "类型待确认，手动选择"))
        assertFalse(isSafeBulkOrganizeCandidate(4, "movie", "匹配待确认"))
    }

    @Test
    fun directoryMatchNeedsExactPrimaryTitleAndVerifiedDetails() {
        assertTrue(isTrustedOrganizeDirectoryMatch(0.99, primaryTitleExact = true, detailsVerified = true))
        assertFalse(isTrustedOrganizeDirectoryMatch(0.99, primaryTitleExact = false, detailsVerified = true))
        assertFalse(isTrustedOrganizeDirectoryMatch(0.99, primaryTitleExact = true, detailsVerified = false))
        assertFalse(isTrustedOrganizeDirectoryMatch(0.97, primaryTitleExact = true, detailsVerified = true))
    }

    @Test
    fun staleOrChangedOutputPlanSnapshotCannotWriteBack() {
        val source = listOf("candidate-a", "candidate-b")
        val videos = listOf("video-a")
        assertTrue(isOrganizePlanSnapshotCurrent(4L, 4L, source, source, "cfg", "cfg", videos, videos, 2))
        assertFalse(isOrganizePlanSnapshotCurrent(4L, 5L, source, source, "cfg", "cfg", videos, videos, 2))
        assertFalse(isOrganizePlanSnapshotCurrent(4L, 4L, source, listOf("edited", "candidate-b"), "cfg", "cfg", videos, videos, 2))
        assertFalse(isOrganizePlanSnapshotCurrent(4L, 4L, source, source, "cfg", "new-cfg", videos, videos, 2))
        assertFalse(isOrganizePlanSnapshotCurrent(4L, 4L, source, source, "cfg", "cfg", videos, listOf("changed"), 2))
        assertFalse(isOrganizePlanSnapshotCurrent(4L, 4L, source, source, "cfg", "cfg", videos, videos, 1))
    }

    @Test
    fun splitCandidatesGetDistinctStableKeys() {
        assertEquals("source:split:file-2", splitOrganizeCandidateKey("source", "file-2"))
        assertTrue(splitOrganizeCandidateKey("source", "file-2") != "source")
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
