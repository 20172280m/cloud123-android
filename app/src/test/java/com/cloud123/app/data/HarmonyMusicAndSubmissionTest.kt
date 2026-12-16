package com.cloud123.app.data

import com.cloud123.app.data.music.Lyric
import com.cloud123.app.data.music.MusicLibrary
import com.cloud123.app.data.music.PlayOrder
import com.cloud123.app.data.zy.ZyDraft
import com.cloud123.app.data.zy.ZySite
import com.cloud123.app.model.PanFile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HarmonyMusicAndSubmissionTest {
    @Test fun timeTagsAreSortedOffsetClampedAndTranslationsMerged() {
        val source = """
            [ti:Song]
            [offset:-50]
            [01:02.03][00:00.01]副歌
            [00:00.01]Chorus
            [00:05.5]独白
            [00:88.003]错误
        """.trimIndent()
        assertEquals(listOf(Lyric(0, "副歌\nChorus"), Lyric(5450, "独白"), Lyric(61980, "副歌")), MusicLibrary.lyrics(source))
    }

    @Test fun lyricsAreBoundToDirectoryAndRecycledFilesAreExcluded() {
        val audio = PanFile("1", "01. 艺术家 - 歌名.flac", false, 24, 24, 0, 0, false, "42", "", "", "", "", 0, 0, "")
        val lrc = audio.copy(id = "2", name = audio.name.substringBeforeLast('.') + ".LRC")
        val song = MusicLibrary.songs(listOf(audio, lrc, audio, lrc.copy(id = "3", parentId = "9"),
            audio.copy(id = "4", trashed = true), audio.copy(id = "5", trashedAt = 1)), "专辑").single()
        assertEquals("歌名", song.title)
        assertEquals("艺术家", song.artist)
        assertEquals("专辑", song.album)
        assertTrue(song.lossless)
        assertEquals(lrc, song.lrc)
    }

    @Test fun endOfTrackAndManualSkipHaveSeparateRules() {
        assertNull(PlayOrder.SEQUENCE.next(1, 2, 1, true))
        assertEquals(0, PlayOrder.LOOP.next(1, 2, 1, true))
        assertEquals(1, PlayOrder.LOOP.next(0, 2, -1, false))
        assertEquals(1, PlayOrder.ONE.next(1, 2, 1, true))
        assertEquals(0, PlayOrder.ONE.next(1, 2, 1, false))
        assertEquals(0, PlayOrder.RANDOM.next(0, 1, 1, true))
        assertEquals(1, PlayOrder.RANDOM.next(0, 2, 1, true))
        PlayOrder.values().forEach { assertNull(it.next(0, 0, 1, true)) }
    }

    @Test fun subtitleAndAudioTrackLabels() {
        assertTrue(MediaTrack.isSubtitle("application/x-subrip"))
        assertTrue(MediaTrack.isSubtitle("text/vtt"))
        assertFalse(MediaTrack.isSubtitle("audio/ac3"))
        assertEquals("繁中", MediaTrack.language("ZH_Hant"))
        assertEquals("简中", MediaTrack.language("zh-CN"))
        assertEquals("未标注", MediaTrack.language("und"))
        val audio = MediaTrack(1, false, "中文", "", "E-AC-3", 6, 48000, 640000, true, false)
        assertEquals("E-AC-3 · 5.1 声道 · 48000 Hz · 640 kbps · 默认", audio.description)
    }

    @Test fun folderRecognitionRequiresExplicitIdAndKeepsQualityTags() {
        assertEquals("42", ZyDraft.tmdb("示例 (2021) [tmdbid=42]"))
        assertEquals("42", ZyDraft.tmdb("示例 {TMDB-0042}"))
        assertEquals("", ZyDraft.tmdb("电影 (2021) 1080P"))
        assertEquals("", ZyDraft.tmdb("电影 tmdbid=0"))
        val seed = ZyDraft.seed("示例 S02E01 2160p DoVi WEB-DL 简中 外挂", null)
        assertEquals("tv", seed.kind)
        assertEquals(setOf("4K DoVi"), seed.resolutions)
        assertEquals(setOf("WEB-DL/WEBRip"), seed.channels)
        assertEquals(setOf("简中"), seed.languages)
        assertEquals(setOf("外挂"), seed.types)
    }

    @Test fun submissionPreservesResourceSizeAndRepeatedLabels() {
        val draft = ZyDraft(size = " 87.25G ", points = "3", languages = setOf("简中", "繁中"), types = setOf("内封"))
        val fields = draft.fields("https://www.123865.com/s/abcd", "", JSONObject(), JSONObject().put("post_id", 19), "42")
        fun values(key: String) = fields.filter { it.first == key }.map { it.second }
        assertEquals(listOf("87.25G"), values("size"))
        assertEquals(listOf("3"), values("points"))
        assertEquals(listOf("19"), values("edit_post_id"))
        assertEquals(listOf("42"), values("tmdb_id"))
        assertEquals(setOf("简中", "繁中"), values("sub_lang[]").toSet())
        assertEquals(listOf("内封"), values("sub_type[]"))
    }

    @Test fun resourcesOnlyIncludeDistinct123Shares() {
        val card = """<article class="zy-pan-card" data-pan-type="pan123" data-pan-id="15" data-pan-title="示例">
            <span class="zy-pan-points">2 积分</span><p class="zy-pan-note">说明</p></article>"""
        val result = ZySite.parseCards(card + card + card.replace("pan123", "other").replace("15", "16") + card.replace("15", "bad")).single()
        assertEquals(15L, result.id)
        assertEquals("2 积分", result.points)
        assertEquals("说明", result.note)
        assertTrue(ZySite.sameSite(ZySite.MEMBER))
        assertFalse(ZySite.sameSite("https://www.zy4k.com.example.org/"))
    }
}
