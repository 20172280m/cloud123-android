package com.cloud123.app

import com.cloud123.app.data.AudioTags
import com.cloud123.app.data.CsvRenameParser
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaTrack
import com.cloud123.app.data.RenameEngine
import com.cloud123.app.data.RenameFileMeta
import com.cloud123.app.data.RenameItem
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenameEngineTest {
    private val items = listOf(
        RenameItem("1", "Show.S01E01.1080p-GROUP.mkv", false, 0, 0),
        RenameItem("2", "Show.S01E02.1080p-GROUP.mkv", false, 0, 0),
    )

    @Test
    fun replaceKeepsExtension() {
        val rule = RenameRule(RenameRuleType.REPLACE, find = "Show", replaceWith = "剧名")
        val plan = RenameEngine.plan(items, listOf(rule), true, "", "")
        assertEquals("剧名.S01E01.1080p-GROUP.mkv", plan[0].newName)
    }

    @Test
    fun sequenceAndStripAffix() {
        val seq = RenameRule(RenameRuleType.SETNAME, newName = "第", start = 1, digits = 2, separator = "")
        val plan = RenameEngine.plan(items, listOf(seq, RenameRule(RenameRuleType.STRIP_RELEASE_GROUP)), true, "", "")
        assertEquals("第01.mkv", plan[0].newName)
        assertEquals("第02.mkv", plan[1].newName)
    }

    @Test
    fun folderPrefix() {
        val rule = RenameRule(RenameRuleType.FOLDER, folderLevel = "parent", position = "prefix", separator = "-")
        val plan = RenameEngine.plan(items, listOf(rule), true, "媒体库", "")
        assertEquals("媒体库-Show.S01E01.1080p-GROUP.mkv", plan[0].newName)
    }

    @Test
    fun deleteDigitsAndRange() {
        val rule = RenameRule(RenameRuleType.DELETE, delDigits = true)
        val plan = RenameEngine.plan(listOf(RenameItem("1", "A1B2.mkv", false, 0, 0)), listOf(rule), true, "", "")
        assertEquals("AB.mkv", plan[0].newName)
    }

    @Test
    fun imageMetaAppendsAndSanitizesExifValues() {
        val photos = listOf(
            RenameItem("img1", "IMG_0001.JPG", false, 0, 0),
            RenameItem("doc1", "notes.pdf", false, 0, 0),
        )
        val meta = mapOf(
            "img1" to RenameFileMeta(
                image = MediaMeta(
                    kind = MediaMeta.Kind.IMAGE,
                    width = 4032,
                    height = 3024,
                    container = "jpeg",
                    capturedAt = "2026-12-18 14:20:05",
                    camera = "Canon EOS R5",
                    aperture = "f/1.8",
                    exposure = "1/125s",
                    iso = 100,
                ),
            ),
        )
        val rule = RenameRule(
            type = RenameRuleType.IMAGE_META,
            metaMode = "append",
            position = "suffix",
            separator = "_",
            metaParts = mutableListOf("capturedDate", "resolution", "camera", "aperture", "exposure", "iso"),
        )
        val plan = RenameEngine.plan(photos, listOf(rule), true, "", "", metadata = meta)
        assertEquals("IMG_0001_20261218_4032x3024_Canon EOS R5_f1.8_1-125s_ISO100.JPG", plan[0].newName)
        assertEquals("notes.pdf", plan[1].newName)
    }

    @Test
    fun audioMetaBuildsSongNameFromTagsAndAudioStream() {
        val songs = listOf(
            RenameItem("a1", "track03.flac", false, 0, 0),
            RenameItem("a2", "unknown.mp3", false, 0, 0),
        )
        val meta = mapOf(
            "a1" to RenameFileMeta(
                audio = AudioTags(
                    title = "七里香",
                    artist = "周杰伦",
                    album = "七里香",
                    track = "3/11",
                    year = "2004",
                ),
                audioMeta = MediaMeta(
                    kind = MediaMeta.Kind.AUDIO,
                    sampleRate = 48000,
                    audioCodec = "flac",
                ),
            ),
        )
        val rule = RenameRule(
            type = RenameRuleType.AUDIO_META,
            metaMode = "replace",
            separator = " - ",
            metaParts = mutableListOf("track", "artist", "title", "sampleRate"),
        )
        val plan = RenameEngine.plan(songs, listOf(rule), true, "", "", metadata = meta)
        assertEquals("03 - 周杰伦 - 七里香 - 48kHz.flac", plan[0].newName)
        assertEquals("unknown.mp3", plan[1].newName)
    }

    @Test
    fun csvRenameMatchesByStemFullIdAndSingleColumnOrder() {
        val csv = "\uFEFF原文件名,新名称\r\n\"Show.S01E01\",\"第一集, 开篇.mkv\"\r\n\"Show.S01E02.1080p.mkv\",\"第二集\"\r\n\"unmatched\",\"忽略\""
        val list = listOf(
            RenameItem("101", "Show.S01E01.mkv", false, 0, 0),
            RenameItem("102", "Show.S01E02.1080p.mkv", false, 0, 0),
            RenameItem("103", "keep_me.mkv", false, 0, 0),
        )
        val byStem = RenameRule(RenameRuleType.CSV, csvRawText = csv, csvMatchBy = "stem", csvSkipHeader = true)
        val stemPlan = RenameEngine.plan(list, listOf(byStem), true, "", "")
        assertEquals("第一集, 开篇.mkv", stemPlan[0].newName)
        assertEquals("Show.S01E02.1080p.mkv", stemPlan[1].newName)
        assertEquals("keep_me.mkv", stemPlan[2].newName)

        val byFull = byStem.copy(csvMatchBy = "full")
        val fullPlan = RenameEngine.plan(list, listOf(byFull), true, "", "")
        assertEquals("Show.S01E01.mkv", fullPlan[0].newName)
        assertEquals("第二集.mkv", fullPlan[1].newName)

        val orderCsv = "新片A\n新片B\n"
        val byOrder = RenameRule(RenameRuleType.CSV, csvRawText = orderCsv, csvMatchBy = "order", csvSkipHeader = false, csvNewCol = 0)
        val orderPlan = RenameEngine.plan(list, listOf(byOrder), true, "", "")
        assertEquals("新片A.mkv", orderPlan[0].newName)
        assertEquals("新片B.mkv", orderPlan[1].newName)
        assertEquals("keep_me.mkv", orderPlan[2].newName)

        assertTrue(RenameEngine.validate(RenameRule(RenameRuleType.CSV, csvRawText = "")).isNotEmpty())
        assertTrue(CsvRenameParser.parseRows(csv).size == 4)
    }

    @Test
    fun mediaMetaExtractsVideoAndAudioSpecsSafely() {
        val list = listOf(
            RenameItem("v1", "流浪地球2.mkv", false, 0, 0),
            RenameItem("v2", "老电影.mp4", false, 0, 0),
            RenameItem("a1", "live.flac", false, 0, 0),
            RenameItem("d1", "readme.txt", false, 0, 0),
        )
        val meta = mapOf(
            "v1" to RenameFileMeta(
                media = MediaMeta(
                    kind = MediaMeta.Kind.VIDEO,
                    durationMs = 10_380_000L,
                    width = 3840,
                    height = 1600,
                    videoCodec = "HEVC",
                    audioCodec = "E-AC-3 5.1",
                    frameRate = 23.976f,
                    channels = 6,
                    audioTracks = 2,
                    subtitleTracks = 2,
                    container = "mkv",
                    hdr = "HDR10",
                    colorInfo = "BT.2020 · PQ",
                    tracks = listOf(
                        MediaTrack(1, false, "中文", "", "E-AC-3", 6, 48000, 0, true, false),
                        MediaTrack(2, false, "英语", "", "E-AC-3", 6, 48000, 0, false, false),
                        MediaTrack(3, true, "简中", "", "SRT", 0, 0, 0, true, false),
                        MediaTrack(4, true, "未标注", "", "SRT", 0, 0, 0, false, false),
                    ),
                ),
            ),
            "v2" to RenameFileMeta(
                media = MediaMeta(
                    kind = MediaMeta.Kind.VIDEO,
                    durationMs = 5_425_000L,
                    width = 1920,
                    height = 1080,
                    videoCodec = "AVC",
                    audioCodec = "AAC 2.0",
                    frameRate = 60f,
                    channels = 2,
                    hdr = "SDR",
                ),
            ),
            "a1" to RenameFileMeta(
                media = MediaMeta(
                    kind = MediaMeta.Kind.AUDIO,
                    durationMs = 245_000L,
                    audioCodec = "FLAC",
                    channels = 2,
                    sampleRate = 96000,
                    container = "flac",
                ),
            ),
        )
        val appendRule = RenameRule(
            type = RenameRuleType.MEDIA_META,
            metaMode = "append",
            position = "suffix",
            separator = ".",
            metaParts = mutableListOf(
                "resolutionTag", "videoCodec", "hdr", "fps", "audioCodec",
                "channels", "duration", "audioTracks", "audioLang", "subtitleLang", "colorInfo", "container",
            ),
        )
        val appendPlan = RenameEngine.plan(list, listOf(appendRule), true, "", "", metadata = meta)
        assertEquals(
            "流浪地球2.2160p.HEVC.HDR10.23.976fps.E-AC-3.5.1.2h53m.2音轨.中文+英语.简中.BT.2020 PQ.MKV.mkv",
            appendPlan[0].newName,
        )
        assertEquals("老电影.1080p.AVC.60fps.AAC.2.0.1h30m.mp4", appendPlan[1].newName)
        assertEquals("live.FLAC.2.0.4m05s.FLAC.flac", appendPlan[2].newName)
        assertEquals("readme.txt", appendPlan[3].newName)

        val replaceRule = RenameRule(
            type = RenameRuleType.MEDIA_META,
            metaMode = "replace",
            separator = "_",
            metaParts = mutableListOf("resolution", "videoCodec", "hdr"),
        )
        val replacePlan = RenameEngine.plan(list.take(2), listOf(replaceRule), true, "", "", metadata = meta)
        assertEquals("3840x1600_HEVC_HDR10.mkv", replacePlan[0].newName)
        assertEquals("1920x1080_AVC.mp4", replacePlan[1].newName)

        assertTrue(RenameEngine.validate(RenameRule(RenameRuleType.MEDIA_META, metaParts = mutableListOf())).isNotEmpty())
        assertEquals("", RenameEngine.validate(RenameRule(RenameRuleType.MEDIA_META)))
    }
}
