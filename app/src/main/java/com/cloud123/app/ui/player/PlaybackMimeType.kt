package com.cloud123.app.ui.player

import java.util.Locale

internal fun playbackMimeTypeOf(name: String): String? = when (
    name.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
) {
    "mkv" -> "video/x-matroska"
    "mp4" -> "video/mp4"
    "mov", "qt" -> "video/quicktime"
    "avi" -> "video/x-msvideo"
    "ts", "mts", "m2ts", "m2t" -> "video/mp2t"
    "webm" -> "video/webm"
    "flv" -> "video/x-flv"
    "wmv" -> "video/x-ms-wmv"
    "mpg", "mpeg", "mpe" -> "video/mpeg"
    "m4v" -> "video/x-m4v"
    else -> null
}
