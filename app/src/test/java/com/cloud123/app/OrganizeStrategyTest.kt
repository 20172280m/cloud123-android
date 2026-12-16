package com.cloud123.app

import com.cloud123.app.core.SeasonCapacity
import com.cloud123.app.core.SeasonStrategyKind
import com.cloud123.app.core.SeasonStructure
import com.cloud123.app.core.StrategyEpisode
import com.cloud123.app.core.calibrateToStructure
import com.cloud123.app.core.planSeasonStrategy
import com.cloud123.app.core.parseEpisodeAirDate
import com.cloud123.app.core.detectNamedSeasonShift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizeStrategyTest {
    private val structure = SeasonStructure(
        source = "tmdb",
        sourceLabel = "TMDB 官方分季",
        seasons = listOf(SeasonCapacity(1, 12), SeasonCapacity(2, 12)),
    )

    @Test
    fun splitSequentialMapsCumulativeEpisodes() {
        val episodes = (1..24).map { StrategyEpisode("f$it", 1, it, name = "E$it") }
        val plan = planSeasonStrategy(SeasonStrategyKind.SplitSequential, episodes, structure)
        assertEquals(1, plan.assignments.getValue("f1").season)
        assertEquals(12, plan.assignments.getValue("f12").episode)
        assertEquals(2, plan.assignments.getValue("f13").season)
        assertEquals(1, plan.assignments.getValue("f13").episode)
        assertEquals(2, plan.assignments.getValue("f24").season)
        assertEquals(12, plan.assignments.getValue("f24").episode)
    }

    @Test
    fun splitKeepOnlyChangesSeasonAndKeepsAbsoluteNumber() {
        val episodes = (1..24).map { StrategyEpisode("f$it", 1, it, name = "E$it") }
        val plan = planSeasonStrategy(SeasonStrategyKind.SplitKeep, episodes, structure)
        assertEquals(1, plan.assignments.getValue("f12").season)
        assertEquals(12, plan.assignments.getValue("f12").episode)
        assertEquals(2, plan.assignments.getValue("f13").season)
        assertEquals(13, plan.assignments.getValue("f13").episode)
    }

    @Test
    fun mergeUsesAbsoluteEpisodeAcrossSeasons() {
        val episodes = listOf(
            StrategyEpisode("a", 1, 5),
            StrategyEpisode("b", 2, 3),
        )
        val plan = planSeasonStrategy(SeasonStrategyKind.Merge, episodes, structure, targetSeason = 1)
        assertEquals(5, plan.assignments.getValue("a").episode)
        assertEquals(1, plan.assignments.getValue("b").season)
        assertEquals(15, plan.assignments.getValue("b").episode)
    }

    @Test
    fun offsetsApplyAfterStrategy() {
        val episodes = listOf(StrategyEpisode("a", 1, 1))
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            episodes,
            structure,
            seasonOffset = 1,
            episodeOffset = 2,
        )
        assertEquals(2, plan.assignments.getValue("a").season)
        assertEquals(3, plan.assignments.getValue("a").episode)
    }

    @Test
    fun missingStructureReturnsWarning() {
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            listOf(StrategyEpisode("a", 1, 1)),
            SeasonStructure("tmdb", "TMDB", emptyList()),
        )
        assertTrue(plan.assignments.isEmpty())
        assertTrue(plan.warnings.isNotEmpty())
    }

    @Test
    fun multiEpisodeFileMovesWholeSpanWhenCrossingSeasonBoundary() {
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            listOf(StrategyEpisode("a", 1, 11, span = 3, name = "E11-E13")),
            structure,
        )
        val target = plan.assignments.getValue("a")
        assertEquals(2, target.season)
        assertEquals(1, target.episode)
        assertEquals(3, target.endEpisode)
    }

    @Test
    fun duplicateEpisodeWarnsAndShifts() {
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            listOf(
                StrategyEpisode("a", 1, 5),
                StrategyEpisode("b", 1, 5),
            ),
            structure,
        )
        assertEquals(5, plan.assignments.getValue("a").episode)
        assertEquals(6, plan.assignments.getValue("b").episode)
        assertTrue(plan.warnings.any { it.contains("重复") })
    }

    @Test
    fun inheritMapsOriginalSeasonEpisodeAndSpan() {
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            listOf(StrategyEpisode("a", 1, 1, span = 2, originalText = "S01E01")),
            structure,
        )
        assertEquals(1, plan.inherit.getValue("S01E01").episode)
        assertEquals(2, plan.inherit.getValue("S01E02").episode)
        assertEquals(0, plan.inherit.getValue("S01E02").endEpisode)
    }

    @Test
    fun singleSeasonSplitReturnsActionableWarning() {
        val plan = planSeasonStrategy(
            SeasonStrategyKind.SplitSequential,
            listOf(StrategyEpisode("a", 1, 1)),
            SeasonStructure("tmdb", "TMDB 官方分季", listOf(SeasonCapacity(1, 10))),
        )
        assertTrue(plan.assignments.isEmpty())
        assertTrue(plan.warnings.first().contains("只有一季"))
    }

    @Test
    fun calibrationKeepsValidOfficialSeasonEpisode() {
        val plan = calibrateToStructure(
            listOf(
                StrategyEpisode("a", 1, 3),
                StrategyEpisode("b", 2, 4),
            ),
            structure,
        )
        assertEquals(1, plan.assignments.getValue("a").season)
        assertEquals(3, plan.assignments.getValue("a").episode)
        assertEquals(2, plan.assignments.getValue("b").season)
        assertEquals(4, plan.assignments.getValue("b").episode)
    }

    @Test
    fun calibrationMovesOutOfRangeEpisodeIntoNextSeat() {
        val plan = calibrateToStructure(
            listOf(StrategyEpisode("a", 1, 99)),
            structure,
        )
        val result = plan.assignments.getValue("a")
        assertEquals(1, result.season)
        assertTrue(result.episode >= 1)
        assertTrue(plan.warnings.any { it.contains("未对上") })
    }

    @Test
    fun calibrationKeepsSpecialsInSeasonZeroWhenStructureHasNoSpecialSeason() {
        val plan = calibrateToStructure(
            listOf(
                StrategyEpisode("sp", 0, 1, name = "Show.[NCOP].1080p.mkv"),
                StrategyEpisode("ep", 1, 1, name = "Show.S01E01.1080p.mkv"),
            ),
            structure,
        )
        assertEquals(0, plan.assignments.getValue("sp").season)
        assertEquals(1, plan.assignments.getValue("sp").episode)
        assertEquals(1, plan.assignments.getValue("ep").season)
    }

    @Test
    fun airDateCalibrationMatchesVarietyEpisodesWithoutSeasonNumbers() {
        val episodes = listOf(
            StrategyEpisode("a", 0, 0, name = "综艺.2024.05.03.1080p.WEB-DL.mkv"),
            StrategyEpisode("b", 0, 0, name = "综艺.2024.05.10.1080p.WEB-DL.mkv"),
        )
        val plan = calibrateToStructure(
            episodes = episodes,
            structure = SeasonStructure(
                "tmdb", "TMDB 官方分季",
                listOf(SeasonCapacity(1, 12), SeasonCapacity(2, 8)),
            ),
            airDateEpisodes = mapOf("2024-05-03" to (2 to 3), "2024-05-10" to (2 to 4)),
        )
        assertEquals(2, plan.assignments.getValue("a").season)
        assertEquals(3, plan.assignments.getValue("a").episode)
        assertEquals(4, plan.assignments.getValue("b").episode)
        assertTrue(plan.assignments.getValue("a").reason.contains("播出日期"))
    }

    @Test
    fun parsesAirDateFromCommonFileNames() {
        assertEquals("2024-05-03", parseEpisodeAirDate("综艺.2024.05.03.1080p.mkv"))
        assertEquals("2024-05-03", parseEpisodeAirDate("综艺 2024-05-03 第1期.mp4"))
        assertEquals("2024-05-03", parseEpisodeAirDate("综艺.20240503.2160p.mkv"))
        assertEquals(null, parseEpisodeAirDate("Show.S01E03.1080p.mkv"))
    }

    @Test
    fun namedSeasonMarkerRemapsTokenSeason() {
        val seasons = SeasonStructure(
            "tmdb", "TMDB 官方分季",
            listOf(
                SeasonCapacity(1, 10, date = "2020-01-01"),
                SeasonCapacity(2, 10, date = "2021-01-01"),
            ),
        )
        val episodes = listOf(
            StrategyEpisode("a", 1, 1, name = "Show.2021.第2季.S01E01.1080p.mkv"),
            StrategyEpisode("b", 1, 2, name = "Show.2021.第2季.S01E02.1080p.mkv"),
        )
        val shift = detectNamedSeasonShift(episodes, seasons)
        assertEquals(1, shift?.from)
        assertEquals(2, shift?.to)
    }

    @Test
    fun calibrationAppliesNamedSeasonShiftToTargetSeasonAndEpisodes() {
        val seasons = SeasonStructure(
            "tmdb", "TMDB 官方分季",
            listOf(
                SeasonCapacity(1, 10, date = "2020-01-01"),
                SeasonCapacity(2, 10, date = "2021-01-01"),
            ),
        )
        val episodes = listOf(
            StrategyEpisode("a", 1, 1, name = "Show.2021.第2季.S01E01.1080p.mkv"),
            StrategyEpisode("b", 1, 2, name = "Show.2021.第2季.S01E02.1080p.mkv"),
        )
        val plan = calibrateToStructure(episodes, seasons)
        assertEquals(2, plan.assignments.getValue("a").season)
        assertEquals(1, plan.assignments.getValue("a").episode)
        assertEquals(2, plan.assignments.getValue("b").season)
        assertEquals(2, plan.assignments.getValue("b").episode)
        assertTrue(plan.warnings.any { it.contains("命名季重映射") })
    }

    @Test
    fun namedSeasonMarkerWithoutMatchingYearIsRejected() {
        val seasons = SeasonStructure(
            "tmdb", "TMDB 官方分季",
            listOf(SeasonCapacity(2, 10, date = "2021-01-01")),
        )
        val episodes = listOf(
            StrategyEpisode("a", 1, 1, name = "Show.2014.第2季.S01E01.mkv"),
        )
        assertEquals(null, detectNamedSeasonShift(episodes, seasons))
    }
}
