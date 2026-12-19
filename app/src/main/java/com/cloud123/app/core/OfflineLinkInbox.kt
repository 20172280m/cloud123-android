package com.cloud123.app.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.data.OfflineBatchRules

/**
 * 浏览器点击 magnet 磁力链接（ACTION_VIEW）或其它应用文本分享磁力时先暂存，
 * 登录后由主界面自动切到离线下载页并打开提交面板。
 */
object OfflineLinkInbox {
    var version by mutableIntStateOf(0)
        private set

    private val pending = linkedSetOf<String>()

    fun offer(rawLink: String): Boolean {
        val cleaned = rawLink.trim()
        if (!cleaned.startsWith("magnet:", ignoreCase = true)) return false
        if (!OfflineBatchRules.validUrl(cleaned)) return false
        pending += cleaned
        version++
        return true
    }

    fun offerFromText(text: String): Boolean {
        val extracted = extractMagnetLinks(text)
        if (extracted.isEmpty()) return false
        pending += extracted
        version++
        return true
    }

    fun hasPending(): Boolean = pending.isNotEmpty()

    fun consumeAll(): List<String> = pending.toList().also { pending.clear() }

    internal fun extractMagnetLinks(text: String): List<String> =
        Regex("(?i)magnet:\\?[^\\s<>\"'\\p{Cntrl}]+")
            .findAll(text)
            .map { it.value.trimEnd(',', ';', '。', '，', '；', '！') }
            .filter(OfflineBatchRules::validUrl)
            .distinct()
            .toList()
}
