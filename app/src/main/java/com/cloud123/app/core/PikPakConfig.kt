package com.cloud123.app.core

import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

/** PikPak 协议与适配常量（底层通信、验证码签名、限流与 OSS 上传由 pikpak-kotlin SDK 承担）。 */
object PikPakConfig {
    const val ACTIVE_ACCOUNT_KEY = "active"
    const val APP_PLATFORM_NAME = "云合"
    const val SHARE_BASE_URL = "https://mypikpak.com/s/"
    const val STREAM_SCHEME = "pikpak-stream"
    const val DEFAULT_MEDIA_ACCEPT = "*/*"
    const val SENTINEL_EXPIRES_AT_MS = Long.MAX_VALUE / 2

    private val PIKPAK_SHARE_URL = Regex(
        """https?://(?:[A-Za-z0-9-]+\.)?(?:mypikpak\.com|mypikpak\.net|pikpak\.io)/s/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val PIKPAK_PWD_TEXT = Regex(
        """(?:(?:提取码|提取密码|访问码|密码)[：:\s=]*|\b(?:pwd|password|code|pass_?code)[：:\s=]+)([A-Za-z0-9]{4,10})""",
        RegexOption.IGNORE_CASE,
    )

    private val PIKPAK_PWD_QUERY = Regex(
        """[?&](?:pwd|password|code|pass_code)=([A-Za-z0-9]{4,10})""",
        RegexOption.IGNORE_CASE,
    )

    private val PIKPAK_MEDIA_HOST_HINTS = listOf(
        "mypikpak.com",
        "mypikpak.net",
        "pikpakdrive.com",
        "pikpak.io",
        "dl-z",
        "dl-a",
        "dl-b",
        "dl-c",
    )

    fun isPikPakUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return PIKPAK_MEDIA_HOST_HINTS.any { lower.contains(it) }
    }

    fun isStreamUri(uri: String): Boolean =
        uri.trim().startsWith("$STREAM_SCHEME://", ignoreCase = true)

    /** 生成保留原文件名后缀的内部流 URI，便于 ExoPlayer 准确识别 MKV/MP4 容器。 */
    fun streamUri(fileId: String, fileName: String): String {
        val safeId = URLEncoder.encode(fileId.trim(), "UTF-8").replace("+", "%20")
        val safeName = URLEncoder.encode(fileName.trim().ifBlank { "media" }, "UTF-8").replace("+", "%20")
        return "$STREAM_SCHEME://$safeId/$safeName"
    }

    /** 将云合内部根 ID "0" 转为 PikPak API 根 ID ""。 */
    fun toApiParentId(parentId: String): String {
        val trimmed = parentId.trim()
        return if (trimmed.isEmpty() || trimmed == "0" || trimmed == "/") "" else trimmed
    }

    /** 将 PikPak API 父 ID "" 转为云合内部根 ID "0"。 */
    fun fromApiParentId(parentId: String): String {
        val trimmed = parentId.trim()
        return trimmed.ifEmpty { "0" }
    }

    fun shareUrl(shareId: String, passCode: String = ""): String {
        val clean = shareId.trim()
        if (clean.isEmpty()) return ""
        return SHARE_BASE_URL + clean
    }

    fun parseShareLinkMatch(text: String): Triple<Int, String, String>? {
        val match = PIKPAK_SHARE_URL.find(text) ?: return null
        val shareId = match.groupValues[1].trim()
        if (shareId.isEmpty()) return null
        var urlEnd = match.range.last + 1
        while (urlEnd < text.length) {
            val ch = text[urlEnd]
            if (ch.isWhitespace() || ch in "，。；、）)】》\"'<>") break
            urlEnd++
        }
        val fullUrl = text.substring(match.range.first, urlEnd).replace("&amp;", "&", ignoreCase = true)
        val pwdFromQuery = PIKPAK_PWD_QUERY.find(fullUrl)?.groupValues?.getOrNull(1).orEmpty()
        val pwd = if (pwdFromQuery.isNotBlank()) {
            pwdFromQuery
        } else {
            val tailEnd = (urlEnd + 80).coerceAtMost(text.length)
            PIKPAK_PWD_TEXT.find(text.substring(urlEnd, tailEnd))?.groupValues?.getOrNull(1).orEmpty()
        }
        return Triple(match.range.first, shareId, pwd)
    }

    /** 安全解析 RFC 3339 时间戳为毫秒时间戳；失败返回 0L。 */
    fun parseIsoMillis(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "-1") return 0L
        text.toLongOrNull()?.let { n ->
            return if (n > 9_999_999_999L) n else n * 1000L
        }
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: 0L
    }
}
