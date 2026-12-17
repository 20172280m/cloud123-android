package com.cloud123.app.data.music

import com.cloud123.app.model.PanFile
import org.junit.Assert.*
import org.junit.Test

class MusicFilePlaybackTest {
    private fun file(id: String = "1", name: String = "歌手 - 歌曲.FLAC", parent: String = "42") =
        PanFile(id, name, false, 24, 24, 0, 0, false, parent, "", "", "", "", 0, 0, "")

    @Test fun opensFlacWithoutScanningOrHavingAnySiblingFiles() {
        val selected = musicPlaybackSelection(file(), emptyList(), "专辑")!!
        assertEquals(0, selected.index)
        assertEquals("1", selected.songs.single().id)
        assertEquals("歌曲", selected.songs.single().title)
        assertEquals("FLAC", selected.songs.single().format)
        assertTrue(selected.songs.single().lossless)
    }

    @Test fun clickedFileReplacesStaleSiblingAndKeepsThePlaylistOrder() {
        val clicked = file().copy(downloadUrl = "https://cdn.example/current")
        val selected = musicPlaybackSelection(clicked, listOf(file("2"), file(), file("3")), "专辑")!!
        assertEquals(listOf("2", "1", "3"), selected.songs.map { it.id })
        assertEquals(1, selected.index)
        assertEquals(clicked, selected.songs[selected.index].file)
    }

    @Test fun queueOnlyContainsTheSameFolderAndAssociatesLyrics() {
        val audio = file()
        val lyric = audio.copy(id = "4", name = "歌手 - 歌曲.lrc")
        val selected = musicPlaybackSelection(audio, listOf(file("2", parent = "99"), lyric), "专辑")!!
        assertEquals(listOf("1"), selected.songs.map { it.id })
        assertEquals(lyric, selected.songs.single().lrc)
    }

    @Test fun lyricFileMatchesDespiteTrackNumberAndArtistPrefix() {
        val audio = file(name = "01. 歌手 - 歌曲.flac")
        val lyric = file("4", "歌曲.lrc")
        assertEquals(lyric, MusicLibrary.songs(listOf(audio, lyric), "专辑").single().lrc)
        val audio2 = file("5", "歌曲.mp3")
        val lyric2 = file("6", "歌手 - 歌曲.lrc")
        assertEquals(lyric2, MusicLibrary.songs(listOf(audio2, lyric2), "专辑").single().lrc)
    }

    @Test fun plainEmbeddedLyricsStillDisplay() {
        val lines = MusicLibrary.lyrics("第一行\n第二行")
        assertEquals(listOf("第一行", "第二行"), lines.map { it.text })
    }

    @Test fun encryptedUnknownAndFolderRowsAreNotAddedAsPlayableTracks() {
        assertNull(musicPlaybackSelection(file(name = "歌曲.ncm"), emptyList(), ""))
        assertNull(musicPlaybackSelection(file(name = "歌曲.m4p"), emptyList(), ""))
        assertNull(musicPlaybackSelection(file().copy(isFolder = true), emptyList(), ""))
    }

    @Test fun clickedFlacSurvivesStaleTrashFieldsWithoutIncludingOtherDeletedRows() {
        val clicked = file().copy(trashed = true, trashedAt = 1_735_000_000_000L, downloadUrl = "direct")
        val siblings = listOf(
            file("2", "有效歌曲.mp3"),
            file("3", "其他已删除.flac").copy(trashed = true),
            clicked,
        )

        val selected = musicPlaybackSelection(clicked, siblings, "专辑")!!

        assertEquals(listOf("2", "1"), selected.songs.map { it.id })
        assertEquals(1, selected.index)
        assertEquals("direct", selected.songs[selected.index].file.downloadUrl)
        assertFalse(selected.songs[selected.index].file.trashed)
        assertEquals(0L, selected.songs[selected.index].file.trashedAt)
    }

    @Test fun libraryScanStillExcludesFilesMarkedAsTrashed() {
        val deleted = file().copy(trashedAt = 1_735_000_000_000L)
        assertTrue(MusicLibrary.songs(listOf(deleted), "专辑").isEmpty())
    }

    @Test fun flacMimeUsesTheFilenameNotTheSignedCdnUrl() {
        assertEquals("audio/flac", MusicFormats.playbackMimeType(" 歌曲.FLAC "))
        assertNull(MusicFormats.playbackMimeType("歌曲.mp3"))
    }

    @Test fun signedDownloadUrlMayHaveNoAudioSuffix() {
        val clicked = file().copy(downloadUrl = "https://cdn.example/download?id=123&token=opaque")
        val selected = musicPlaybackSelection(clicked, emptyList(), "专辑")!!
        assertEquals("https://cdn.example/download?id=123&token=opaque", selected.songs.single().file.downloadUrl)
        assertEquals("audio/flac", MusicFormats.playbackMimeType(selected.songs.single().file.name))
    }
}
