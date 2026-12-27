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

    @Test fun hlsDetectionAndBaiduAttemptOrdering() {
        assertTrue(MediaSourceRepository.isHlsUrl("https://pan.baidu.com/api/streaming?path=%2Fa.mp4&type=M3U8_AUTO_1080"))
        assertTrue(MediaSourceRepository.isHlsUrl("https://cdn.example/video/index.m3u8?token=abc#frag"))
        assertFalse(MediaSourceRepository.isHlsUrl("https://d1.baidupcs.com/file/video.mkv?sign=123"))

        val urls = listOf(
            "https://d1.baidupcs.com/file/a",
            "https://d1.baidupcs.com/file/a?copy=2",
            "https://d.pcs.baidu.com/file/b",
            "https://pan.baidu.com/api/streaming?path=%2Fa.mp4&type=M3U8_AUTO_1080",
            "https://pan.baidu.com/api/streaming?path=%2Fa.mp4&type=M3U8_AUTO_720",
            "https://d1.baidupcs.com/file/a",
        )
        val baiduAttempts = MediaSourceRepository.buildPlaybackAttempts(urls, com.cloud123.app.core.CloudProvider.BAIDU)
        assertEquals(6, baiduAttempts.size)
        // dlink 优先 pan.baidu.com -> NetdiskUA -> 浏览器 UA
        assertEquals("https://d.pcs.baidu.com/file/b", baiduAttempts[0].url)
        assertEquals(com.cloud123.app.core.BaiduConfig.PAN_USER_AGENT, baiduAttempts[0].baiduUserAgentOverride)
        assertEquals("https://d.pcs.baidu.com/file/b", baiduAttempts[1].url)
        assertNull(baiduAttempts[1].baiduUserAgentOverride)
        assertEquals("https://d.pcs.baidu.com/file/b", baiduAttempts[2].url)
        assertEquals(com.cloud123.app.core.BaiduConfig.USER_AGENT, baiduAttempts[2].baiduUserAgentOverride)
        // 其他 CDN 节点按 host+path 去重，不会重复建播放器
        assertEquals("https://d1.baidupcs.com/file/a", baiduAttempts[3].url)
        assertNull(baiduAttempts[3].baiduUserAgentOverride)
        // 最后切 HLS 云端转码流
        assertTrue(MediaSourceRepository.isHlsUrl(baiduAttempts[4].url))
        assertNull(baiduAttempts[4].baiduUserAgentOverride)
        assertTrue(baiduAttempts[5].url.contains("M3U8_AUTO_720"))

        val otherAttempts = MediaSourceRepository.buildPlaybackAttempts(urls, com.cloud123.app.core.CloudProvider.CLOUD123)
        assertEquals(5, otherAttempts.size)
        assertTrue(otherAttempts.all { it.baiduUserAgentOverride == null })

        assertTrue(MediaSourceRepository.isRetryablePlaybackErrorCode(2004)) // HTTP bad status
        assertTrue(MediaSourceRepository.isRetryablePlaybackErrorCode(3002)) // manifest malformed
        assertFalse(MediaSourceRepository.isRetryablePlaybackErrorCode(4003)) // decoder failed

        val src = MediaSource("https://a", emptyList(), emptyList(), 0, fallbackUrls = listOf("https://a", "https://b"))
        assertEquals(listOf("https://a", "https://b"), src.allUrls())
    }

}
