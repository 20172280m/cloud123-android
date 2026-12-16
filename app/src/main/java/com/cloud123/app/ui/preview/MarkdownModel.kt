package com.cloud123.app.ui.preview

/**
 * Markdown 受控子集解析：标题 / 段落 / 引用 / 有序与无序列表 / 任务列表 /
 * 围栏代码 / 分隔线 / 管道表格。不追求 CommonMark 全量，目标是 Typora 式阅读排版。
 */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class ListItem(
        val text: String,
        val ordered: Boolean,
        val number: Int,
        val depth: Int,
        val checked: Boolean? = null,
    ) : MarkdownBlock
    data class Code(val language: String, val code: String) : MarkdownBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private val headingRegex = Regex("^(#{1,6})\\s+(.*)$")
private val orderedRegex = Regex("^(\\s*)(\\d{1,3})[.)]\\s+(.*)$")
private val bulletRegex = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val fenceRegex = Regex("^\\s*(```+|~~~+)\\s*([\\w#+.-]*)\\s*$")
private val dividerRegex = Regex("^\\s*([-*_])(?:\\s*\\1){2,}\\s*$")
private val tableDividerRegex = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$")

fun parseMarkdown(source: String, maxBlocks: Int = 5000): List<MarkdownBlock> {
    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0

    fun add(block: MarkdownBlock) {
        if (blocks.size < maxBlocks) blocks += block
    }

    while (i < lines.size && blocks.size < maxBlocks) {
        val line = lines[i]
        val trimmed = line.trim()
        if (trimmed.isEmpty()) {
            i++
            continue
        }

        val fenceMatch = fenceRegex.find(line)
        if (fenceMatch != null) {
            val fence = fenceMatch.groupValues[1]
            val language = fenceMatch.groupValues[2]
            val code = StringBuilder()
            i++
            while (i < lines.size) {
                val current = lines[i]
                if (current.trimStart().startsWith(fence)) {
                    i++
                    break
                }
                if (code.isNotEmpty()) code.append('\n')
                code.append(current)
                i++
            }
            add(MarkdownBlock.Code(language, code.toString()))
            continue
        }

        val heading = headingRegex.find(line)
        if (heading != null) {
            add(MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
            i++
            continue
        }

        // Setext：标题下一行是 === 或 ---。
        if (i + 1 < lines.size && trimmed.isNotEmpty()) {
            val underline = lines[i + 1].trim()
            if (underline.matches(Regex("^={3,}$")) || underline.matches(Regex("^-{3,}$"))) {
                add(MarkdownBlock.Heading(if (underline.startsWith("=")) 1 else 2, trimmed))
                i += 2
                continue
            }
        }

        if (dividerRegex.matches(line)) {
            add(MarkdownBlock.Divider)
            i++
            continue
        }

        if (trimmed.startsWith(">")) {
            val quote = mutableListOf<String>()
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                quote += lines[i].trimStart().removePrefix(">").removePrefix(" ").trimEnd()
                i++
            }
            add(MarkdownBlock.Quote(quote.joinToString("\n").trim()))
            continue
        }

        if (trimmed.contains('|') && i + 1 < lines.size && tableDividerRegex.matches(lines[i + 1])) {
            val header = splitTableRow(line)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                rows += splitTableRow(lines[i])
                i++
            }
            add(MarkdownBlock.Table(header, rows))
            continue
        }

        val ordered = orderedRegex.find(line)
        if (ordered != null) {
            val (checked, text) = parseCheckbox(ordered.groupValues[3].trim())
            add(
                MarkdownBlock.ListItem(
                    text = text,
                    ordered = true,
                    number = ordered.groupValues[2].toIntOrNull() ?: 1,
                    depth = indentDepth(ordered.groupValues[1]),
                    checked = checked,
                ),
            )
            i++
            continue
        }
        val bullet = bulletRegex.find(line)
        if (bullet != null) {
            val (checked, text) = parseCheckbox(bullet.groupValues[2].trim())
            add(
                MarkdownBlock.ListItem(
                    text = text,
                    ordered = false,
                    number = 0,
                    depth = indentDepth(bullet.groupValues[1]),
                    checked = checked,
                ),
            )
            i++
            continue
        }

        // 段落：收集到空行或下一个块级标记。
        val paragraph = mutableListOf<String>()
        while (i < lines.size) {
            val current = lines[i]
            if (current.isBlank()) break
            if (paragraph.isNotEmpty() && startsBlock(current, lines, i)) break
            paragraph += current.trim()
            i++
        }
        if (paragraph.isNotEmpty()) {
            add(MarkdownBlock.Paragraph(joinParagraph(paragraph)))
        }
    }
    return blocks
}

private fun indentDepth(indent: String): Int {
    val width = indent.fold(0) { acc, ch -> acc + if (ch == '\t') 4 else 1 }
    return (width / 2).coerceAtMost(8)
}

private fun parseCheckbox(text: String): Pair<Boolean?, String> {
    if (text.startsWith("[ ] ") || text.equals("[ ]", ignoreCase = true)) {
        return false to text.removePrefix("[ ]").trimStart()
    }
    if (text.startsWith("[x] ", ignoreCase = true) || text.equals("[x]", ignoreCase = true)) {
        return true to text.substring(3).trimStart()
    }
    return null to text
}

private fun startsBlock(line: String, lines: List<String>, index: Int): Boolean {
    val trimmed = line.trim()
    return headingRegex.matches(line) ||
        fenceRegex.matches(line) ||
        dividerRegex.matches(line) ||
        trimmed.startsWith(">") ||
        orderedRegex.matches(line) ||
        bulletRegex.matches(line) ||
        (trimmed.contains('|') && index + 1 < lines.size && tableDividerRegex.matches(lines[index + 1]))
}

private fun joinParagraph(lines: List<String>): String {
    val out = StringBuilder()
    lines.forEachIndexed { index, raw ->
        val hardBreak = raw.endsWith("  ")
        if (index > 0) out.append(if (hardBreak) '\n' else ' ')
        out.append(raw.trim())
    }
    return out.toString()
}

private fun splitTableRow(line: String): List<String> {
    var value = line.trim()
    if (value.startsWith("|")) value = value.substring(1)
    if (value.endsWith("|")) value = value.dropLast(1)
    return value.split('|').map { it.trim() }
}
