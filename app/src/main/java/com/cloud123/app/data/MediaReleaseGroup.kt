package com.cloud123.app.data

internal object MediaReleaseGroup {
    private val mediaExtRegex = Regex(
        """\.(mkv|mp4|ts|m2ts|iso|avi|mov|wmv|flv|webm|rmvb|mpg|mpeg|m4v|strm)$""",
        RegexOption.IGNORE_CASE,
    )
    private val trailingBracketRegex = Regex("""(?:\s*\.?\s*(?:\[[^\]]*\]|【[^】]*】|\([^)]*\)|\{[^}]*\}))+$""")
    private val episodeTokenRegex = Regex("""^(?:S\d+)?E[P]?\d+$|^Part\d+$|^CD\d+$|^Disc\d+$""", RegexOption.IGNORE_CASE)
    private val resolutionTokenRegex = Regex("""^\d{3,4}[pi]$""", RegexOption.IGNORE_CASE)
    private val nonGroupTokens = setOf(
        "dl", "rip", "ray", "hd", "ma", "es", "x", "bit", "hdr", "hdr10", "dv", "dovi",
        "hevc", "avc", "h264", "h265", "x264", "x265", "remux", "bluray", "bdrip", "webrip",
        "webdl", "web", "aac", "ac3", "eac3", "ddp", "dd", "dts", "flac", "lpcm", "truehd",
        "atmos", "raw", "chs", "cht", "gb", "big5", "4k", "8k", "uhd", "sdr", "fps",
    )
    internal fun extractReleaseGroup(fileName: String): String {
        val base = fileName.trim().substringAfterLast('/').substringAfterLast('\\').trim()
        if (base.isEmpty()) return ""
        val withoutExt = mediaExtRegex.replace(base, "").trim()
        val stem = trailingBracketRegex.replace(withoutExt, "").trim()
        val dashIdx = stem.lastIndexOf('-')
        if (dashIdx <= 0 || dashIdx >= stem.lastIndex) return ""

        val afterDash = stem.substring(dashIdx + 1)
        if (afterDash.isEmpty() || afterDash.first().isWhitespace()) return ""

        // 兼容形如 `-M-Team`、`-D-Z0N3` 这类单字母前缀带横杠的制作组
        var candidate = afterDash
        var prefix = stem.substring(0, dashIdx)
        if (prefix.length >= 2 &&
            prefix[prefix.lastIndex].isLetter() &&
            prefix[prefix.lastIndex - 1] == '-'
        ) {
            candidate = "${prefix.last()}-$afterDash"
            prefix = prefix.substring(0, prefix.lastIndex - 1)
        }

        if (candidate.length !in 2..32) return ""
        if (candidate.any { it.isWhitespace() || it == '.' || it == ':' || it == '：' || it == '/' || it == '\\' || it == '{' || it == '}' }) {
            return ""
        }
        if (candidate.all { it.isDigit() }) return ""

        val lower = candidate.lowercase()
        if (lower in nonGroupTokens) return ""
        if (episodeTokenRegex.matches(candidate) || resolutionTokenRegex.matches(candidate)) return ""

        val prefixLower = prefix.lowercase()
        if ((prefixLower.endsWith("web") && (lower == "dl" || lower == "rip")) ||
            (prefixLower.endsWith("blu") && lower == "ray") ||
            (prefixLower.endsWith("dts") && (lower == "hd" || lower == "x" || lower == "es")) ||
            (prefixLower.endsWith("hdr") && (lower == "10" || lower == "10+"))
        ) {
            return ""
        }
        return candidate
    }
}
