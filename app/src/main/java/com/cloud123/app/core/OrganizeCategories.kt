package com.cloud123.app.core

import java.util.Locale

/** 与鸿蒙CategoryMatcher共用语义：条件AND，正选OR，排除优先，空事实不命中。 */
internal object OrganizeCategories {
    val fields = setOf("genre_ids", "release_year", "original_language", "production_countries", "origin_country", "filename")
    private val range = Regex("^(-?[0-9]+)\\s*-\\s*(-?[0-9]+)$")
    private val yearToken = Regex("^!?[0-9]{4}(\\s*-\\s*[0-9]{4})?$")
    fun matches(field: String, rule: String, facts: List<String>): Boolean {
        require(field in fields) { "未知分类条件：$field" }
        require(rule.length <= 4096 && facts.size <= 1000) { "分类条件或事实超过上限" }
        val values = facts.map { it.trim().uppercase(Locale.ROOT) }.filter(String::isNotEmpty)
        if (values.isEmpty()) return false
        val tokens = rule.split(',', '，').map(String::trim).filter(String::isNotEmpty)
        if (tokens.isEmpty()) return false
        fun hit(token: String): Boolean {
            val value = token.trim().uppercase(Locale.ROOT)
            if (value.isEmpty()) return false
            if (field == "filename") return values.any { it.contains(value) }
            val bounds = range.matchEntire(value)
            if (bounds != null) {
                val a = bounds.groupValues[1].toLongOrNull() ?: return false
                val b = bounds.groupValues[2].toLongOrNull() ?: return false
                return values.any { it.toLongOrNull()?.let { n -> n in minOf(a, b)..maxOf(a, b) } == true }
            }
            return value in values
        }
        if (tokens.any { it.startsWith('!') && hit(it.drop(1)) }) return false
        val positive = tokens.filterNot { it.startsWith('!') }
        return positive.isEmpty() || positive.any(::hit)
    }
    fun validate(lines: List<String>) {
        require(lines.size <= 1000) { "分类规则超过1000条上限" }
        val groups = mutableMapOf<String, MutableList<Boolean>>()
        val names = mutableMapOf<String, MutableSet<String>>()
        for (line in lines) {
            require(line.length <= 16_384 && '\n' !in line && '\r' !in line) { "分类规则过长或包含换行" }
            val parts = line.split('\u001F')
            require(parts.size in 2..3 && parts[0] in setOf("movie", "tv")) { "分类规则格式无效" }
            val media = parts[0]; val name = parts[1].trim()
            OrganizeNaming.requireOutput(sanitizeMediaName(name))
            require(names.getOrPut(media) { mutableSetOf() }.add(name)) { "分类名称重复：$name" }
            val conditions = parts.getOrNull(2).orEmpty().split(';').map(String::trim).filter(String::isNotEmpty)
            require(conditions.size <= 64) { "分类条件超过64项" }
            groups.getOrPut(media) { mutableListOf() }.add(conditions.isEmpty())
            for (condition in conditions) {
                val field = condition.substringBefore('=', "").trim()
                val value = condition.substringAfter('=', "").trim()
                require(field in fields && value.isNotEmpty() && value.length <= 4096) { "分类条件为空、过长或字段无效：$name" }
                val tokens = value.split(',', '，').map(String::trim).filter(String::isNotEmpty)
                require(tokens.isNotEmpty() && tokens.none { it == "!" }) { "分类条件没有有效值：$name" }
                if (field == "release_year") require(tokens.all { yearToken.matches(it) }) { "分类年份写法无效：$name（示例2020、!2023、2020-2024）" }
            }
        }
        for ((_, fallbacks) in groups) {
            require(fallbacks.last() && fallbacks.dropLast(1).none { it }) { "每类最后一条必须是无条件兜底，前面的分类须带条件" }
        }
    }
}
