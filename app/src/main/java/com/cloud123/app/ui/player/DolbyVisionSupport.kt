package com.cloud123.app.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

enum class DolbyVisionProfile {
    NONE,
    PROFILE_5,
    OTHER,
}

/** 杜比视界识别、解码器能力判定与 Profile 5 色彩校正参数工具。 */
object DolbyVisionSupport {
    private val profile5Regex = Regex("""(?i)\b(?:dvhe|dvh1|dav1|dva1)\.0?5(?:\.|$)""")
    private val anyDvCodecRegex = Regex("""(?i)\b(?:dvhe|dvh1|dav1|dva1)\.""")
    private val fileNameDvRegex = Regex("""(?i)(?:^|[._\s\-\[(])(?:dv|dovi|dolby[._\s-]?vision|杜比视界)(?:$|[._\s\-\])])""")

    fun parseProfile(mimeType: String?, codecs: String?): DolbyVisionProfile {
        val m = mimeType.orEmpty().lowercase()
        val c = codecs.orEmpty().lowercase()
        if (profile5Regex.containsMatchIn(c)) return DolbyVisionProfile.PROFILE_5
        if ("dolby-vision" in m || anyDvCodecRegex.containsMatchIn(c)) return DolbyVisionProfile.OTHER
        return DolbyVisionProfile.NONE
    }

    /**
     * 部分混流/转封文件（尤其是百度网盘直链或非标准 MP4/MKV）缺失 `dvcC`/`dvvC` 盒或 `codecs` 字段，
     * Media3 会上报 `video/hevc` + `codecs=null`，但解码器仍按 IPTPQc2 输出偏紫/偏绿画面。
     * 当文件名显式包含 DV/DoVi 标记、且非 HDR10(PQ)/HLG、且设备无原生杜比视界解码器时，
     * 视为疑似 Profile 5 并允许自动开启色彩校正（仍可通过提示条一键关闭）。
     */
    fun inferProfile(
        mimeType: String?,
        codecs: String?,
        fileName: String?,
        colorTransfer: Int,
        colorSpace: Int = C.COLOR_SPACE_BT2020,
        colorRange: Int = C.COLOR_RANGE_FULL,
    ): DolbyVisionProfile {
        val direct = parseProfile(mimeType, codecs)
        if (direct != DolbyVisionProfile.NONE) return direct
        val m = mimeType.orEmpty().lowercase()
        if ("hevc" !in m && "h265" !in m) return DolbyVisionProfile.NONE
        if (colorTransfer == C.COLOR_TRANSFER_ST2084 || colorTransfer == C.COLOR_TRANSFER_HLG) {
            return DolbyVisionProfile.NONE
        }
        val nameHintsDv = !fileName.isNullOrBlank() && fileNameDvRegex.containsMatchIn(fileName)
        if (nameHintsDv && codecs.isNullOrBlank()) {
            return DolbyVisionProfile.PROFILE_5
        }
        // 未标注 DV 但明确出现 Full-Range BT.2020 + 非 PQ/HLG 时，仅在文件名含 DV 提示时启用，避免误伤普通 SDR。
        if (nameHintsDv && colorSpace == C.COLOR_SPACE_BT2020 && colorRange == C.COLOR_RANGE_FULL) {
            return DolbyVisionProfile.PROFILE_5
        }
        return DolbyVisionProfile.NONE
    }

    /**
     * 软解模式下也保留硬件 `video/dolby-vision` 解码器（当不存在任何软解 DV 解码器时），
     * 避免支持杜比视界的真机在切到软解后误退化为普通 HEVC 导致 Profile 5 偏紫/偏绿。
     */
    @OptIn(UnstableApi::class)
    fun filterDecodersForSoftwareMode(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> {
        val all = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        val sw = all.filter { !it.hardwareAccelerated }
        if (sw.isEmpty() && mimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true)) {
            return all
        }
        return sw
    }

    @OptIn(UnstableApi::class)
    fun hasDolbyVisionDecoder(): Boolean = runCatching {
        MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).isNotEmpty()
    }.getOrDefault(false)

    fun shouldApplyProfile5Shader(
        profile: DolbyVisionProfile,
        hasDvDecoder: Boolean,
        correctionEnabled: Boolean,
    ): Boolean = correctionEnabled && profile == DolbyVisionProfile.PROFILE_5 && !hasDvDecoder

    /**
     * 计算将 SurfaceTexture 误按 YCbCr→RGB 展开后的颜色还原为 `(I, P, T)` 所需的参数。
     * 返回 `[kr, kg, kb]`（默认采用 BT.2020 NCL，若明确为 BT.709 / BT.601 则使用对应系数）。
     */
    fun lumaWeightsForColorSpace(colorSpace: Int): FloatArray = when (colorSpace) {
        C.COLOR_SPACE_BT709 -> floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        C.COLOR_SPACE_BT601 -> floatArrayOf(0.2990f, 0.5870f, 0.1140f)
        else -> floatArrayOf(0.2627f, 0.6780f, 0.0593f) // BT.2020 NCL
    }

    fun isLimitedRange(colorRange: Int): Boolean = colorRange == C.COLOR_RANGE_LIMITED

    /**
     * 单元测试与着色器共用的纯 CPU 参考矩阵（行主序 3x3）：
     * libplacebo `pl_ipt_ipt2lms`（Ebner & Fairchild IPT → L'M'S'）。
     */
    val IPT_TO_LMS_ROWS: FloatArray = floatArrayOf(
        1.0f, 0.09756893f, 0.20522643f,
        1.0f, -0.11387649f, 0.13321716f,
        1.0f, 0.03261511f, -0.67688718f,
    )

    /**
     * libplacebo `pl_ipt_lms2rgb(BT.2020)`（与 `pl_ipt_ipt2lms` 及 4% crosstalk HPE 配对）。
     */
    val LMS_TO_BT2020_ROWS: FloatArray = floatArrayOf(
        3.436815f, -2.506774f, 0.069952f,
        -0.791058f, 1.983602f, -0.192545f,
        -0.025727f, -0.099142f, 1.124874f,
    )

    /** ITU-R BT.2020 → BT.709 线性色域矩阵。 */
    val BT2020_TO_BT709_ROWS: FloatArray = floatArrayOf(
        1.660491f, -0.587641f, -0.072850f,
        -0.124550f, 1.132900f, -0.008349f,
        -0.018151f, -0.100579f, 1.118730f,
    )
}
