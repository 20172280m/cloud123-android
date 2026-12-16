package com.cloud123.app.data.music

import com.cloud123.app.core.fileExtOf

/**
 * 歌曲识别不使用文件图标的 AUDIO 分类：其中还包含播放列表、工程和乐谱，
 * 同时缺少 WAVE / DFF / OGA 等真正的音频扩展名。能否解码仍以播放器为准。
 */
internal object MusicFormats {
    private val audio = setOf(
        "mp3", "mp2", "mp1", "mpa", "mpga", "aac", "adts", "adif",
        "m4a", "m4b", "m4r", "flac", "wav", "wave", "rf64",
        "aif", "aiff", "aifc", "alac", "ape", "wv", "tak", "tta", "dsf", "dff",
        "ogg", "oga", "opus", "spx", "weba", "wma", "amr", "awb", "3ga",
        "au", "snd", "caf", "ac3", "eac3", "ec3", "ac4", "dts", "dtshd",
        "dtsma", "mpc", "mpp", "mp+", "ra", "8svx", "svx", "voc", "qcp",
        "gsm", "dss", "mka", "mlp", "truehd", "at3", "oma",
    )
    private val lossless = setOf(
        "flac", "wav", "wave", "rf64", "aif", "aiff", "aifc", "alac",
        "ape", "wv", "tak", "tta", "dsf", "dff", "mlp", "truehd",
    )
    private val encrypted = setOf("ncm", "ncmx", "kgm", "kgma", "kgg", "kwm", "m4p", "aa", "aax")

    fun isAudio(name: String): Boolean = fileExtOf(name) in audio
    fun isLossless(name: String): Boolean = fileExtOf(name) in lossless
    fun playbackMimeType(name: String): String? = when (fileExtOf(name)) {
        "flac" -> "audio/flac"
        else -> null // Let Media3 sniff other supported containers.
    }
    fun isEncrypted(name: String): Boolean {
        val ext = fileExtOf(name)
        return ext in encrypted || ext.startsWith("qmc") || ext.startsWith("mflac") || ext.startsWith("mgg")
    }
}
