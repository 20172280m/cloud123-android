package com.cloud123.app.data

/** 公共前后缀只在分词/括号边界裁切，不把 Show01/Show02 的共同数字前半截裁坏。 */
internal object RenameAffixes {
    private const val OPEN = "[【(（{「『《<〈"
    private const val CLOSE = "]】)）}」』》>〉"
    private const val SEPARATORS = "-_.@#~+,，、;；:：!！|&=·—"
    private val videos = setOf("mkv", "mp4", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpeg", "mpg", "3gp", "ts", "m2ts", "mts", "vob", "rm", "rmvb", "ogm", "ogv", "mxf")
    private val companions = setOf("srt", "ass", "ssa", "smi", "vtt", "sub", "idx", "sup", "lrc", "nfo")
    private fun stem(name: String, folder: Boolean): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (folder || dot <= 0 || dot == name.lastIndex) name to "" else name.substring(0, dot) to name.substring(dot)
    }
    private fun chars(text: String) = text.codePoints().toArray().map { String(Character.toChars(it)) }
    private fun delimiter(char: String) = char.isBlank() || char.length == 1 && char[0] in OPEN + CLOSE + SEPARATORS
    private fun commonLength(values: List<List<String>>, suffix: Boolean, checkActive: () -> Unit): Int {
        var common = values.minOf { it.size }
        val first = values.first()
        for (value in values) {
            checkActive()
            var length = 0
            while (length < common && (if (suffix) value[value.lastIndex - length] == first[first.lastIndex - length] else value[length] == first[length])) length++
            common = length
        }
        val boundaries = values.map { value ->
            checkActive()
            val allowed = BooleanArray(value.size + 1)
            val content = IntArray(value.size + 1)
            var depth = 0
            for (i in 0..value.size) {
                if (i > 0) {
                    val c = value[i - 1]
                    if (c.length == 1 && c[0] in OPEN) depth++
                    if (c.length == 1 && c[0] in CLOSE) depth = (depth - 1).coerceAtLeast(0)
                    content[i] = content[i - 1] + if (delimiter(c)) 0 else 1
                }
                allowed[i] = depth == 0 && (i == 0 || i == value.size || delimiter(value[i - 1]) || delimiter(value[i]))
            }
            allowed to content
        }
        while (common > 0) {
            checkActive()
            if (values.indices.all { i ->
                val (allowed, content) = boundaries[i]
                val cut = if (suffix) values[i].size - common else common
                allowed[cut] && (if (suffix) content[cut] > 0 else content.last() - content[cut] > 0)
            }) return common
            common--
        }
        return 0
    }
    fun apply(originals: List<RenameItem>, names: List<String>, rule: RenameRule, checkActive: () -> Unit = {}): List<String> {
        require(originals.size == names.size)
        val paired = mutableMapOf<Int, Int>()
        if (rule.syncCompanions) {
            val videoIndex = originals.indices.filter { !originals[it].isFolder && originals[it].name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in videos }
                .groupBy { originals[it].parentId }.mapValues { (_, ids) -> ids.groupBy { stem(originals[it].name, false).first } }
            for (i in originals.indices) {
                checkActive()
                val file = originals[i]
                if (file.isFolder || file.name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) !in companions) continue
                val candidates = videoIndex[file.parentId] ?: continue
                var dot = file.name.lastIndexOf('.')
                while (dot > 0) {
                    val match = candidates[file.name.substring(0, dot)]
                    // 同名不同容器视频存在时不猜配。
                    if (match != null) { if (match.size == 1) paired[i] = match.single(); break }
                    dot = file.name.lastIndexOf('.', dot - 1)
                }
            }
        }
        val primary = names.indices.filterNot { it in paired }
        val stems = primary.map { chars(stem(names[it], originals[it].isFolder).first) }
        val output = names.toMutableList()
        if (stems.size >= 2) {
            val prefix = if (rule.stripPrefix) commonLength(stems, false, checkActive) else 0
            val remainders = stems.map { it.drop(prefix) }
            val suffix = if (rule.stripSuffix) commonLength(remainders, true, checkActive) else 0
            primary.forEach { i ->
                checkActive()
                val (base, ext) = stem(names[i], originals[i].isFolder)
                val cut = chars(base).drop(if (rule.stripPrefix) prefix else 0).dropLast(if (rule.stripSuffix) suffix else 0).joinToString("").trim()
                output[i] = cut + ext
            }
        }
        paired.forEach { (child, parent) ->
            val oldBase = stem(originals[parent].name, false).first
            val newBase = stem(output[parent], false).first
            output[child] = newBase + originals[child].name.substring(oldBase.length)
        }
        return output
    }
}
