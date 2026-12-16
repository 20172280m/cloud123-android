package com.cloud123.app.core

/**
 * 媒体命名的字段模型，与鸿蒙 `OrganizeFields` 对齐。
 * 标题/年份来自 TMDB 匹配，技术字段从原始文件名按固定映射反推。
 */
data class MediaNameFields(
    val title: String = "",
    val enTitle: String = "",
    val year: String = "",
    val resourceType: String = "",
    val effect: String = "",
    val videoFormat: String = "",
    val videoCodec: String = "",
    val videoBit: String = "",
    val audioCodec: String = "",
    val fps: String = "",
    val webSource: String = "",
    val releaseGroup: String = "",
    val season: Int = 0,
    val seasonEpisode: String = "",
    val episodeTitle: String = "",
    val tmdbId: String = "",
    val customization: String = "",
    val fileExt: String = "",
)

private val ILLEGAL_PAIRS = listOf(
    "\\" to "＼", "/" to "／", ":" to "：", "*" to "＊", "?" to "？",
    "\"" to "＂", "<" to "＜", ">" to "＞", "|" to "｜",
)

fun sanitizeMediaName(value: String): String {
    var output = value
    ILLEGAL_PAIRS.forEach { (from, to) -> output = output.replace(from, to) }
    return output.trim().trimEnd('.').trim()
}

private data class MappingEntry(
    val key: String,
    val canonical: String,
    val aliases: List<String>,
)

private data class FoundTag(val key: String, val canonical: String, val at: Int)

/** 从原始文件名解析技术字段；识别不出的字段留空，命名时整段跳过。 */
fun parseTechnicalFields(
    rawName: String,
    fixedMappings: List<String>,
    specialGroups: List<String> = emptyList(),
): MediaNameFields {
    val dot = rawName.lastIndexOf('.')
    val stem = if (dot > 0) rawName.substring(0, dot) else rawName
    val ext = if (dot > 0) "." + rawName.substring(dot + 1).lowercase() else ""
    var working = stem
    var releaseGroup = ""

    // 特殊发布组优先整串剥离；否则取最后一个连字符后的发布组（DramaS@ADE / FRDS）。
    specialGroups.forEach { line ->
        val group = line.split('\u001F').firstOrNull()?.trim().orEmpty()
        if (group.isNotEmpty() && working.contains(group, ignoreCase = true)) {
            releaseGroup = group
            working = working.replace(group, " ", ignoreCase = true)
        }
    }
    if (releaseGroup.isEmpty()) {
        val match = Regex("(?<=[-_. ])([A-Za-z][A-Za-z0-9]*(?:@[A-Za-z0-9]+)+|[A-Za-z][A-Za-z0-9]{1,30})$")
            .find(working)
        val candidate = match?.groupValues?.getOrNull(1).orEmpty()
        val technical = setOf(
            "ATMOS", "HDR", "HDR10", "DV", "DOVI", "HEVC", "AVC", "H264", "H265", "AV1",
            "DDP", "DTS", "AAC", "FLAC", "TRUEHD", "REMUX", "BLURAY", "UHD", "HQ", "EDR", "SDR",
        )
        val looksLikeGroup = candidate.contains('@') || candidate.any(Char::isDigit) ||
            (candidate == candidate.uppercase() && candidate.length in 2..30 && candidate !in technical)
        if (match != null && looksLikeGroup) {
            releaseGroup = candidate
            working = working.substring(0, match.range.first).trimEnd('-', '.', '_', ' ')
        }
    }

    val mappings = fixedMappings.mapNotNull { line ->
        val parts = line.split('\u001F')
        if (parts.size < 4) return@mapNotNull null
        val aliases = parts[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (aliases.isEmpty()) null else MappingEntry(parts[0].trim(), parts[2].trim(), aliases)
    }
    val found = mutableListOf<FoundTag>()
    // 先匹配长别名，避免 BluRay 抢在 BluRay Remux 前面。
    mappings.sortedByDescending { entry -> entry.aliases.maxOfOrNull { it.length } ?: 0 }.forEach { entry ->
        entry.aliases.sortedByDescending { it.length }.forEach { alias ->
            val tokenPattern = alias.split(Regex("\\s+")).joinToString("[ ._-]+") { Regex.escape(it) }
            val pattern = Regex(
                "(?i)(?<![A-Za-z0-9])" + tokenPattern + "(?![A-Za-z0-9])",
            )
            val match = pattern.find(working) ?: return@forEach
            found += FoundTag(entry.key, entry.canonical, match.range.first)
            working = working.removeRange(match.range)
        }
    }

    fun valueOf(key: String): String =
        found.filter { it.key == key }.sortedBy { it.at }.map { it.canonical }.distinct().joinToString(" ")

    val resource = found.filter { it.key == "resourceType" }.sortedBy { it.at }
        .map { it.canonical }.distinct().joinToString(" ")
    val audioParts = found.filter { it.key == "audioCodec" }.sortedBy { it.at }
        .map { it.canonical }.distinct().toMutableList()
    Regex("(?<!\\d)([1-8])\\.([0-8])(?!\\d)").find(stem)?.let { audioParts += "${it.groupValues[1]}.${it.groupValues[2]}" }
    if (Regex("(?i)(?<![A-Za-z0-9])atmos(?![A-Za-z0-9])").containsMatchIn(stem)) audioParts += "Atmos"
    Regex("(?i)(?<![0-9])(\\d{1,2})\\s*(?:Audios?|AudioTracks?|Audio\\s*Tracks?|音轨|声轨)(?![A-Za-z])")
        .find(stem)?.let { audioParts += "${it.groupValues[1]}Audios" }

    return MediaNameFields(
        resourceType = resource,
        effect = (valueOf("dolbyVision") + " " + valueOf("dynamicRange") + " " +
            valueOf("highQuality") + " " + valueOf("originalEdition")).trim(),
        videoFormat = found.firstOrNull { it.key == "videoFormat" }?.canonical.orEmpty(),
        videoCodec = found.firstOrNull { it.key == "videoCodec" }?.canonical.orEmpty(),
        videoBit = Regex("(?i)(?<![0-9A-Za-z])(10|12)[ .-]?bit(?![A-Za-z])").find(stem)
            ?.let { "${it.groupValues[1]}bit" }.orEmpty(),
        audioCodec = audioParts.joinToString("."),
        fps = Regex("(?i)(?<![0-9])([1-9][0-9]{1,2})[ .-]?fps(?![A-Za-z])").find(stem)
            ?.let { "${it.groupValues[1]}fps" }.orEmpty(),
        webSource = found.firstOrNull { it.key == "mediaSource" }?.canonical.orEmpty(),
        releaseGroup = releaseGroup,
        fileExt = ext,
    )
}

/** 按命名规则的字段顺序拼文件名：段间 `.`，发布组前 `-`，资源类型空格换 `.`。 */
fun buildMediaFileName(kind: String, fields: MediaNameFields, namingRules: List<String>): String {
    val keys = OrganizeNaming.keys(kind, namingRules)
    if (keys.isEmpty()) return ""

    var body = ""
    keys.forEach { key ->
        var segment = mediaNameValue(fields, key).trim()
        if (segment.isEmpty()) return@forEach
        if (key == "releaseGroup") {
            segment = sanitizeMediaName(segment)
            body = if (body.isEmpty()) segment else "$body-$segment"
        } else {
            if (key == "resourceType") segment = segment.replace(' ', '.')
            segment = sanitizeMediaName(segment)
            body = if (body.isEmpty()) segment else "$body.$segment"
        }
    }
    return if (body.isBlank()) "" else body + fields.fileExt
}

/** VCB 系特典命名标签：`[SP01]` / `[NCOP]` / `[PV]` / `[CM]` 等；没有 Sxx 记号也要归入 S00。 */
private val VCB_SPECIAL_REGEX = Regex(
    "(?i)(?:^|[\\s._\\[\\]【】()\\-])(?:sp\\d{0,3}|ncop|nced|pv\\d{0,2}|cm\\d{0,2}|menu\\d{0,2})(?=$|[\\s._\\[\\]【】()\\-])",
)

fun hasVcbSpecialTag(rawName: String): Boolean =
    VCB_SPECIAL_REGEX.containsMatchIn(rawName.substringBeforeLast('.', rawName))

/** 特别篇关键词命中类型（按配置顺序取第一条），未命中返回空串。 */
fun specialKindOf(rawName: String, specialKinds: List<String>): String {
    val cleaned = rawName.substringBeforeLast('.', rawName)
        .replace(Regex("(?i)(?:^|[._-])[A-Za-z0-9][A-Za-z0-9@-]*@[A-Za-z0-9][A-Za-z0-9@-]*(?=$|[._-])"), " ")
    specialKinds.forEach { line ->
        val parts = line.split('\u001F')
        if (parts.size < 2) return@forEach
        val kind = parts[0].trim()
        if (kind.isEmpty()) return@forEach
        val pattern = parts.drop(1).map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("|") { alias ->
                alias.split(Regex("\\s+")).joinToString("[ ._-]*") { Regex.escape(it) }
            }
        if (pattern.isNotEmpty() && Regex(
                "(?i)(?:^|[^A-Za-z0-9])(?:$pattern)(?=$|[^A-Za-z0-9])",
            ).containsMatchIn(cleaned)) {
            return kind
        }
    }
    return ""
}

/** 集标题：特别篇类型名写在 TMDB 集标题前（`预告：片头`）。 */
fun composeEpisodeTitle(specialKind: String, title: String): String = when {
    specialKind.isBlank() -> title
    title.isBlank() -> specialKind
    else -> "$specialKind：$title"
}

/** 某份命名规则是否启用了指定字段。 */
fun namingFieldEnabled(kind: String, field: String, namingRules: List<String>): Boolean =
    field in OrganizeNaming.keys(kind, namingRules)
