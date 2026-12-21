package com.cloud123.app.ui.organize

import com.cloud123.app.model.PanFile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun missingSeasonMetadataLowersConfidenceWhenTargetSeasonIsKnown() {
        val penalized = penalizeMissingTargetSeasons(
            score = 0.98,
            targetSeasons = setOf(1),
            availableSeasons = emptySet(),
        )

        assertTrue(penalized < 0.72)
    }

    @Test
    fun specialsDoNotRequireRegularSeasonMetadata() {
        assertEquals(0.95, penalizeMissingTargetSeasons(0.95, setOf(0), setOf(1, 2)), 0.001)
    }

    @Test
    fun knownTypesRestrictSearchAndWrongTypeIsPenalized() {
        assertEquals(listOf("movie"), organizeSearchTypes("movie"))
        assertEquals(listOf("tv"), organizeSearchTypes("tv"))
        assertEquals(listOf("tv", "movie"), organizeSearchTypes(null))
        val wrongTypeScore = scoreOrganizeCandidate(
            query = "The Movie",
            queryYear = "2020",
            resultYear = "2020",
            requestedType = "movie",
            resultType = "tv",
            titles = listOf("The Movie"),
        )
        assertTrue(wrongTypeScore < ORGANIZE_AUTO_SELECT_THRESHOLD)
    }

    @Test
    fun existingUnknownTypeNeedsExactTitleAndUnambiguousType() {
        assertEquals("tv", chooseValidatedExistingOrganizeType(listOf("tv" to 0.99), expectedType = null))
        assertEquals(null, chooseValidatedExistingOrganizeType(listOf("tv" to 0.97), expectedType = null))
        assertEquals(null, chooseValidatedExistingOrganizeType(listOf("tv" to 0.99, "movie" to 0.95), expectedType = null))
        assertEquals("movie", chooseValidatedExistingOrganizeType(listOf("movie" to 0.99, "tv" to 0.99), expectedType = "movie"))
        assertEquals(null, chooseValidatedExistingOrganizeType(listOf("movie" to 0.97, "tv" to 0.99), expectedType = "movie"))
    }

    @Test
    fun substringYearConflictAndCloseAlternativesRequireConfirmation() {
        fun reason(
            exact: Boolean,
            queryYear: String = "2020",
            resultYear: String = "2020",
            secondScore: Double? = null,
            detailsAvailable: Boolean = true,
            expectedType: String? = "movie",
        ) = organizeMatchConfirmationReason(
            expectedType = expectedType,
            score = 0.86,
            exactTitleMatch = exact,
            queryYear = queryYear,
            resultYear = resultYear,
            secondScore = secondScore,
            detailsAvailable = detailsAvailable,
        )

        assertEquals("非精确匹配", reason(exact = false))
        assertEquals("年份冲突", reason(exact = true, resultYear = "2022"))
        assertEquals("候选分差不足", reason(exact = true, secondScore = 0.80))
        assertEquals("详情不可用", reason(exact = true, detailsAvailable = false))
        assertEquals("类型待确认", reason(exact = true, expectedType = null))
        assertEquals(null, organizeMatchConfirmationReason(
            expectedType = "movie",
            score = 0.98,
            exactTitleMatch = true,
            queryYear = "2020",
            resultYear = "2020",
            secondScore = 0.88,
            detailsAvailable = true,
        ))
        assertTrue(hasExactOrganizeTitleMatch("Alias Title", listOf("Original Title", "Alias Title")))
        assertFalse(hasExactOrganizeTitleMatch("Alias Title extended", listOf("Original Title", "Alias Title")))
    }

    @Test
    fun bulkSelectionExcludesItemsNeedingConfirmation() {
        assertTrue(isBulkOrganizeSelectionEligible(123, needsConfirmation = false, score = 0.98))
        assertFalse(isBulkOrganizeSelectionEligible(123, needsConfirmation = true, score = 0.98))
        assertFalse(isBulkOrganizeSelectionEligible(0, needsConfirmation = false, score = 0.98))
        // 已按 TMDB 命名的条目 score=0，批量全选不能把它们重新勾上。
        assertFalse(isBulkOrganizeSelectionEligible(123, needsConfirmation = false, score = 0.0))
    }

    @Test
    fun zeroScoreExistingTagsAreNotLowConfidence() {
        assertFalse(isLowConfidenceOrganizeMatch(123, 0.0))
        assertTrue(isLowConfidenceOrganizeMatch(123, 0.5))
        assertFalse(isLowConfidenceOrganizeMatch(0, 0.5))
    }

    @Test
    fun outputPlanSnapshotMustStillMatchItemsAndConfig() {
        assertTrue(organizeSnapshotMatches(listOf("a", "b"), listOf("a", "b"), "config", "config"))
        assertFalse(organizeSnapshotMatches(listOf("a"), listOf("a", "b"), "config", "config"))
        assertFalse(organizeSnapshotMatches(listOf("b", "a"), listOf("a", "b"), "config", "config"))
        assertFalse(organizeSnapshotMatches(listOf("a"), listOf("a"), "new", "old"))
    }

    @Test
    fun cancelledScanGenerationCannotContinueWriting() {
        assertTrue(isOrganizeScanGenerationCurrent(3, 3))
        assertFalse(isOrganizeScanGenerationCurrent(4, 3))
    }

    @Test
    fun exactTitleMatchOnlyAllowsTheKnownRomanizedTrailingEAlias() {
        assertTrue(hasExactOrganizeTitleMatch("Fumetsu no Anata", listOf("Fumetsu no Anata e")))
        assertFalse(hasExactOrganizeTitleMatch("Alien", listOf("Aliens")))
        assertFalse(hasExactOrganizeTitleMatch("Title", listOf("Titles")))
    }

    @Test
    fun staleManualReloadRequestsCannotApplyAndNumericNamesSortNaturally() {
        assertTrue(isOrganizeManualReloadCurrent(3, 3, 8, 8))
        assertFalse(isOrganizeManualReloadCurrent(3, 3, 9, 8))
        assertFalse(isOrganizeManualReloadCurrent(4, 3, 8, 8))
        val names = listOf("Episode 10.mkv", "Episode 2.mkv", "Episode 1.mkv")
        assertEquals(
            listOf("Episode 1.mkv", "Episode 2.mkv", "Episode 10.mkv"),
            names.sortedWith { left, right -> compareOrganizeFileNamesNaturally(left, right) },
        )
        assertEquals(
            listOf("season-1-episode-1", "unrecognized", "season-2-episode-1"),
            mergeOrganizeRecognizedOrder(
                naturalOrder = listOf("season-2-episode-1", "unrecognized", "season-1-episode-1"),
                recognizedOrder = listOf("season-1-episode-1", "season-2-episode-1"),
            ),
        )
    }

    @Test
    fun emptyFolderEpisodeFieldsDoNotImplyManualTvSelectionUntilEdited() {
        assertFalse(shouldReloadManualFolderEpisodes(true, false, "", ""))
        assertTrue(shouldReloadManualFolderEpisodes(true, false, "1", "1"))
        assertFalse(shouldReloadManualFolderEpisodes(false, false, "1", "1"))
        assertFalse(shouldReloadManualFolderEpisodes(true, true, "1", "1"))
    }

    @Test
    fun weakFileTitlesInheritParentTitleAndYear() {
        assertEquals("Show" to "2020", inheritOrganizeTitle("", "", "Show", "2020"))
        assertEquals("Show" to "2021", inheritOrganizeTitle("01", "2021", "Show", "2020"))
        assertEquals("Feature Film" to "2022", inheritOrganizeTitle("Feature Film", "2022", "Show", "2020"))
    }

    @Test
    fun inheritedBareEpisodeTitlesGroupTogetherButDoNotOverrideMovieCategory() {
        val sourceNames = listOf("01.mkv", "02.mkv")
        val files = sourceNames.mapIndexed { index, name ->
            val parsed = parseMediaName(name)
            index to inheritOrganizeTitle(parsed.first, parsed.second, "Show", "2020")
        }
        val groups = groupOrganizeMediaFiles(
            files = files,
            parentId = { "parent" },
            fileId = { it.first.toString() },
            title = { it.second.first },
            year = { it.second.second },
        )

        assertEquals(1, groups.size)
        assertFalse(hasTvEpisodeMajority(videoCount = 2, explicitEpisodeCount = 0))
        assertTrue(inferTvFromBareEpisodes(2, hasTrustedTitleFolder = true, forceMovie = false))
        assertFalse(inferTvFromBareEpisodes(2, hasTrustedTitleFolder = true, forceMovie = true))
        assertFalse(inferTvFromBareEpisodes(2, hasTrustedTitleFolder = false, forceMovie = false))
    }

    @Test
    fun candidatesHaveStableIndependentKeys() {
        val file = PanFile(
            id = "same-file",
            name = "01.mkv",
            isFolder = false,
            size = 0,
            downloadSize = 0,
            modifiedAt = 0,
            createdAt = 0,
            isSystem = false,
            parentId = "parent",
            etag = "",
            s3KeyFlag = "",
            downloadUrl = "",
            thumbnail = "",
            directLink = 0,
            liveSize = 0,
            liveLink = "",
        )
        val first = OrganizeCandidate(file = file, title = "Show", year = "2020")
        val second = OrganizeCandidate(file = file, title = "Show", year = "2020")

        assertNotEquals(first.candidateKey, second.candidateKey)
        assertEquals(first.candidateKey, first.copy(selected = false).candidateKey)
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
