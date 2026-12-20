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
)

data class CueLine(val text: String)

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
    var bitrateKbps by mutableStateOf(0)
    var frameRate by mutableStateOf(0f)
    var videoCodec by mutableStateOf("")
    var audioCodec by mutableStateOf("")
    var container by mutableStateOf("")
    var pixelFormat by mutableStateOf("")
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
        audioTracks = emptyList()
        subtitleTracks = emptyList()
        cues = emptyList()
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
