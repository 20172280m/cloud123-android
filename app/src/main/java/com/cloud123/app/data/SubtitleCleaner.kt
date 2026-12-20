package com.cloud123.app.data

import java.util.Locale

data class TimedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * 字幕文本清洗与外挂字幕文件解析工具：
 * - 去除听障词（SDH）：方括号/圆括号/全角括号音效描述、音符标记、说话人前缀与 `>>` 提示符
 * - 去除语气词：中英文常见无实义填充词/犹豫词（uh/um/er/hmm/呃/嗯/啊/哦 等），避免误伤正常实词
 * - 解析 .srt / .vtt / .ass / .ssa 时间轴供整份预译缓存
 */
object SubtitleCleaner {
    private val htmlTagRegex = Regex("</?(?:i|b|u|s|font|ruby|rt|rp|span|div|c)(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val assOverrideRegex = Regex("\\{[^}]*\\}")
    private val noteSegmentRegex = Regex("[♪♫]+[^♪♫\\n]*[♪♫]+")
    private val noteCharRegex = Regex("[♪♫]+")
    private val sdhBracketRegex = Regex(
        "\\[[^\\]\\n]{1,64}\\]|【[^】\\n]{1,48}】|（[^）\\n]{1,48}）|\\([^)\\n]{1,48}\\)",
    )
    private val sdhArrowRegex = Regex("^\\s*>>\\s*")
    private val sdhEnSpeakerPrefixRegex = Regex("^(\\s*-\\s*)?[A-Z][A-Z0-9 .'\\-#]{1,22}:\\s*")
    private val sdhZhSpeakerPrefixRegex = Regex("^(\\s*-\\s*)?(?:旁白|解说|记者|主持人|播音|画外音|男声|女声|男孩|女孩|众|众人|大家|电话音)[：:]\\s*")

    // 英文无实义语气词 / 犹豫填充词（独立词边界，避免误删 umbrella / learn / there 等实词）
    private val enFillerTokenRegex = Regex(
        "(?i)(?:^|(?<=[\\s,.;:!?—…\\-\"'\\]]))(?:uh+|um+|er+|erm+|hmm+|hm+|mm+|mhm+|uh-huh|uh-oh|ugh+|pfft+|shh+|eh+|ah+)(?=[\\s,.;:!?—…\\-\"']|$)",
    )
    private val enOrphanCommaRegex = Regex("([:：\\]】）)])\\s*[,，]+\\s*")
    private val enLeadFillerPhraseRegex = Regex("(?i)(^\\s*-\\s*|^|(?<=[:：\\]】）)]\\s))\\s*(?:well|you know|i mean|like)\\s*,\\s+")
    private val enMidFillerPhraseRegex = Regex("(?i),\\s*(?:uh+|um+|er+|erm+|you know|i mean)\\s*,")

    // 中文常见独立语气词 / 犹豫词：要求前后为句首/句尾或标点/空白，避免误伤「干嘛」「哈尔滨」「牙齿」等实词
    private val zhStandaloneFillerRegex = Regex(
        "(?:^|(?<=[，。！？、；：…—\\s\\-“\"']))(?:呃+|嗯+|唔+|欸+|诶+|噢+|哎呀|哎哟|哎+|唉+|哦+|啊+|哇+|呵+|嘿+)(?=[，。！？、；：…—\\s\\-\"”']|$)",
    )

    private val spaceCollapseRegex = Regex("[ \\t\\u00A0]+")
    private val repeatedCommaRegex = Regex("[，,]{2,}")
    private val leadingPunctRegex = Regex("^(\\s*-\\s*)?[，,、；;。.]+\\s*")
    private val trailingCommaBeforeEndRegex = Regex("[，,]+(?=\\s*$)")
    private val trailingEllipsisAfterTerminalRegex = Regex("(?<=[。！？!?])…+(?=\\s*$)")
    private val spaceBeforePunctRegex = Regex("\\s+([,.!?;:，。！？；：])")
    private val emptyPunctOnlyRegex = Regex("^[\\s\\-—…·.,!?;:，。！？、；：'\"“”‘’()\\[\\]{}]*$")

    private val srtTimestampRegex = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val assDialogueRegex = Regex("^Dialogue:\\s*[^,]*,([^,]+),([^,]+),[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$", RegexOption.IGNORE_CASE)

    fun stripMarkup(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .replace(assOverrideRegex, "")
            .replace(htmlTagRegex, "")
    }

    fun cleanSubtitleText(
        raw: String,
        removeFillers: Boolean,
        removeSdh: Boolean,
    ): String {
        val normalized = stripMarkup(raw)
        if (normalized.isBlank()) return ""

        val cleanedLines = normalized.split('\n').mapNotNull { originalLine ->
            var line = originalLine.trim()
            if (line.isEmpty()) return@mapNotNull null

            if (removeSdh) {
                // 若整行都是音符包裹的歌词/音乐描述（如 ♪ Singing in the rain ♪），直接整行剔除
                if (noteSegmentRegex.matches(line)) return@mapNotNull null
                line = line.replace(noteSegmentRegex, " ")
                line = line.replace(noteCharRegex, " ")
                line = line.replace(sdhBracketRegex, " ")
                line = line.replace(sdhArrowRegex, "")
                line = line.replace(sdhEnSpeakerPrefixRegex) { match ->
                    match.groupValues[1]
                }
                line = line.replace(sdhZhSpeakerPrefixRegex) { match ->
                    match.groupValues[1]
                }
            }

            if (removeFillers) {
                line = line.replace(enMidFillerPhraseRegex, ",")
                line = line.replace(enFillerTokenRegex, "")
                line = line
                    .replace(spaceCollapseRegex, " ")
                    .replace(enOrphanCommaRegex) { match -> "${match.groupValues[1]} " }
                    .replace(leadingPunctRegex) { match -> match.groupValues[1] }
                    .trim()
                line = line.replace(enLeadFillerPhraseRegex) { match ->
                    match.groupValues[1]
                }
                line = line.replace(zhStandaloneFillerRegex, "")
            }

            line = line
                .replace(spaceCollapseRegex, " ")
                .replace(spaceBeforePunctRegex, "$1")
                .replace(repeatedCommaRegex, "，")
                .replace(leadingPunctRegex) { match -> match.groupValues[1] }
                .replace(trailingCommaBeforeEndRegex, "")
                .replace(trailingEllipsisAfterTerminalRegex, "")
                .trim()

            // 只剩下孤立连接符或标点时视作空行丢弃
            if (line.isEmpty() || emptyPunctOnlyRegex.matches(line)) return@mapNotNull null
            if (line == "-" || line == "—") return@mapNotNull null
            line
        }

        // 若原本是多行对话但最终只剩下一行且带前导破折号，则保留原样或规整空格
        return cleanedLines.joinToString("\n").trim()
    }

    fun parseSubtitleFile(content: String, fileNameOrExt: String): List<TimedSubtitleCue> {
        val ext = fileNameOrExt.substringAfterLast('.', fileNameOrExt).lowercase(Locale.ROOT)
        val cleanContent = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        return when (ext) {
            "ass", "ssa" -> parseAss(cleanContent)
            "srt", "vtt" -> parseSrtOrVtt(cleanContent)
            else -> if (cleanContent.contains("[Events]", ignoreCase = true)) parseAss(cleanContent) else parseSrtOrVtt(cleanContent)
        }
    }

    private fun parseSrtOrVtt(content: String): List<TimedSubtitleCue> {
        val blocks = content.split(Regex("\\n{2,}"))
        val cues = ArrayList<TimedSubtitleCue>()
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }
            val tsIndex = lines.indexOfFirst { srtTimestampRegex.containsMatchIn(it) }
            if (tsIndex < 0) continue
            val match = srtTimestampRegex.find(lines[tsIndex]) ?: continue
            val startMs = toMillis(
                match.groupValues[1],
                match.groupValues[2],
                match.groupValues[3],
                match.groupValues[4].padEnd(3, '0'),
            )
            val endMs = toMillis(
                match.groupValues[5],
                match.groupValues[6],
                match.groupValues[7],
                match.groupValues[8].padEnd(3, '0'),
            )
            if (endMs <= startMs) continue
            val text = lines.drop(tsIndex + 1).joinToString("\n").trim()
            if (text.isNotEmpty()) {
                cues += TimedSubtitleCue(startMs, endMs, text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseAss(content: String): List<TimedSubtitleCue> {
        val cues = ArrayList<TimedSubtitleCue>()
        for (rawLine in content.lineSequence()) {
            val match = assDialogueRegex.find(rawLine.trim()) ?: continue
            val startMs = parseAssTimestamp(match.groupValues[1].trim()) ?: continue
            val endMs = parseAssTimestamp(match.groupValues[2].trim()) ?: continue
            if (endMs <= startMs) continue
            val text = stripMarkup(match.groupValues[3]).trim()
            if (text.isNotEmpty()) {
                cues += TimedSubtitleCue(startMs, endMs, text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseAssTimestamp(value: String): Long? {
        val parts = value.split(':')
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val secParts = parts[2].split('.')
        val s = secParts[0].toLongOrNull() ?: return null
        val csRaw = secParts.getOrNull(1).orEmpty().padEnd(2, '0').take(2)
        val ms = (csRaw.toLongOrNull() ?: 0L) * 10L
        return (h * 3600L + m * 60L + s) * 1000L + ms
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        val hours = h.toLongOrNull() ?: 0L
        val minutes = m.toLongOrNull() ?: 0L
        val seconds = s.toLongOrNull() ?: 0L
        val millis = ms.take(3).toLongOrNull() ?: 0L
        return (hours * 3600L + minutes * 60L + seconds) * 1000L + millis
    }

    fun findActiveCues(cues: List<TimedSubtitleCue>, positionMs: Long): List<TimedSubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        var low = 0
        var high = cues.lastIndex
        var candidateEnd = cues.size
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) {
                low = mid + 1
            } else {
                candidateEnd = mid
                high = mid - 1
            }
        }
        val active = mutableListOf<TimedSubtitleCue>()
        var idx = (candidateEnd - 1).coerceAtLeast(0)
        // 向前扫最多 12 条，兼容同时显示的多条重叠字幕
        var scanned = 0
        while (idx >= 0 && scanned < 12) {
            val cue = cues[idx]
            if (positionMs >= cue.startMs && positionMs < cue.endMs) {
                active += cue
            }
            if (positionMs - cue.startMs > 60_000L && cue.endMs <= positionMs) break
            idx -= 1
            scanned += 1
        }
        return active.asReversed()
    }
}
