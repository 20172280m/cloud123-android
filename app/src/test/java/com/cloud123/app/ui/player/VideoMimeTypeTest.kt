package com.cloud123.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoMimeTypeTest {
    @Test fun mapsVideoContainersFromFilename() {
        val expected = mapOf(
            "episode.mkv" to "video/x-matroska",
            "episode.mp4" to "video/mp4",
            "episode.mov" to "video/quicktime",
            "episode.avi" to "video/x-msvideo",
            "episode.ts" to "video/mp2t",
            "episode.M2TS" to "video/mp2t",
            "episode.mts" to "video/mp2t",
            "episode.m2t" to "video/mp2t",
            "episode.qt" to "video/quicktime",
            "episode.mpe" to "video/mpeg",
            "episode.webm" to "video/webm",
            "episode.flv" to "video/x-flv",
            "episode.wmv" to "video/x-ms-wmv",
            "episode.mpg" to "video/mpeg",
            "episode.mpeg" to "video/mpeg",
            "episode.m4v" to "video/x-m4v",
        )

        expected.forEach { (filename, mimeType) ->
            assertEquals(filename, mimeType, playbackMimeTypeOf(filename))
        }
    }

    @Test fun mapsCaseInsensitivelyAndDoesNotGuessUnknownFormats() {
        assertEquals("video/x-matroska", playbackMimeTypeOf("Series/S02E03.MKV"))
        assertNull(playbackMimeTypeOf("episode.unknown"))
        assertNull(playbackMimeTypeOf("episode"))
    }
}
