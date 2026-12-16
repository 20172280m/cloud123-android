package com.cloud123.app.ui.organize

import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.model.PanFile
import org.junit.Assert.*
import org.junit.Test

class OrganizeOutputPlanTest {
    private val file = PanFile("1", "Show.S01E01.mkv", false, 1, 1, 0, 0, false, "p", "", "", "", "", 0, 0, "")
    private val config = OrganizePrefs.Config("key", "root", "媒体库", namingRules = listOf(
        "tv\u001Ftitle\u001FseasonEpisode", "folder\u001Ftitle", "season\u001Fseason"))
    private fun candidate(selected: Boolean = true) = OrganizeCandidate(file, "Show", year = "2025", tmdbId = 1, mediaType = "tv", selected = selected)

    @Test fun singleEpisodeUsesOnePlanAndEditedSeasonSpan() {
        val initial = applyOutputNames(candidate(), config)
        assertEquals(1, initial.episodes.size)
        assertEquals("Show.S01E01.mkv", initial.outputName)
        val changed = applyOutputNames(initial.copy(episodes = listOf(initial.episodes.single().copy(season = 3, episode = 8, span = 2))), config)
        assertEquals("Show.S03E08-E09.mkv", changed.outputName)
        assertEquals(changed.outputName, changed.episodes.single().proposed(changed.title))
    }
    @Test fun ruleEditsNeverReselectUserDeselectedOrLowConfidenceCandidate() {
        val item = applyOutputNames(candidate(false), config)
        assertFalse(item.selected)
        val changed = applyOutputNames(item.copy(title = "New title", episodes = item.episodes.map { it.copy(selected = false) }), config)
        assertFalse(changed.selected)
        assertFalse(changed.episodes.single().selected)
    }
    @Test fun disabledEpisodeFieldDoesNotForceOldSeasonEpisodeBack() {
        val initial = applyOutputNames(candidate(), config.copy(namingRules = listOf("tv\u001Ftitle")))
        assertEquals("Show.mkv", initial.outputName)
        assertEquals("Show.mkv", initial.episodes.single().proposed(initial.title))
    }
    @Test fun singleMovieDoesNotGainEpisodePlan() {
        val item = applyOutputNames(candidate().copy(mediaType = "movie"), config)
        assertTrue(item.episodes.isEmpty())
    }
    @Test fun wordOffsetsFeedSingleEpisodePlanAndLeaveExtensionUntouched() {
        val shifted = config.copy(wordRules=listOf("E <> $ >> EP+3"), wordRuleMode="harmony")
        assertEquals("Show.S01E04.mkv", recognizedFileName(file.name, shifted))
        assertEquals("Show.S01E04.mkv", applyOutputNames(candidate(), shifted).outputName)
    }


    @Test fun crossGroupVersionsOnlyGetLabelsInSameActualTargetDirectory() {
        val movieConfig = config.copy(archiveMode = true, namingRules = listOf("movie\u001Ftitle", "folder\u001Ftitle"))
        val first = candidate().copy(file = file.copy(name = "Film.CD1.mkv", parentId = "p1"), title = "Film", mediaType = "movie")
        val second = first.copy(file = file.copy(id = "2", name = "Film.CD2.mkv", parentId = "p2"))
        val planned = applyOutputPlans(listOf(first, second), movieConfig)
        assertEquals(listOf("Film.CD01.mkv", "Film.CD02.mkv"), planned.map { it.outputName })
        assertEquals(planned, applyOutputPlans(planned, movieConfig))
        assertEquals(listOf("Film.mkv", "Film.mkv"), applyOutputPlans(listOf(first, second), movieConfig.copy(archiveMode = false)).map { it.outputName })
        val deselected = applyOutputPlans(listOf(first, second.copy(selected = false)), movieConfig)
        assertEquals("Film.mkv", deselected.first().outputName)
    }
    @Test fun unknownTvEpisodesDoNotIndexMissingMovieOutputs() {
        val folder = candidate().copy(file = file.copy(isFolder = true, name = "Show"), innerVideos = listOf(file), mediaType = "tv")
        val plan = applyOutputPlans(listOf(folder), config).single()
        assertTrue(plan.episodes.isEmpty())
        assertTrue(plan.innerOutputs.isEmpty())
        assertTrue(plan.companionTargets.isEmpty())
    }
    @Test fun companionsFollowFinalSeasonAndCrossGroupVersionNames() {
        val subtitle = file.copy(id = "s", name = "Show.S01E01.zh-CN.srt")
        val initial = applyOutputNames(candidate().copy(companionFiles = listOf(subtitle)), config)
        val changed = applyOutputPlans(listOf(initial.copy(episodes = initial.episodes.map { it.copy(season = 3, episode = 8) })), config).single()
        assertEquals("Show.S03E08.zh-CN.srt", changed.companionTargets.single().targetName)
        assertEquals(3, changed.companionTargets.single().season)
        assertTrue(applyOutputPlans(listOf(changed.copy(episodes = changed.episodes.map { it.copy(selected = false) })), config).single().companionTargets.isEmpty())
    }
    @Test fun ambiguousUnselectedContainerNeverLosesItsSubtitleToSelectedVideo() {
        val first = candidate().copy(companionFiles = listOf(file.copy(id = "s", name = "Show.S01E01.srt")))
        val second = candidate(false).copy(file = file.copy(id = "2", name = "Show.S01E01.mp4"))
        assertTrue(applyOutputPlans(listOf(first, second), config).all { it.companionTargets.isEmpty() })
        assertTrue(applyOutputPlans(listOf(first), config, listOf(file.copy(id = "2", name = "Show.S01E01.mp4"))).single().companionTargets.isEmpty())
    }
}
