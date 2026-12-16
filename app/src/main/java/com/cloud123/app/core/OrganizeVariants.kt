package com.cloud123.app.core

import java.util.Locale

/** 仅在同一目标目录同名时保留可确认的分盘/版本标记；没有证据时不猜序号。 */
internal object OrganizeVariants {
    data class Target(
        val original: String,
        val name: String,
        /** 模板可能含__SE__，冲突比较必须用实际季集渲染结果。 */
        val collisionName: String = name,
        val parent: String = "",
        val year: String = "",
        val special: Boolean = false,
    )
    private val disc = Regex("(?:^|[^A-Za-z0-9])(?:cd|disc|disk|dvd)[\\s._-]*([0-9]{1,2})(?=$|[^A-Za-z0-9])", RegexOption.IGNORE_CASE)
    private val part = Regex("(?:^|[^A-Za-z0-9])(?:Part|Pt)[ ._-]*([0-9]{1,3})(?=$|[^A-Za-z0-9])", RegexOption.IGNORE_CASE)
    private val chinesePart = Regex("(?:^|[ ._\\-\\[【（(])([上中下])(?:集|期|篇|半|部)?(?=$|[ ._\\-\\]】）)])")
    private val version = Regex("(?:\\s+|[._·-]+)(加更(?:篇|版)?|独家加更|超前(?:营业|聚会|企划)|(?:舞台|歌曲|完整)?纯享(?:典藏版)?|舞台全记录|突袭休息室|会员(?:彩蛋|版|加长|专享)|直播(?:回放)?|番外(?:篇|微综)?|幕后(?:纪录|特辑)?|花絮|先导(?:片|篇)?|预告|片花)(?=$|[\\s._·-])")
    fun tag(original: String, special: Boolean): String {
        if (special) return ""
        version.find(original)?.groupValues?.get(1)?.let { return it }
        part.find(original)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { return "Part" + it.toString().padStart(2, '0') }
        chinesePart.find(original)?.groupValues?.get(1)?.let { return it }
        disc.find(original)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { return "CD" + it.toString().padStart(2, '0') }
        return ""
    }
    fun inject(name: String, label: String, year: String): String {
        if (name.isBlank() || label.isBlank() || name.contains(label, ignoreCase = true)) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.substring(dot + 1).matches(Regex("[A-Za-z0-9]{1,10}"))) name.substring(dot) else ""
        val body = if (ext.isEmpty()) name else name.dropLast(ext.length)
        val season = Regex("__SE__|\\bS[0-9]{1,3}(?:[ ._-]*E[0-9]{1,5}(?:\\s*-\\s*(?:S[0-9]{1,3}\\s*)?E?[0-9]{1,5})?)?(?=$|[^A-Za-z0-9])", RegexOption.IGNORE_CASE).find(body)
        val yearMatch = year.takeIf { it.matches(Regex("[0-9]{4}")) }?.let { Regex("(?<![0-9])${Regex.escape(it)}(?![0-9])").find(body) }
        val end = (season ?: yearMatch)?.range?.last?.plus(1) ?: body.length
        return sanitizeMediaName(body.substring(0, end) + "." + label + body.substring(end) + ext)
    }
    fun resolve(targets: List<Target>): List<String> {
        require(targets.size <= 20_000)
        val counts = targets.groupingBy { it.parent to it.collisionName.lowercase(Locale.ROOT) }.eachCount()
        return targets.map { target ->
            if ((counts[target.parent to target.collisionName.lowercase(Locale.ROOT)] ?: 0) > 1)
                inject(target.name, tag(target.original, target.special), target.year)
            else target.name
        }
    }
}
