package com.cloud123.app.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/** 播放页浮层面板：同一时刻只允许一个展开。 */
enum class PlayerMenu {
    NONE,
    SPEED,
    SUBTITLE,
    AUDIO,
    VARIANT,
    EPISODES,
    DECODE,
    SCALE,
    CAST,
    PLAY_MODE,
    SLEEP,
    INTRO_OUTRO_QUICK,
    INTRO_OUTRO,
    MEDIA_INFO,
    SETTINGS,
}

/** 一条可选轨道：音频 / 字幕共用。 */
data class TrackOption(
    val id: String,
    val label: String,
    val detail: String,
    val type: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String,
    val selected: Boolean,
    val external: Boolean,
    val mime: String = "",
    val codecs: String = "",
    val channelCount: Int = 0,
    val sampleRate: Int = 0,
    val isDefault: Boolean = false,
    val supported: Boolean = true,
)

data class CueLine(val text: String)

data class RenderedSubtitleCue(
    val primaryText: String,
    val secondaryText: String = "",
)

/** 手势 HUD：亮度 / 音量 / 进度共用一张卡片。 */
data class HudState(
    val kind: String = "",
    val value: Float = 0f,
    val text: String = "",
    val detail: String = "",
    val direction: Int = 1,
)

/** 播放页高频状态（Compose 观察）。 */
class PlayerUi {
    var loading by mutableStateOf(true)
    var error by mutableStateOf("")
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var completed by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var speed by mutableStateOf(1f)
    var videoWidth by mutableStateOf(0)
    var videoHeight by mutableStateOf(0)
    var videoPixelWidthHeightRatio by mutableStateOf(1f)
    var videoRotationDegrees by mutableStateOf(0)
    var bitrateKbps by mutableStateOf(0)
    var frameRate by mutableStateOf(0f)
    var videoCodec by mutableStateOf("")
    var audioCodec by mutableStateOf("")
    var audioChannels by mutableStateOf(0)
    var audioSampleRate by mutableStateOf(0)
    var container by mutableStateOf("")
    var pixelFormat by mutableStateOf("")
    var hdrFormats by mutableStateOf<List<String>>(emptyList())
    var videoDecoderName by mutableStateOf("")
    var audioDecoderName by mutableStateOf("")
    var audioTracks by mutableStateOf<List<TrackOption>>(emptyList())
    var subtitleTracks by mutableStateOf<List<TrackOption>>(emptyList())
    var cues by mutableStateOf<List<CueLine>>(emptyList())
    var bandwidth by mutableStateOf(0L)
    var audioTrackCount by mutableStateOf(0)
    var subtitleTrackCount by mutableStateOf(0)
    var videoTrackCount by mutableStateOf(0)

    val controlsEnabled: Boolean
        get() = !loading && error.isEmpty() && (playing || paused || completed)

    fun reset() {
        loading = true
        error = ""
        playing = false
        buffering = false
        paused = false
        completed = false
        durationMs = 0
        positionMs = 0
        bufferedMs = 0
        speed = 1f
        videoWidth = 0
        videoHeight = 0
        videoPixelWidthHeightRatio = 1f
        videoRotationDegrees = 0
        bitrateKbps = 0
        frameRate = 0f
        videoCodec = ""
        container = ""
        pixelFormat = ""
        audioCodec = ""
        audioChannels = 0
        audioSampleRate = 0
        hdrFormats = emptyList()
        videoDecoderName = ""
        audioDecoderName = ""
        audioTracks = emptyList()
        subtitleTracks = emptyList()
        cues = emptyList()
        bandwidth = 0L
        videoTrackCount = 0
        audioTrackCount = 0
        subtitleTrackCount = 0
    }
}

fun formatClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0) / 1000).toInt()
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

fun formatClockHint(ms: Long): String = formatClock(ms)

fun seekPreview(baseMs: Long, positionMs: Long, durationMs: Long): HudState {
    val target = positionMs.coerceIn(0L, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
    val seconds = (target - baseMs) / 1000
    val delta = when {
        seconds > 0 -> "+" + seconds + "s"
        seconds < 0 -> "−" + -seconds + "s"
        else -> ""
    }
    return HudState(kind = "seek", text = formatClock(target), detail = delta,
        value = if (durationMs > 0) target.toFloat() / durationMs else 0f,
        direction = if (target >= baseMs) 1 else -1)
}

fun formatSpeedValue(speed: Float): String {
    return if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0" else speed.toString().trimEnd('0').trimEnd('.')
}

fun speedMenuLabel(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0" else speed.toString()
    return if (speed == 1f) "${text}x（正常）" else "${text}x"
}

fun speedChipLabel(speed: Float): String = "${formatSpeedValue(speed)}x"

/** 进度条常显时的时间/剩余时间文案。 */
fun tailTimeText(positionMs: Long, durationMs: Long, remaining: Boolean): String {
    if (!remaining) return formatClock(durationMs)
    return "-${formatClock((durationMs - positionMs).coerceAtLeast(0))}"
}

internal fun subtitleSelectionIndex(tracks: List<TrackOption>, disabled: Boolean): Int =
    if (disabled) -1 else tracks.indexOfFirst { it.selected }

internal fun containerTagOf(containerMime: String, fileName: String): String {
    val mime = containerMime.lowercase(java.util.Locale.ROOT)
    val fromMime = when {
        "matroska" in mime || "mkv" in mime -> "MKV"
        "mp4" in mime || "m4v" in mime -> "MP4"
        "quicktime" in mime -> "MOV"
        "webm" in mime -> "WEBM"
        "mp2t" in mime || "mpegts" in mime -> "TS"
        "flv" in mime -> "FLV"
        "avi" in mime || "msvideo" in mime -> "AVI"
        else -> ""
    }
    if (fromMime.isNotEmpty()) return fromMime
    return fileName.substringAfterLast('.', "").uppercase(java.util.Locale.ROOT)
        .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
        .orEmpty()
}

internal fun videoCodecTagOf(codecs: String): String {
    val value = codecs.lowercase(java.util.Locale.ROOT)
    return when {
        value.startsWith("avc") || value.startsWith("h264") -> "H264"
        value.startsWith("hev") || value.startsWith("hvc") || value.startsWith("h265") -> "H265"
        value.startsWith("av01") -> "AV1"
        value.startsWith("vp09") || value.startsWith("vp9") -> "VP9"
        value.startsWith("vp08") || value.startsWith("vp8") -> "VP8"
        else -> ""
    }
}

/** 底部左下角技术参数摘要，对齐 `EXO  MKV  36.1 Mbps  24 fps` 紧凑风格。 */
internal fun playerTechSummary(ui: PlayerUi, fileName: String, hwdec: Boolean): String {
    val parts = mutableListOf(if (hwdec) "EXO" else "EXO·SW")
    containerTagOf(ui.container, fileName).takeIf { it.isNotEmpty() }?.let { parts += it }
    if (ui.bitrateKbps >= 1000) {
        parts += java.lang.String.format(java.util.Locale.US, "%.1f Mbps", ui.bitrateKbps / 1000f)
    } else if (ui.bitrateKbps > 0) {
        parts += "${ui.bitrateKbps} kbps"
    } else {
        videoCodecTagOf(ui.videoCodec).takeIf { it.isNotEmpty() }?.let { parts += it }
    }
    if (ui.frameRate > 0f) {
        val rounded = ui.frameRate.roundToInt()
        parts += if (abs(ui.frameRate - rounded) < 0.05f) {
            "$rounded fps"
        } else {
            java.lang.String.format(java.util.Locale.US, "%.2f fps", ui.frameRate)
        }
    }
    return parts.joinToString("  ")
}

internal fun audioCodecDisplayName(codecs: String, mime: String, labelHint: String = ""): String {
    val c = codecs.lowercase(java.util.Locale.ROOT)
    val m = mime.lowercase(java.util.Locale.ROOT)
    val h = labelHint.lowercase(java.util.Locale.ROOT)
    return when {
        "truehd" in h || "true-hd" in m || c.startsWith("mlpa") || "mlp" in m ->
            if ("atmos" in h) "Dolby TrueHD + Dolby Atmos" else "Dolby TrueHD"
        "eac3-joc" in m || ("eac3" in m && "atmos" in h) || ("ec-3" in c && "atmos" in h) ->
            "Dolby Digital Plus + Dolby Atmos"
        "eac3" in m || c.startsWith("ec-3") || "ec-3" in c -> "Dolby Digital Plus"
        "ac3" in m || c.startsWith("ac-3") || "ac-3" in c -> "Dolby Digital"
        "dts.uhd" in m || "dtsx" in c || "dts:x" in h -> "DTS:X"
        "dts.hd" in m || "dtsh" in c || "dtsl" in c || "dts-hd" in h -> "DTS-HD"
        "dts" in m || c.startsWith("dts") -> "DTS"
        "flac" in m || c.startsWith("flac") -> "FLAC"
        "alac" in m || c.startsWith("alac") -> "ALAC"
        "opus" in m || c.startsWith("opus") -> "Opus"
        "vorbis" in m || c.startsWith("vorbis") -> "Vorbis"
        "mp4a" in m || c.startsWith("mp4a") || "aac" in m -> "AAC"
        "mpeg" in m || c.startsWith("mp3") || c.startsWith(".mp3") -> "MP3"
        "wma" in m || c.startsWith("wma") -> "WMA"
        "raw" in m || "lpcm" in h || "pcm" in m -> "PCM"
        c.isNotBlank() -> c.substringBefore('.').uppercase(java.util.Locale.ROOT)
        m.startsWith("audio/") -> m.removePrefix("audio/").uppercase(java.util.Locale.ROOT)
        else -> ""
    }
}

internal fun channelLayoutLabel(channelCount: Int): String = when (channelCount) {
    1 -> "1.0"
    2 -> "2.0"
    3 -> "2.1"
    4 -> "4.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> if (channelCount > 0) "${channelCount}ch" else ""
}

internal fun playerLanguageDisplay(code: String?): String {
    val raw = code.orEmpty().trim()
    if (raw.isEmpty() || raw.equals("und", ignoreCase = true)) return "未标注"
    val norm = raw.lowercase(java.util.Locale.ROOT).replace('_', '-')
    return when {
        norm == "zh" || norm == "chi" || norm == "zho" || norm == "cn" || norm == "cmn" ||
            norm.startsWith("zh-") -> when {
            "hant" in norm || "tw" in norm || "hk" in norm -> "繁体中文"
            "hans" in norm || "cn" in norm -> "简体中文"
            else -> "中文"
        }
        norm == "en" || norm == "eng" || norm.startsWith("en-") -> "英语"
        norm == "ja" || norm == "jpn" || norm.startsWith("ja-") -> "日语"
        norm == "ko" || norm == "kor" || norm.startsWith("ko-") -> "韩语"
        norm == "de" || norm == "deu" || norm == "ger" || norm.startsWith("de-") -> "德语"
        norm == "fr" || norm == "fra" || norm == "fre" || norm.startsWith("fr-") -> "法语"
        norm == "es" || norm == "spa" || norm.startsWith("es-") -> "西班牙语"
        norm == "ru" || norm == "rus" || norm.startsWith("ru-") -> "俄语"
        norm == "it" || norm == "ita" || norm.startsWith("it-") -> "意大利语"
        norm == "yue" || "cantonese" in norm -> "粤语"
        else -> raw
    }
}

internal fun formatAudioTrackTitle(
    formatLabel: String?,
    language: String?,
    codecs: String?,
    mime: String?,
    channelCount: Int,
    isDefault: Boolean,
    fallbackIndex: Int,
): String {
    val rawLabel = formatLabel.orEmpty().trim()
    val codec = audioCodecDisplayName(codecs.orEmpty(), mime.orEmpty(), rawLabel)
    val channels = channelLayoutLabel(channelCount)
    val langName = playerLanguageDisplay(language)
    val base = if (rawLabel.isNotBlank() && !rawLabel.equals("und", ignoreCase = true)) {
        val lower = rawLabel.lowercase(java.util.Locale.ROOT)
        buildString {
            append(rawLabel)
            if (codec.isNotEmpty() && codec.lowercase(java.util.Locale.ROOT) !in lower &&
                !("truehd" in lower && "truehd" in codec.lowercase(java.util.Locale.ROOT)) &&
                !("atmos" in lower && "atmos" in codec.lowercase(java.util.Locale.ROOT))
            ) {
                append(" ")
                append(codec)
            }
            if (channels.isNotEmpty() && channels !in lower) {
                append(" ")
                append(channels)
            }
        }
    } else {
        listOfNotNull(
            langName.takeIf { it != "未标注" } ?: "音轨 $fallbackIndex",
            codec.takeIf { it.isNotEmpty() },
            channels.takeIf { it.isNotEmpty() },
        ).joinToString(" ")
    }
    return if (isDefault && "(默认)" !in base) "$base (默认)" else base
}

internal fun formatBitrateTag(bitrateKbps: Int): String = when {
    bitrateKbps >= 1000 -> java.lang.String.format(java.util.Locale.US, "%.1f Mbps", bitrateKbps / 1000f)
    bitrateKbps > 0 -> "$bitrateKbps kbps"
    else -> ""
}

internal fun formatExactFpsTag(frameRate: Float): String {
    if (frameRate <= 0f) return ""
    val rounded = frameRate.roundToInt()
    return if (abs(frameRate - rounded) < 0.01f) "$rounded fps"
    else java.lang.String.format(java.util.Locale.US, "%.2f fps", frameRate)
}

/**
 * 匹配待自动选中的外挂/在线字幕轨道：
 * 先精确匹配 ID，再兼容 Media3 / 提取器加前缀的 ID（如 `1/online-xxx`、`0:online-xxx`），
 * 最后回退到外挂标签名与普通标签名，防止仅依赖 ID 精确相等导致选轨失败。
 */
internal fun findTargetSubtitleTrack(
    options: List<TrackOption>,
    targetId: String?,
    targetLabel: String? = null,
): TrackOption? {
    val cleanId = targetId?.trim().orEmpty()
    val cleanLabel = targetLabel?.trim().orEmpty()
    if (cleanId.isNotEmpty()) {
        options.firstOrNull { it.id == cleanId }?.let { return it }
        options.firstOrNull { it.id.endsWith("/$cleanId") || it.id.endsWith(":$cleanId") }?.let { return it }
    }
    if (cleanLabel.isNotEmpty()) {
        options.firstOrNull { it.external && it.label == cleanLabel }?.let { return it }
        options.firstOrNull { it.label == cleanLabel }?.let { return it }
    }
    return null
}

/** 从轨道的 averageBitrate / bitrate / peakBitrate 中提取有效视频码率（kbps）。 */
internal fun extractVideoBitrateKbps(averageBitrate: Int, bitrate: Int, peakBitrate: Int): Int {
    val bps = when {
        averageBitrate > 0 -> averageBitrate
        bitrate > 0 -> bitrate
        peakBitrate > 0 -> peakBitrate
        else -> 0
    }
    return if (bps > 0) (bps / 1000).coerceAtLeast(1) else 0
}

/** 若轨道路由未携带码率（常见于 MKV Remux），退回用文件体积与时长估算总平均码率。 */
internal fun effectiveBitrateKbps(
    trackBitrateKbps: Int,
    fileSizeBytes: Long,
    durationMs: Long,
): Pair<Int, Boolean> {
    if (trackBitrateKbps > 0) return trackBitrateKbps to false
    if (fileSizeBytes > 0L && durationMs > 1_000L) {
        val kbps = (fileSizeBytes * 8.0 / (durationMs / 1000.0) / 1000.0).roundToInt()
        if (kbps > 0) return kbps to true
    }
    return 0 to false
}

/**
 * 基于连续渲染帧 PTS 差值中位数估算真实帧率，用于容器头缺失 DefaultDuration 的 MKV/Remux。
 */
internal class FrameRateEstimator(private val maxSamples: Int = 18, private val minSamples: Int = 8) {
    private val deltasUs = ArrayDeque<Long>()
    private var lastPtsUs: Long = Long.MIN_VALUE
    private var lastEmittedFps: Float = 0f

    private val standardRates = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    @Synchronized
    fun reset() {
        deltasUs.clear()
        lastPtsUs = Long.MIN_VALUE
        lastEmittedFps = 0f
    }

    @Synchronized
    fun recordFrame(presentationTimeUs: Long): Float? {
        if (presentationTimeUs < 0L) return null
        val prev = lastPtsUs
        lastPtsUs = presentationTimeUs
        if (prev == Long.MIN_VALUE) return null
        val delta = presentationTimeUs - prev
        if (delta < 0L || delta > 250_000L) {
            deltasUs.clear()
            return null
        }
        if (delta !in 5_000L..120_000L) return null
        if (deltasUs.size >= maxSamples) deltasUs.removeFirst()
        deltasUs.addLast(delta)
        if (deltasUs.size < minSamples) return null
        val sorted = deltasUs.sorted()
        val medianUs = sorted[sorted.size / 2]
        if (medianUs <= 0L) return null
        val rawFps = 1_000_000f / medianUs.toFloat()
        val snapped = standardRates.firstOrNull { abs(rawFps - it) <= 0.15f } ?: rawFps
        return if (abs(snapped - lastEmittedFps) >= 0.1f) {
            lastEmittedFps = snapped
            snapped
        } else {
            null
        }
    }
}

/**
 * 实时网络下载速率计量器（单位：字节/秒 B/s）：
 * 仅累计播放器上游 HTTP 连接实际收到的字节，按采样周期清零计算，
 * 避免 ExoPlayer onBandwidthEstimate 的 bps 单位错误和缓冲满后数值永久卡死。
 */
internal class RealtimeSpeedMeter {
    private val pendingBytes = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastSampleMs = java.util.concurrent.atomic.AtomicLong(-1L)

    fun reset() {
        pendingBytes.set(0L)
        lastSampleMs.set(-1L)
    }

    fun addBytes(bytes: Long) {
        if (bytes > 0L) pendingBytes.addAndGet(bytes)
    }

    fun sampleBytesPerSecond(nowMs: Long): Long {
        val prev = lastSampleMs.getAndSet(nowMs)
        if (prev < 0L) {
            pendingBytes.set(0L)
            return 0L
        }
        val elapsedMs = nowMs - prev
        if (elapsedMs <= 0L) return 0L
        val drained = pendingBytes.getAndSet(0L)
        return ((drained * 1000L) / elapsedMs).coerceAtLeast(0L)
    }
}

internal fun formatDurationHuman(durationMs: Long): String {
    if (durationMs <= 0L) return "未知"
    val totalMinutes = (durationMs / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        minutes > 0 -> "${minutes}m"
        else -> "${(durationMs / 1000L).coerceAtLeast(1)}s"
    }
}

internal fun hdrBadgesOf(videoMime: String?, codecs: String?, colorTransfer: Int): List<String> {
    val tags = mutableListOf<String>()
    val c = codecs.orEmpty().lowercase(java.util.Locale.ROOT)
    val m = videoMime.orEmpty().lowercase(java.util.Locale.ROOT)
    val isDolbyVision = "dolby-vision" in m || c.startsWith("dvhe") || c.startsWith("dvh1") || c.startsWith("dav1")
    if (isDolbyVision) tags += "Dolby Vision"
    // androidx.media3.common.C.COLOR_TRANSFER_ST2084 == 6, COLOR_TRANSFER_HLG == 7
    if (colorTransfer == 6) tags += "HDR10"
    else if (colorTransfer == 7) tags += "HLG"
    return tags
}

internal fun decoderDisplayLabel(decoderName: String, hwdec: Boolean): String {
    val lower = decoderName.lowercase(java.util.Locale.ROOT)
    return when {
        "ffmpeg" in lower -> "FFmpeg 软解"
        "c2.android." in lower || "omx.google." in lower || ".sw" in lower -> "系统软解"
        decoderName.isNotBlank() -> "硬件解码 ($decoderName)"
        hwdec -> "硬件解码"
        else -> "FFmpeg 软解"
    }
}

internal fun audioDecoderDisplayLabel(decoderName: String, ffmpegPrefer: Boolean): String =
    if (decoderName.isBlank()) {
        if (ffmpegPrefer) "FFmpeg 软解" else "系统解码"
    } else {
        decoderDisplayLabel(decoderName, hwdec = !ffmpegPrefer)
    }

internal enum class VideoResizeKind { FIT, ZOOM, FILL }

data class VideoScalePreset(
    val id: String,
    val label: String,
    val fillMode: com.cloud123.app.core.FillMode,
    val aspectRatio: String,
)

internal val VIDEO_SCALE_PRESETS: List<VideoScalePreset> = listOf(
    VideoScalePreset("fit", "适应屏幕", com.cloud123.app.core.FillMode.FIT, ""),
    VideoScalePreset("crop", "裁剪全屏", com.cloud123.app.core.FillMode.CROP, ""),
    VideoScalePreset("stretch", "拉伸全屏", com.cloud123.app.core.FillMode.STRETCH, ""),
    VideoScalePreset("4:3", "4:3", com.cloud123.app.core.FillMode.FIT, "4:3"),
    VideoScalePreset("5:4", "5:4", com.cloud123.app.core.FillMode.FIT, "5:4"),
    VideoScalePreset("16:9", "16:9", com.cloud123.app.core.FillMode.FIT, "16:9"),
    VideoScalePreset("16:10", "16:10", com.cloud123.app.core.FillMode.FIT, "16:10"),
)

internal data class VideoViewportSpec(
    val resizeKind: VideoResizeKind,
    val frameAspectRatio: Float,
)

internal fun aspectRatioOf(value: String): Float {
    if (value.isEmpty()) return 0f
    val parts = value.split(":")
    if (parts.size != 2) return 0f
    val left = parts[0].toFloatOrNull() ?: return 0f
    val right = parts[1].toFloatOrNull() ?: return 0f
    if (left <= 0f || right <= 0f) return 0f
    return left / right
}

internal fun computeNaturalAspectRatio(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f,
    unappliedRotationDegrees: Int = 0,
): Float {
    if (width <= 0 || height <= 0) return 0f
    val par = if (pixelWidthHeightRatio > 0f && pixelWidthHeightRatio.isFinite()) pixelWidthHeightRatio else 1f
    val normalizedRotation = ((unappliedRotationDegrees % 360) + 360) % 360
    return if (normalizedRotation == 90 || normalizedRotation == 270) {
        height.toFloat() / (width.toFloat() * par)
    } else {
        (width.toFloat() * par) / height.toFloat()
    }
}

internal fun resolveVideoViewport(
    fillMode: com.cloud123.app.core.FillMode,
    aspectRatio: String,
    naturalRatio: Float,
): VideoViewportSpec {
    val locked = aspectRatioOf(aspectRatio)
    if (locked > 0f) {
        return VideoViewportSpec(VideoResizeKind.FIT, locked)
    }
    val resizeKind = when (fillMode) {
        com.cloud123.app.core.FillMode.FIT -> VideoResizeKind.FIT
        com.cloud123.app.core.FillMode.CROP -> VideoResizeKind.ZOOM
        com.cloud123.app.core.FillMode.STRETCH -> VideoResizeKind.FILL
    }
    val restoredRatio = if (naturalRatio > 0f && naturalRatio.isFinite()) naturalRatio else 0f
    return VideoViewportSpec(resizeKind, restoredRatio)
}

internal fun currentScalePresetLabel(fillMode: com.cloud123.app.core.FillMode, aspectRatio: String): String {
    if (aspectRatio.isNotEmpty()) return aspectRatio
    return when (fillMode) {
        com.cloud123.app.core.FillMode.FIT -> "适应屏幕"
        com.cloud123.app.core.FillMode.CROP -> "裁剪全屏"
        com.cloud123.app.core.FillMode.STRETCH -> "拉伸全屏"
    }
}
