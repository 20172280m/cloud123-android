package com.cloud123.app.core

/** 四类命名共用字段白名单；只有缺少配置才使用默认值，明确空规则不偷偷恢复默认。 */
internal object OrganizeNaming {
    val kinds = listOf("movie", "tv", "folder", "season")
    private val common = listOf("title", "enTitle", "year", "videoFormat", "webSource", "resourceType", "effect", "fps", "videoBit", "videoCodec", "audioCodec", "releaseGroup", "customization", "tmdbId")
    fun fields(kind: String): List<String> = when (kind) {
        "movie" -> common
        "tv" -> common.take(3) + listOf("seasonEpisode", "episodeTitle") + common.drop(3)
        "folder", "season" -> common.take(3) + "seasonEpisode" + common.drop(3) + "season"
        else -> error("未知命名场景：$kind")
    }
    fun validate(rules: List<String>, customization: String) {
        require(rules.size <= 4) { "命名场景数量无效" }
        val seen = mutableSetOf<String>()
        for (line in rules) {
            val parts = line.split('\u001F')
            val kind = parts.first()
            require(kind in kinds && seen.add(kind)) { "命名场景无效或重复：$kind" }
            val keys = parts.drop(1)
            require(keys.size <= fields(kind).size && keys.all { it in fields(kind) } && keys.distinct().size == keys.size) { "命名字段无效或重复：$kind" }
        }
        require(customization.length <= 255 && customization.none { it.isISOControl() }) { "自定义文本限255字符，不能包含控制字符" }
    }
    fun requireOutput(name: String) {
        require(name.isNotBlank() && name !in setOf(".", "..") && name.length <= 255 && name.none { it.isISOControl() || it in "/\\:*?\"<>|" }) { "命名结果为空、过长或含非法字符，请修改命名规则后重新预览" }
    }
    fun keys(kind: String, rules: List<String>): List<String> =
        (rules.firstOrNull { it.substringBefore('\u001F') == kind }
            ?: OrganizePrefs.DEFAULT_NAMING_RULES.first { it.substringBefore('\u001F') == kind })
            .split('\u001F').drop(1).filter(String::isNotBlank)

    fun folder(kind: String, fields: MediaNameFields, rules: List<String>): String {
        require(kind == "folder" || kind == "season")
        return sanitizeMediaName(keys(kind, rules).mapNotNull { key ->
            val value = when (key) {
                "year" -> fields.year.takeIf(String::isNotBlank)?.let { "($it)" }.orEmpty()
                "tmdbId" -> fields.tmdbId.takeIf(String::isNotBlank)?.let { "{tmdb-$it}" }.orEmpty()
                "season" -> if (fields.season >= 0) "Season ${fields.season}" else ""
                else -> mediaNameValue(fields, key)
            }
            sanitizeMediaName(value).takeIf(String::isNotBlank)
        }.joinToString(" "))
    }
}

internal fun mediaNameValue(fields: MediaNameFields, key: String): String = when (key) {
    "title" -> fields.title.ifBlank { fields.enTitle }
    "enTitle" -> fields.enTitle.ifBlank { fields.title }
    "year" -> fields.year
    "seasonEpisode" -> fields.seasonEpisode
    "episodeTitle" -> fields.episodeTitle
    "videoFormat" -> fields.videoFormat
    "resourceType" -> fields.resourceType
    "effect" -> fields.effect.split(Regex("[\\s/]+")).filter(String::isNotBlank).joinToString(".")
    "videoCodec" -> fields.videoCodec
    "videoBit" -> fields.videoBit
    "audioCodec" -> fields.audioCodec
    "fps" -> fields.fps
    "webSource" -> fields.webSource
    "releaseGroup" -> fields.releaseGroup
    "customization" -> fields.customization
    "tmdbId" -> fields.tmdbId
    else -> ""
}
