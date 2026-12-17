package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class MediaSourceRepositoryTest {
    @Test fun acceptsOnlyNetworkMediaUrls() {
        assertFalse(MediaSourceRepository.isDirectMediaUrl(""))
        assertFalse(MediaSourceRepository.isDirectMediaUrl("file:///etc/passwd"))
        assertFalse(MediaSourceRepository.isDirectMediaUrl("relative/video.mp4"))
        assertTrue(MediaSourceRepository.isDirectMediaUrl("https://cdn.example/a.mp4#"))
    }
    @Test fun rejectsThumbnailQueryAtAnyPosition() {
        assertFalse(MediaSourceRepository.isDirectMediaUrl("https://cdn.example/video?trade_key=123"))
        assertFalse(MediaSourceRepository.isDirectMediaUrl("https://cdn.example/video?w=300&trade_key=123"))
        assertFalse(MediaSourceRepository.isDirectMediaUrl("https://cdn.example/video_24_24"))
        assertTrue(MediaSourceRepository.isDirectMediaUrl("https://cdn.example/video?token=123"))
    }
    @Test fun naturalEpisodeOrder() {
        assertTrue(MediaSourceRepository.compareEpisodeNames("E2.mkv", "E10.mkv") < 0)
        assertTrue(MediaSourceRepository.compareEpisodeNames("E10.mkv", "E2.mkv") > 0)
    }
    @Test fun refreshedPlaybackCandidatesSkipPreviouslyTriedUrls() {
        assertEquals(
            listOf("https://cdn.example/new", "https://dispatch.example/new"),
            MediaSourceRepository.newPlaybackCandidates(
                listOf("https://cdn.example/expired", "https://cdn.example/old"),
                listOf("https://cdn.example/expired", "https://cdn.example/new", "https://dispatch.example/new"),
            ),
        )
    }

}
