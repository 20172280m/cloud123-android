package com.cloud123.app.data.music

import com.cloud123.app.model.PanFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MusicScanCacheTest {
    private fun file(id: String, name: String, parent: String, url: String = "") = PanFile(
        id = id,
        name = name,
        isFolder = false,
        size = 123,
        downloadSize = 123,
        modifiedAt = 200,
        createdAt = 100,
        isSystem = false,
        parentId = parent,
        etag = "etag-$id",
        s3KeyFlag = "flag-$id",
        downloadUrl = url,
        thumbnail = "https://cdn.example/$id.jpg",
        directLink = 0,
        liveSize = 0,
        liveLink = url,
    )

    @Test fun scanRoundTripsPerRootAndOmitsExpiringPlaybackUrls() {
        val song = Song(
            file = file("11", "song.flac", "10", "https://cdn.example/temp-song"),
            title = "Song",
            artist = "Artist",
            album = "Album",
            lrc = file("12", "song.lrc", "10", "https://cdn.example/temp-lyrics"),
        )
        val scan = MusicLibrary.Scan(
            tracks = listOf(song), folders = 3, truncated = true, failures = 1,
            files = 8, encrypted = 2, skippedFolders = 1,
        )
        val encoded = MusicScanCacheCodec.encode("10", scan).toString(Charsets.UTF_8)
        assertFalse(encoded.contains("temp-song"))
        assertFalse(encoded.contains("temp-lyrics"))

        val restored = MusicScanCacheCodec.decode(encoded, "10")
        assertNotNull(restored)
        assertEquals("11", restored!!.tracks.single().id)
        assertEquals("Album", restored.tracks.single().album)
        assertEquals(3, restored.folders)
        assertEquals(8, restored.files)
        assertEquals(2, restored.encrypted)
        assertEquals("", restored.tracks.single().file.downloadUrl)
        assertEquals("", restored.tracks.single().lrc?.downloadUrl)
        assertNull(MusicScanCacheCodec.decode(encoded, "20"))
    }
}
