package com.cloud123.app.core

import org.junit.Assert.*
import org.junit.Test

class OrganizeNamingTest {
    @Test fun folderSupportsAllConfiguredFactsAndSanitizesCustomText() {
        val fields = MediaNameFields(title="剧名", enTitle="Show", year="2025", tmdbId="12", season=2,
            customization="收藏/原盘", videoCodec="HEVC", seasonEpisode="S02E01")
        assertEquals("Show (2025) HEVC 收藏／原盘 {tmdb-12}", OrganizeNaming.folder("folder", fields,
            listOf("folder\u001FenTitle\u001Fyear\u001FvideoCodec\u001Fcustomization\u001FtmdbId")))
        assertEquals("剧名 Season 2 收藏／原盘", OrganizeNaming.folder("season", fields,
            listOf("season\u001Ftitle\u001Fseason\u001Fcustomization")))
    }
    @Test fun explicitEmptyRulesDoNotRestoreDefaults() {
        assertEquals("", OrganizeNaming.folder("folder", MediaNameFields(title="Show"), listOf("folder")))
        assertEquals("", buildMediaFileName("tv", MediaNameFields(enTitle="Show",fileExt=".mkv"), listOf("tv")))
        assertEquals("Show", OrganizeNaming.folder("folder", MediaNameFields(title="Show"), emptyList()))
    }
    @Test fun rejectsRepeatedOrUnknownFieldsAndInvalidOutput() {
        for (line in listOf("tv\u001Ftitle\u001Ftitle", "movie\u001Fseason", "folder\u001Fmystery")) {
            try { OrganizeNaming.validate(listOf(line), ""); fail("reject") } catch (_: IllegalArgumentException) { }
        }
        for (name in listOf("", ".", "..", "a".repeat(256), "a/b", "a\nb")) {
            try { OrganizeNaming.requireOutput(name); fail("reject") } catch (_: IllegalArgumentException) { }
        }
        OrganizeNaming.requireOutput("剧名 (2025) {tmdb-12}")
    }
    @Test fun fileCustomSegmentAndDisabledSeasonEpisodeRemainConfigured() {
        val fields = MediaNameFields(enTitle="Show",customization="无季集",seasonEpisode="S01E01",fileExt=".mkv")
        assertEquals("Show.无季集.mkv", buildMediaFileName("tv",fields,listOf("tv\u001FenTitle\u001Fcustomization")))
    }
    @Test fun noAvailableValuesCannotProduceExtensionOnlyName() {
        assertEquals("", buildMediaFileName("movie",MediaNameFields(fileExt=".mkv"),listOf("movie\u001Fcustomization")))
        assertEquals("", OrganizeNaming.folder("season", MediaNameFields(season=-1),listOf("season\u001Fseason")))
    }

}
