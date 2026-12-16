package com.cloud123.app.data

import com.google.re2j.Pattern

/** 只提供有界线性时间正则；不以另起线程/超时等待掩盖无法中断的回溯匹配。 */
internal object SafeRenameRegex {
    private const val MAX_PATTERN = 512
    private const val MAX_TEXT = 4096
    fun validate(pattern: String) { compile(pattern, true) }
    private fun compile(pattern: String, caseSensitive: Boolean): Pattern {
        require(pattern.length <= MAX_PATTERN) { "正则表达式超过512字符上限" }
        return try { Pattern.compile(pattern, if (caseSensitive) 0 else Pattern.CASE_INSENSITIVE) }
        catch (error: com.google.re2j.PatternSyntaxException) {
            throw IllegalArgumentException("正则无效或包含不支持的环视/回溯引用，请改写规则", error)
        }
    }
    fun replace(text: String, pattern: String, replacement: String, caseSensitive: Boolean, firstOnly: Boolean): String {
        require(text.length <= MAX_TEXT && replacement.length <= MAX_TEXT) { "正则输入或替换文本超过上限" }
        val matcher = compile(pattern, caseSensitive).matcher(text)
        val result = StringBuffer()
        while (matcher.find()) {
            // 单次展开最多输入长度×替换引用个数；先限制模板长度和分组引用，再逐次限输出。
            require(replacement.length.toLong() * maxOf(1, text.length) <= 2L * 1024 * 1024) { "正则替换展开超过上限" }
            matcher.appendReplacement(result, replacement)
            require(result.length <= MAX_TEXT) { "规则生成的名称超过预览上限" }
            if (firstOnly) break
        }
        matcher.appendTail(result)
        require(result.length <= MAX_TEXT) { "规则生成的名称超过预览上限" }
        return result.toString()
    }
}
