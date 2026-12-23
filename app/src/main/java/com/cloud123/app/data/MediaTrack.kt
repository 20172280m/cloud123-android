package com.cloud123.app.data

import android.media.MediaFormat
import java.util.Locale

data class MediaTrack(
    val index: Int, val subtitle: Boolean, val language: String, val title: String, val codec: String,
    val channels: Int, val sampleRate: Int, val bitrate: Int, val default: Boolean, val forced: Boolean,
) {
    val description get() = buildList {
        add(codec)
        if (channels > 0) add(when (channels) { 1 -> "单声道"; 2 -> "立体声"; 6 -> "5.1 声道"; 8 -> "7.1 声道"; else -> "$channels 声道" })
        if (sampleRate > 0) add("$sampleRate Hz")
        if (bitrate > 0) add("${bitrate / 1000} kbps")
        if (default) add("默认")
        if (forced) add("强制")
    }.joinToString(" · ")

    companion object {
        internal fun isSubtitle(mime: String) = mime.startsWith("text/") || listOf("subtitle", "subrip", "ttml", "tx3g",
            "cea-608", "cea-708", "webvtt", "vobsub", "dvbsubs", "pgs", "x-ass", "x-ssa").any { it in mime }

        internal fun language(code: String): String = when (val lower = code.lowercase().replace('_', '-')) {
            "zh-hant", "zh-tw", "zh-hk", "zh-mo", "cht", "zht", "tc" -> "繁中"
            "zh-hans", "zh-cn", "zh-sg", "chs", "zhs", "sc" -> "简中"
            "zho", "chi", "zh", "cmn", "zh-cmn" -> "中文"
            "yue", "zh-yue" -> "粤语"
            "en", "eng", "en-us", "en-gb" -> "英语"
            "ja", "jpn" -> "日语"
            "ko", "kor" -> "韩语"
            "fr", "fra", "fre" -> "法语"
            "de", "deu", "ger" -> "德语"
            "es", "spa" -> "西班牙语"
            "ru", "rus" -> "俄语"
            "", "und", "unk" -> "未标注"
            else -> Locale.forLanguageTag(lower).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE).ifBlank { code }
        }

        internal fun read(format: MediaFormat, mime: String, index: Int, subtitle: Boolean, audioCodec: String): MediaTrack {
            fun number(key: String) = runCatching { format.getInteger(key) }.getOrDefault(0)
            fun text(key: String) = runCatching { format.getString(key) }.getOrNull().orEmpty().trim()
            val codec = when {
                "true-hd" in mime || "truehd" in mime -> "TrueHD"
                "dts-hd" in mime -> "DTS-HD"
                "subrip" in mime -> "SRT"
                "webvtt" in mime -> "WebVTT"
                "tx3g" in mime -> "TX3G"
                "ttml" in mime -> "TTML"
                audioCodec.isNotEmpty() -> audioCodec
                else -> mime.substringAfter('/').removePrefix("x-").uppercase()
            }
            return MediaTrack(index, subtitle, language(text(MediaFormat.KEY_LANGUAGE)),
                text("title").ifBlank { text("label") }, codec, number(MediaFormat.KEY_CHANNEL_COUNT),
                number(MediaFormat.KEY_SAMPLE_RATE), number(MediaFormat.KEY_BIT_RATE),
                number(MediaFormat.KEY_IS_DEFAULT) == 1, number(MediaFormat.KEY_IS_FORCED_SUBTITLE) == 1)
        }
    }
}
