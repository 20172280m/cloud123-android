package com.cloud123.app.core

import com.google.re2j.Pattern
import java.util.LinkedHashMap
import kotlin.math.abs

/** 保留旧Android文本语义；显式启用鸿蒙语法时使用有界RE2子集，不执行脚本或回溯正则。 */
internal object RecognitionWords {
    const val LITERAL = "literal"
    const val HARMONY = "harmony"
    private const val MAX_TEXT = 4096
    private val numbers = Regex("[0-9零〇一二两兩三四五六七八九十百千万萬壹贰貳叁參肆伍陆陸柒捌玖拾佰仟廿卅卌]+")
    private data class Rule(val replace: Pattern? = null, val to: String = "", val region: Pattern? = null,
        val bodyGroup: Int = 0, val expression: String = "")
    private val cache = object : LinkedHashMap<List<String>, List<Rule>>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, List<Rule>>?) = size > 4
    }
    fun validate(lines: List<String>, mode: String) {
        require(mode == LITERAL || mode == HARMONY) { "未知识别词模式" }
        require(lines.size <= 1000 && lines.all { it.length <= 1024 && it.none { c -> c == '\n' || c == '\r' || c == '\u001F' } }) { "识别词限1000行，每行1024字符，不能含控制分隔符" }
        if (mode == HARMONY) compiled(lines)
    }
    private fun regex(value: String, flags: Int = 0): Pattern {
        require(value.length <= 512) { "识别词正则限512字符" }
        return try { Pattern.compile(value, flags) }
        catch (error: com.google.re2j.PatternSyntaxException) { throw IllegalArgumentException("识别词正则无效或含不支持的环视/回溯引用", error) }
    }
    private fun compiled(lines: List<String>): List<Rule> = synchronized(cache) {
        cache[lines] ?: lines.mapIndexedNotNull { index, raw ->
            val line = raw.trim()
            if (line.isBlank() || line.startsWith('#')) null else try { compile(line) }
            catch (error: Exception) { throw IllegalArgumentException("第${index + 1}行识别词：${error.message}", error) }
        }.also { cache[lines.toList()] = it }
    }
    private fun compile(line: String): Rule {
        val arrow = line.indexOf("=>")
        val offset = line.indexOf("<>")
        val shift = line.indexOf(">>")
        val combined = if (arrow >= 0 && offset > arrow) line.indexOf("&&", arrow + 2) else -1
        require((offset < 0 && shift < 0) || (offset >= 0 && shift > offset && (arrow < 0 || combined in (arrow + 2) until offset))) { "偏移格式应为 前标记 <> 后标记 >> EP+1；组合规则先写 替换 => 新词 &&" }
        val from = if (arrow >= 0) line.substring(0, arrow).trim() else if (offset < 0) line else ""
        val to = if (arrow >= 0) line.substring(arrow + 2, if (combined >= 0) combined else line.length).trim() else ""
        require(!to.contains("$`") && !to.contains("$'") && !to.contains("$<")) { "不支持替换中的前后文引用" }
        val replacement = if (arrow >= 0 || offset < 0) regex(from) else null
        if (offset < 0) return Rule(replacement, to)
        val front = line.substring(if (combined >= 0) combined + 2 else 0, offset).trim().ifEmpty { "^" }
        val back = line.substring(offset + 2, shift).trim().ifEmpty { "$" }
        val expression = line.substring(shift + 2).trim()
        evaluate(expression, 1)
        val body = regex(front).groupCount() + 2
        return Rule(replacement, to, regex("($front)([\\s\\S]*?)($back)", Pattern.MULTILINE), body, expression)
    }
    fun apply(text: String, lines: List<String>, mode: String = LITERAL, checkActive: () -> Unit = {}): String {
        require(text.length <= MAX_TEXT) { "识别文件名超过4096字符" }
        validate(lines, mode)
        var value = text
        if (mode == LITERAL) {
            for (line in lines) {
                checkActive()
                val raw = line.trim()
                if (raw.isBlank() || raw.startsWith('#')) continue
                val pair = raw.split("=>", limit = 2)
                val from = pair[0].trim()
                if (from.isNotEmpty()) value = value.replace(from, if (pair.size == 2) pair[1].trim() else " ", ignoreCase = true)
                require(value.length <= MAX_TEXT) { "识别词生成的文件名超过4096字符" }
            }
            return value
        }
        for (rule in compiled(lines)) {
            checkActive()
            var applied = false
            rule.replace?.let { pattern ->
                val matcher = pattern.matcher(value)
                value = replaceMatches(value, matcher, checkActive) {
                    applied = true
                    expand(rule.to, matcher)
                }
            }
            if (rule.region != null && (rule.replace == null || applied)) {
                val matcher = rule.region.matcher(value)
                value = replaceMatches(value, matcher, checkActive) {
                    val start = matcher.start(rule.bodyGroup) - matcher.start()
                    val end = matcher.end(rule.bodyGroup) - matcher.start()
                    val match = matcher.group()
                    val changed = numbers.replace(match.substring(start, end)) { number ->
                        checkActive()
                        val result = evaluate(rule.expression, chineseNumber(number.value)).toString()
                        if (number.value.all { it in '0'..'9' } && !result.startsWith('-')) result.padStart(number.value.length, '0') else result
                    }
                    match.substring(0, start) + changed + match.substring(end)
                }
            }
        }
        return value
    }
    /** 不使用appendReplacement的Java替换语义冒充JS；显式展开$&、$$、$1和\1。 */
    private fun expand(raw: String, matcher: com.google.re2j.Matcher): String {
        val source = raw.replace(Regex("\\\\([0-9]+)")) { "$" + it.groupValues[1] }
        val out = StringBuilder(); var i = 0
        while (i < source.length) {
            val c = source[i++]
            if (c != '$' || i == source.length) { out.append(c); continue }
            when (source[i]) {
                '$' -> { out.append('$'); i++ }
                '&' -> { out.append(matcher.group()); i++ }
                in '1'..'9' -> {
                    var group = source[i].digitToInt(); var count = 1
                    if (i + 1 < source.length && source[i + 1] in '0'..'9') {
                        val larger = group * 10 + source[i + 1].digitToInt()
                        if (larger <= matcher.groupCount()) { group = larger; count = 2 }
                    }
                    if (group <= matcher.groupCount()) { out.append(matcher.group(group).orEmpty()); i += count }
                    else out.append('$')
                }
                else -> out.append('$')
            }
            require(out.length <= MAX_TEXT) { "识别词替换展开过长" }
        }
        return out.toString()
    }
    private fun replaceMatches(text: String, matcher: com.google.re2j.Matcher, checkActive: () -> Unit, replacement: () -> String): String {
        val out = StringBuilder(); var end = 0
        while (matcher.find()) {
            checkActive()
            out.append(text, end, matcher.start()).append(replacement())
            require(out.length <= MAX_TEXT) { "识别词生成的文件名超过4096字符" }
            end = matcher.end()
        }
        out.append(text, end, text.length)
        require(out.length <= MAX_TEXT) { "识别词生成的文件名超过4096字符" }
        return out.toString()
    }
    internal fun chineseNumber(value: String): Int {
        require(value.length <= 32) { "集号过长" }
        require(value.isNotBlank()) { "集号为空" }
        if (value.all { it in '0'..'9' }) return value.toIntOrNull()?.also { require(it in 0..1_000_000) { "集号超过1000000上限" } }
            ?: throw IllegalArgumentException("集号过长")
        val digits = listOf("零〇", "一壹", "二两兩贰貳", "三叁參", "四肆", "五伍", "六陆陸", "七柒", "八捌", "九玖")
        var current = 0L; var section = 0L; var total = 0L
        for (c in value) {
            val digit = digits.indexOfFirst { c in it }
            when {
                digit >= 0 -> current = digit.toLong()
                c in "十拾百佰千仟" -> { val unit = when(c) { '十', '拾' -> 10; '百', '佰' -> 100; else -> 1000 }; section += (if (current == 0L) 1 else current) * unit; current = 0 }
                c in "廿卅卌" -> { section += when(c) { '廿' -> 20; '卅' -> 30; else -> 40 }; current = 0 }
                c in "万萬" -> { total += (section + current).takeIf { it != 0L }?.times(10000) ?: 10000L; section = 0; current = 0 }
                else -> error("无法识别集号：$value")
            }
            require(total + section + current <= 1_000_000) { "集号超过1000000上限" }
        }
        return (total + section + current).toInt()
    }
    internal fun evaluate(expression: String, episode: Int): Int {
        require(expression.length <= 256 && expression.isNotBlank()) { "集偏移表达式为空或超过256字符" }
        val source = expression.replace("EP", episode.toString())
        require(source.all { it in "0123456789+-*/%(). \t" }) { "集偏移只支持EP、数字、括号和 + - * / %" }
        var at = 0; var depth = 0
        fun skip() { while (at < source.length && source[at].isWhitespace()) at++ }
        fun checked(value: Double): Double { require(value.isFinite() && abs(value) <= 10_000_000) { "集偏移结果无效或过大" }; return value }
        lateinit var sum: () -> Double
        fun factor(): Double {
            require(++depth <= 32) { "集偏移括号或符号嵌套过深" }; skip()
            val c = source.getOrNull(at)
            val value = when (c) {
                '+', '-' -> { at++; val n = factor(); if(c == '-') -n else n }
                '(' -> { at++; val n = sum(); skip(); require(source.getOrNull(at) == ')') { "集偏移括号不完整" }; at++; n }
                else -> { val start = at; while (at < source.length && source[at] in "0123456789.") at++; require(at > start) { "集偏移缺少数字" }; source.substring(start, at).toDoubleOrNull() ?: error("集偏移数字无效") }
            }
            depth--; return checked(value)
        }
        fun product(): Double {
            var result = factor()
            while (true) {
                skip(); val op = source.getOrNull(at); if (op !in listOf('*','/','%')) return result
                at++; val right = factor(); require(op == '*' || right != 0.0) { "集偏移不能除以零" }
                result = checked(when(op) { '*' -> result * right; '/' -> result / right; else -> result % right })
            }
        }
        sum = {
            var result = product()
            while (true) {
                skip(); val op = source.getOrNull(at); if(op != '+' && op != '-') break
                at++; val right = product(); result = checked(if(op == '+') result + right else result - right)
            }
            result
        }
        val result = sum(); skip(); require(at == source.length) { "集偏移表达式无效" }
        require(abs(result) <= 1_000_000) { "集偏移结果超过1000000上限" }
        return result.toInt()
    }
}
