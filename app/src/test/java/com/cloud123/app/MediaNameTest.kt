package com.cloud123.app

import com.cloud123.app.core.MediaNameFields
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.core.buildMediaFileName
import com.cloud123.app.core.composeEpisodeTitle
import com.cloud123.app.core.hasVcbSpecialTag
import com.cloud123.app.core.namingFieldEnabled
import com.cloud123.app.core.parseTechnicalFields
import com.cloud123.app.core.specialKindOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaNameTest {
    @Test
    fun parsesUhdRemuxTechnicalFields() {
        val fields = parseTechnicalFields(
            "Kokuho.2025.2160p.UHD.BluRay.Remux.HEVC.TrueHD.7.1.Atmos.3Audios-DramaS@ADE.mkv",
            OrganizePrefs.DEFAULT_FIXED_MAPPINGS,
            OrganizePrefs.DEFAULT_SPECIAL_GROUPS,
        )
        assertEquals("UHD BluRay Remux", fields.resourceType)
        assertEquals("2160p", fields.videoFormat)
        assertEquals("HEVC", fields.videoCodec)
        assertEquals("TrueHD.7.1.Atmos.3Audios", fields.audioCodec)
        assertEquals("DramaS@ADE", fields.releaseGroup)
        assertEquals(".mkv", fields.fileExt)
    }

    @Test
    fun technicalSuffixIsNotMistakenForReleaseGroup() {
        val fields = parseTechnicalFields(
            "Show.2024.1080p.WEB-DL.DDP5.1.Atmos-Atmos.mkv",
            OrganizePrefs.DEFAULT_FIXED_MAPPINGS,
            OrganizePrefs.DEFAULT_SPECIAL_GROUPS,
        )
        assertEquals("", fields.releaseGroup)
        assertTrue(fields.audioCodec.contains("Atmos"))
    }

    @Test
    fun buildsMovieNameInConfiguredOrder() {
        val parsed = parseTechnicalFields(
            "Kokuho.2025.2160p.UHD.BluRay.Remux.HEVC.TrueHD.7.1.Atmos.3Audios-DramaS@ADE.mkv",
            OrganizePrefs.DEFAULT_FIXED_MAPPINGS,
            OrganizePrefs.DEFAULT_SPECIAL_GROUPS,
        )
        val fields = parsed.copy(
            title = "国宝",
            enTitle = "Kokuho",
            year = "2025",
            tmdbId = "1379266",
        )
        assertEquals(
            "Kokuho.2025.2160p.UHD.BluRay.Remux.HEVC.TrueHD.7.1.Atmos.3Audios-DramaS@ADE.mkv",
            buildMediaFileName("movie", fields, OrganizePrefs.DEFAULT_NAMING_RULES),
        )
        assertEquals(
            "国宝.2025.mkv",
            buildMediaFileName("movie", fields, listOf("movie\u001Ftitle\u001Fyear")),
        )
    }

    @Test
    fun specialKeywordPrefixesEpisodeTitle() {
        val kind = specialKindOf("Show.S01E01.预告.2160p.mkv", OrganizePrefs.DEFAULT_SPECIAL_KINDS)
        assertEquals("先导片", kind)
        assertEquals("先导片：片头", composeEpisodeTitle(kind, "片头"))
        assertEquals("先导片", composeEpisodeTitle(kind, ""))
        assertEquals("正片", composeEpisodeTitle("", "正片"))
    }

    @Test
    fun detectsVcbSpecialTagsWithoutEpisodeNumbers() {
        assertTrue(hasVcbSpecialTag("Show.[NCOP].1080p.mkv"))
        assertTrue(hasVcbSpecialTag("Show.[SP01].1080p.mkv"))
        assertTrue(hasVcbSpecialTag("Show.[PV02].1080p.mkv"))
        assertTrue(hasVcbSpecialTag("Show.[CM].1080p.mkv"))
        assertTrue(hasVcbSpecialTag("Show.NCED.1080p.mkv"))
        assertFalse(hasVcbSpecialTag("Show.S01E01.1080p.mkv"))
        assertFalse(hasVcbSpecialTag("Spider-Man.2024.mkv"))
    }

    @Test
    fun episodeTitleOnlyUsedWhenEnabled() {
        val fields = MediaNameFields(
            enTitle = "Kokuho",
            seasonEpisode = "S01E01",
            episodeTitle = "先导片：片头",
            fileExt = ".mkv",
        )
        assertEquals(
            "Kokuho.S01E01.先导片：片头.mkv",
            buildMediaFileName(
                "tv", fields,
                listOf("tv\u001FenTitle\u001FseasonEpisode\u001FepisodeTitle"),
            ),
        )
        assertTrue(namingFieldEnabled("tv", "episodeTitle", listOf("tv\u001FenTitle\u001FepisodeTitle")))
        assertFalse(namingFieldEnabled("tv", "episodeTitle", OrganizePrefs.DEFAULT_NAMING_RULES))
    }
}
