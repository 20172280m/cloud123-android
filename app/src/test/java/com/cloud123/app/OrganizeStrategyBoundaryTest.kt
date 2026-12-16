package com.cloud123.app

import com.cloud123.app.core.*
import org.junit.Assert.*
import org.junit.Test

class OrganizeStrategyBoundaryTest {
    private val structure = SeasonStructure("tmdb", "TMDB", listOf(SeasonCapacity(1, 12), SeasonCapacity(2, 12)))
    @Test fun rejectsDuplicateIdsAndOverflowingRemoteSeasonCounts() {
        val episodes = listOf(StrategyEpisode("same", 1, 1), StrategyEpisode("same", 1, 2))
        assertTrue(planSeasonStrategy(SeasonStrategyKind.Merge, episodes, structure).assignments.isEmpty())
        val huge = structure.copy(seasons = listOf(SeasonCapacity(1, Int.MAX_VALUE)))
        val result = planSeasonStrategy(SeasonStrategyKind.Merge, listOf(StrategyEpisode("1", 1, 1)), huge)
        assertTrue(result.assignments.isEmpty()); assertTrue(result.warnings.isNotEmpty())
    }
    @Test fun rejectsGiganticSpanAndOffsets() {
        assertTrue(planSeasonStrategy(SeasonStrategyKind.Merge, listOf(StrategyEpisode("1", 1, 1, span = Int.MAX_VALUE)), structure).assignments.isEmpty())
        assertTrue(planSeasonStrategy(SeasonStrategyKind.Merge, listOf(StrategyEpisode("1", 1, 1)), structure, episodeOffset = Int.MAX_VALUE).assignments.isEmpty())
    }
    @Test fun manualNumberingReservesWholeMultiEpisodeSpan() {
        val plan = manualEpisodePlan(listOf(StrategyEpisode("a", 1, 1, span = 3), StrategyEpisode("b", 1, 2)), 2, 5)
        assertEquals(5, plan.assignments.getValue("a").episode)
        assertEquals(7, plan.assignments.getValue("a").endEpisode)
        assertEquals(8, plan.assignments.getValue("b").episode)
    }
    @Test fun missingStructureMergeUsesRequestedStartAndSpan() {
        val plan = planSeasonStrategy(SeasonStrategyKind.Merge, listOf(StrategyEpisode("a", 1, 1, span = 2), StrategyEpisode("b", 2, 1)), structure.copy(seasons = emptyList()), targetSeason = 3, episodeStart = 10)
        assertEquals(3, plan.assignments.getValue("a").season)
        assertEquals(10, plan.assignments.getValue("a").episode)
        assertEquals(12, plan.assignments.getValue("b").episode)
    }
    @Test fun realStructureMergeKeepsAbsolutePositionAndExplainsIgnoredStart() {
        val plan = planSeasonStrategy(SeasonStrategyKind.Merge, listOf(StrategyEpisode("a", 2, 3)), structure, episodeStart = 40)
        assertEquals(15, plan.assignments.getValue("a").episode)
        assertTrue(plan.warnings.any { it.contains("起始集号") })
    }
}
