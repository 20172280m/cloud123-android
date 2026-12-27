package com.cloud123.app.ui.player

import androidx.media3.common.C
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionSupportTest {

    @Test
    fun parseProfileIdentifiesProfile5AndOtherVariants() {
        assertEquals(DolbyVisionProfile.PROFILE_5, DolbyVisionSupport.parseProfile("video/dolby-vision", "dvhe.05.06"))
        assertEquals(DolbyVisionProfile.PROFILE_5, DolbyVisionSupport.parseProfile("video/hevc", "dvh1.05.09"))
        assertEquals(DolbyVisionProfile.PROFILE_5, DolbyVisionSupport.parseProfile("video/av01", "dav1.05.01"))
        assertEquals(DolbyVisionProfile.PROFILE_5, DolbyVisionSupport.parseProfile("video/dolby-vision", "dvhe.5.06"))
        assertEquals(DolbyVisionProfile.OTHER, DolbyVisionSupport.parseProfile("video/dolby-vision", "dvhe.08.06"))
        assertEquals(DolbyVisionProfile.OTHER, DolbyVisionSupport.parseProfile("video/hevc", "dvh1.07.06"))
        assertEquals(DolbyVisionProfile.OTHER, DolbyVisionSupport.parseProfile("video/dolby-vision", null))
        assertEquals(DolbyVisionProfile.NONE, DolbyVisionSupport.parseProfile("video/hevc", "hvc1.2.4.L153.B0"))
        assertEquals(DolbyVisionProfile.NONE, DolbyVisionSupport.parseProfile("video/avc", "avc1.640028"))
        assertEquals(DolbyVisionProfile.NONE, DolbyVisionSupport.parseProfile(null, null))
    }

    @Test
    fun shaderAppliesOnlyForProfile5WithoutDvDecoderAndWhenEnabled() {
        assertTrue(DolbyVisionSupport.shouldApplyProfile5Shader(DolbyVisionProfile.PROFILE_5, false, true))
        assertFalse(DolbyVisionSupport.shouldApplyProfile5Shader(DolbyVisionProfile.PROFILE_5, true, true))
        assertFalse(DolbyVisionSupport.shouldApplyProfile5Shader(DolbyVisionProfile.PROFILE_5, false, false))
        assertFalse(DolbyVisionSupport.shouldApplyProfile5Shader(DolbyVisionProfile.OTHER, false, true))
        assertFalse(DolbyVisionSupport.shouldApplyProfile5Shader(DolbyVisionProfile.NONE, false, true))
    }

    @Test
    fun lumaWeightsAndRangeSelectionMatchStandards() {
        assertArrayEquals(floatArrayOf(0.2627f, 0.6780f, 0.0593f), DolbyVisionSupport.lumaWeightsForColorSpace(C.COLOR_SPACE_BT2020), 1e-6f)
        assertArrayEquals(floatArrayOf(0.2126f, 0.7152f, 0.0722f), DolbyVisionSupport.lumaWeightsForColorSpace(C.COLOR_SPACE_BT709), 1e-6f)
        assertArrayEquals(floatArrayOf(0.2990f, 0.5870f, 0.1140f), DolbyVisionSupport.lumaWeightsForColorSpace(C.COLOR_SPACE_BT601), 1e-6f)
        assertTrue(DolbyVisionSupport.isLimitedRange(C.COLOR_RANGE_LIMITED))
        assertFalse(DolbyVisionSupport.isLimitedRange(C.COLOR_RANGE_FULL))
    }

    @Test
    fun neutralIptMapsToEqualRgbChannels() {
        fun mul(m: FloatArray, v: FloatArray): FloatArray = floatArrayOf(
            m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
            m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
            m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
        )
        val lms = mul(DolbyVisionSupport.IPT_TO_LMS_ROWS, floatArrayOf(0.5f, 0f, 0f))
        assertEquals(0.5f, lms[0], 1e-5f)
        assertEquals(0.5f, lms[1], 1e-5f)
        assertEquals(0.5f, lms[2], 1e-5f)

        val bt2020 = mul(DolbyVisionSupport.LMS_TO_BT2020_ROWS, floatArrayOf(1f, 1f, 1f))
        val bt709 = mul(DolbyVisionSupport.BT2020_TO_BT709_ROWS, bt2020)
        assertEquals(1f, bt709[0], 1e-4f)
        assertEquals(1f, bt709[1], 1e-4f)
        assertEquals(1f, bt709[2], 1e-4f)
    }

    @Test
    fun inferProfileDetectsStrippedDolbyVisionContainersWithoutFalsePositives() {
        assertEquals(
            DolbyVisionProfile.PROFILE_5,
            DolbyVisionSupport.inferProfile("video/hevc", null, "4KHQ_DV_DTS&DDP&AAC.mp4", C.COLOR_TRANSFER_SDR),
        )
        assertEquals(
            DolbyVisionProfile.PROFILE_5,
            DolbyVisionSupport.inferProfile("video/hevc", "hvc1.2.4", "Movie.2026.2160p.DoVi.mp4", C.COLOR_TRANSFER_SDR, C.COLOR_SPACE_BT2020, C.COLOR_RANGE_FULL),
        )
        assertEquals(
            DolbyVisionProfile.NONE,
            DolbyVisionSupport.inferProfile("video/hevc", null, "Movie.2026.2160p.DV.HDR10.mp4", C.COLOR_TRANSFER_ST2084),
        )
        assertEquals(
            DolbyVisionProfile.NONE,
            DolbyVisionSupport.inferProfile("video/hevc", null, "DVD_Rip_Adventure.mp4", C.COLOR_TRANSFER_SDR),
        )
        assertEquals(
            DolbyVisionProfile.NONE,
            DolbyVisionSupport.inferProfile("video/hevc", null, "VID20261223145650.mp4", C.COLOR_TRANSFER_SDR),
        )
    }
}
