package com.cloud123.app.ui.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerDecoderAndAudioTest {
    @Test fun recognizesDolbyDtsAndLosslessAudioCodecs() {
        assertEquals("Dolby TrueHD + Dolby Atmos", audioCodecDisplayName("mlpa", "audio/true-hd", "English Dolby TrueHD + Dolby Atmos"))
        assertEquals("Dolby TrueHD", audioCodecDisplayName("mlpa", "audio/true-hd"))
        assertEquals("Dolby Digital Plus + Dolby Atmos", audioCodecDisplayName("ec-3", "audio/eac3-joc"))
        assertEquals("Dolby Digital Plus", audioCodecDisplayName("ec-3", "audio/eac3"))
        assertEquals("Dolby Digital", audioCodecDisplayName("ac-3", "audio/ac3"))
        assertEquals("DTS-HD", audioCodecDisplayName("dtsh", "audio/vnd.dts.hd"))
        assertEquals("DTS", audioCodecDisplayName("dtsc", "audio/vnd.dts"))
        assertEquals("FLAC", audioCodecDisplayName("flac", "audio/flac"))
        assertEquals("Opus", audioCodecDisplayName("opus", "audio/opus"))
        assertEquals("AAC", audioCodecDisplayName("mp4a.40.2", "audio/mp4a-latm"))
    }

    @Test fun formatsRichAudioTrackTitlesAndMediaInfoTags() {
        assertEquals(
            "English Dolby TrueHD + Dolby Atmos 7.1 (默认)",
            formatAudioTrackTitle(
                formatLabel = "English Dolby TrueHD + Dolby Atmos",
                language = "eng",
                codecs = "mlpa",
                mime = "audio/true-hd",
                channelCount = 8,
                isDefault = true,
                fallbackIndex = 1,
            ),
        )
        assertEquals(
            "德语 Dolby TrueHD 7.1",
            formatAudioTrackTitle(
                formatLabel = null,
                language = "deu",
                codecs = "mlpa",
                mime = "audio/true-hd",
                channelCount = 8,
                isDefault = false,
                fallbackIndex = 2,
            ),
        )
        assertEquals("81.1 Mbps", formatBitrateTag(81_100))
        assertEquals("23.98 fps", formatExactFpsTag(23.976f))
        assertEquals("24 fps", formatExactFpsTag(24f))
        assertEquals("1h 32m", formatDurationHuman((92 * 60 + 9) * 1000L))
        assertEquals(
            listOf("Dolby Vision", "HDR10"),
            hdrBadgesOf("video/dolby-vision", "dvhe.07.06", C.COLOR_TRANSFER_ST2084),
        )
        assertEquals(
            listOf("HLG"),
            hdrBadgesOf("video/hevc", "hev1", C.COLOR_TRANSFER_HLG),
        )
    }

    @Test fun stereoDownmixAndBoostSupportAllChannelCountsWithoutError() {
        for (ch in 1..8) {
            val downmix = buildStereoDownmixMatrix(ch)
            assertEquals(ch, downmix.inputChannelCount)
            assertEquals(if (ch == 1) 1 else 2, downmix.outputChannelCount)

            val passthrough = buildIdentityMixingMatrix(ch)
            assertEquals(ch, passthrough.inputChannelCount)
            assertEquals(ch, passthrough.outputChannelCount)
            assertTrue(passthrough.isIdentity)
        }

        val boostedDownmix = buildPlayerMixingMatrices(stereoDownmix = true, audioBoostPercent = 150)
        assertEquals(8, boostedDownmix.size)
        for ((index, matrix) in boostedDownmix.withIndex()) {
            val ch = index + 1
            assertEquals(ch, matrix.inputChannelCount)
            assertEquals(if (ch == 1) 1 else 2, matrix.outputChannelCount)
        }
        assertEquals(1.5f, boostedDownmix[0].getMixingCoefficient(0, 0), 0.001f)
        assertEquals(1.5f, boostedDownmix[1].getMixingCoefficient(0, 0), 0.001f)
        assertEquals(1.5f, boostedDownmix[1].getMixingCoefficient(1, 1), 0.001f)

        val passthroughAll = buildPlayerMixingMatrices(stereoDownmix = false, audioBoostPercent = 100)
        for ((index, matrix) in passthroughAll.withIndex()) {
            val ch = index + 1
            assertEquals(ch, matrix.inputChannelCount)
            assertEquals(ch, matrix.outputChannelCount)
            assertTrue(matrix.isIdentity)
        }
    }

    @Test fun nextLibFfmpegRendererClassesExistOnClasspath() {
        assertNotNull(Class.forName("io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory"))
        assertNotNull(Class.forName("io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer"))
        assertNotNull(Class.forName("io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer"))
        assertNotNull(Class.forName("io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary"))
    }

    @Test fun estimatesBitrateAndFrameRateWhenContainerOmitsTrackMetadata() {
        assertEquals(28_500, extractVideoBitrateKbps(28_500_000, -1, -1))
        assertEquals(15_200, extractVideoBitrateKbps(-1, 15_200_000, -1))
        assertEquals(40_000, extractVideoBitrateKbps(-1, -1, 40_000_000))
        assertEquals(0, extractVideoBitrateKbps(-1, -1, -1))

        val (exactKbps, exactEst) = effectiveBitrateKbps(22_400, 10_000_000_000L, 3_600_000L)
        assertEquals(22_400, exactKbps)
        assertEquals(false, exactEst)

        // ~12.78 GB over 52 minutes ≈ 35.1 Mbps total average bitrate
        val (estKbps, isEst) = effectiveBitrateKbps(0, 13_722_419_200L, 52 * 60 * 1000L)
        assertEquals(true, isEst)
        assertTrue(estKbps in 34_000..36_000)

        // FrameRateEstimator detects 23.976 fps and 25 fps, ignoring seek gaps
        val estimator = FrameRateEstimator(maxSamples = 16, minSamples = 8)
        var detected: Float? = null
        var pts = 0L
        repeat(12) {
            detected = estimator.recordFrame(pts) ?: detected
            pts += 41_708L // 23.976 fps
        }
        assertEquals(23.976f, detected!!, 0.01f)

        // Simulate seek jump > 250ms then 25 fps playback
        val est25 = FrameRateEstimator(maxSamples = 16, minSamples = 8)
        var fps25: Float? = null
        pts = 10_000_000L
        repeat(4) {
            est25.recordFrame(pts)
            pts += 40_000L
        }
        // Backward jump resets window
        pts = 1_000_000L
        repeat(12) {
            fps25 = est25.recordFrame(pts) ?: fps25
            pts += 40_000L
        }
        assertEquals(25f, fps25!!, 0.01f)
    }

    @Test fun matchesTargetSubtitleByExactIdPrefixedIdOrExternalLabel() {
        val exact = TrackOption("online-abcd1234", "SubA", "外挂字幕", C.TRACK_TYPE_TEXT, 2, 0, "zh", false, external = true)
        val prefixed = TrackOption("1/online-ef012345", "SubB", "外挂字幕", C.TRACK_TYPE_TEXT, 3, 0, "zh", false, external = true)
        val hashSub = TrackOption("text-4-0", "02DB221004D5E200057EA5F20F318A9A3036BBD", "外挂字幕", C.TRACK_TYPE_TEXT, 4, 0, "zh", false, external = true)
        val options = listOf(exact, prefixed, hashSub)

        assertEquals(exact, findTargetSubtitleTrack(options, "online-abcd1234", "Other"))
        assertEquals(prefixed, findTargetSubtitleTrack(options, "online-ef012345", "Other"))
        assertEquals(hashSub, findTargetSubtitleTrack(options, "online-99999999", "02DB221004D5E200057EA5F20F318A9A3036BBD"))
    }

    @Test fun realtimeSpeedMeterComputesBytesPerSecondAndDecaysToZeroWhenIdle() {
        val meter = RealtimeSpeedMeter()
        meter.addBytes(1024L)
        assertEquals(0L, meter.sampleBytesPerSecond(1_000L))

        meter.addBytes(2_000_000L)
        meter.addBytes(500_000L)
        assertEquals(2_500_000L, meter.sampleBytesPerSecond(2_000L))

        // No traffic in next second decays cleanly to 0 instead of staying frozen
        assertEquals(0L, meter.sampleBytesPerSecond(3_000L))

        // 2-second interval scales accurately
        meter.addBytes(4_000_000L)
        assertEquals(2_000_000L, meter.sampleBytesPerSecond(5_000L))

        meter.addBytes(999_999L)
        meter.reset()
        assertEquals(0L, meter.sampleBytesPerSecond(6_000L))
    }

    @Test fun playerUiResetClearsTrackCountsAndAudioDecoderFallbackIsAccurate() {
        val ui = PlayerUi()
        ui.videoTrackCount = 1
        ui.audioTrackCount = 3
        ui.subtitleTrackCount = 5
        ui.reset()
        assertEquals(0, ui.videoTrackCount)
        assertEquals(0, ui.audioTrackCount)
        assertEquals(0, ui.subtitleTrackCount)

        assertEquals("系统解码", audioDecoderDisplayLabel("", ffmpegPrefer = false))
        assertEquals("FFmpeg 软解", audioDecoderDisplayLabel("", ffmpegPrefer = true))
        assertEquals("FFmpeg 软解", audioDecoderDisplayLabel("c2.ffmpeg.aac.decoder", ffmpegPrefer = false))
        assertEquals("系统软解", audioDecoderDisplayLabel("c2.android.aac.decoder", ffmpegPrefer = false))
    }
}
