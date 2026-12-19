package com.cloud123.app.data

/** RFC-4180 风格有界 CSV 解析与映射工具，供「基于 CSV 文件重命名」使用。 */
object CsvRenameParser {
    const val MAX_CSV_CHARS = 512 * 1024
    const val MAX_CSV_ROWS = 10_000

    data class CsvSummary(
        val totalRows: Int,
        val columnCount: Int,
        val columnLabels: List<String>,
        val matchedCount: Int,
    )

    internal data class Lookup(
        val exact: Map<String, String>,
        val ignoreCase: Map<String, String>,
        val orderedNewNames: List<String>,
    )

    fun parseRows(rawText: String): List<List<String>> {
        if (rawText.isBlank()) return emptyList()
        require(rawText.length <= MAX_CSV_CHARS) { "CSV 文件过大，请控制在 512 KB 以内" }
        val text = rawText.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString().trim())
                        field.setLength(0)
                    }
                    '\r', '\n' -> {
                        if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                        currentRow.add(field.toString().trim())
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                            require(rows.size <= MAX_CSV_ROWS) { "CSV 记录超过 $MAX_CSV_ROWS 行上限" }
                        }
                        currentRow.clear()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        currentRow.add(field.toString().trim())
        if (currentRow.any { it.isNotEmpty() }) {
            rows.add(currentRow.toList())
            require(rows.size <= MAX_CSV_ROWS) { "CSV 记录超过 $MAX_CSV_ROWS 行上限" }
        }
        return rows
    }

    internal fun buildLookup(rawText: String, rule: RenameRule): Lookup {
        val allRows = parseRows(rawText)
        if (allRows.isEmpty()) return Lookup(emptyMap(), emptyMap(), emptyList())
        val dataRows = if (rule.csvSkipHeader) allRows.drop(1) else allRows
        val singleColOrder = rule.csvMatchBy == "order" && rule.csvNewCol !in 0..<(allRows.maxOfOrNull { it.size } ?: 0)
        val newCol = if (singleColOrder) 0 else rule.csvNewCol
        val exact = LinkedHashMap<String, String>(dataRows.size)
        val ci = LinkedHashMap<String, String>(dataRows.size)
        val ordered = mutableListOf<String>()
        for (row in dataRows) {
            val target = row.getOrNull(newCol).orEmpty().trim()
            ordered += target
            if (target.isEmpty() || rule.csvMatchBy == "order") continue
            val key = row.getOrNull(rule.csvOldCol).orEmpty().trim()
            if (key.isEmpty()) continue
            exact.putIfAbsent(key, target)
            ci.putIfAbsent(key.lowercase(), target)
        }
        return Lookup(exact, ci, ordered)
    }

    internal fun applyLookup(
        lookup: Lookup,
        rule: RenameRule,
        item: RenameItem,
        stem: String,
        extension: String,
        index: Int,
        keepExtension: Boolean,
    ): String {
        val rawTarget = when (rule.csvMatchBy) {
            "order" -> lookup.orderedNewNames.getOrNull(index).orEmpty()
            else -> {
                val key = when (rule.csvMatchBy) {
                    "id" -> item.id
                    "full" -> if (extension.isEmpty() || item.isFolder) stem else "$stem.$extension"
                    else -> stem
                }
                lookup.exact[key] ?: lookup.ignoreCase[key.lowercase()] ?: ""
            }
        }.trim()
        if (rawTarget.isEmpty()) return stem
        // 保留扩展名时，若 CSV 目标末尾已重复携带相同扩展名，先剥离一次避免写成 name.mp4.mp4。
        return if (keepExtension && !item.isFolder && extension.isNotEmpty() &&
            rawTarget.endsWith(".$extension", ignoreCase = true) &&
            rawTarget.length > extension.length + 1
        ) {
            rawTarget.substring(0, rawTarget.length - extension.length - 1)
        } else {
            rawTarget
        }
    }

    fun summarize(rawText: String, rule: RenameRule, items: List<RenameItem>, keepExtension: Boolean): CsvSummary {
        val rows = runCatching { parseRows(rawText) }.getOrDefault(emptyList())
        if (rows.isEmpty()) return CsvSummary(0, 0, emptyList(), 0)
        val colCount = rows.maxOf { it.size }
        val firstRow = rows.first()
        val labels = (0 until colCount).map { idx ->
            val header = firstRow.getOrNull(idx).orEmpty().take(16)
            if (rule.csvSkipHeader && header.isNotEmpty()) "第 ${idx + 1} 列（$header）" else "第 ${idx + 1} 列"
        }
        val lookup = runCatching { buildLookup(rawText, rule) }.getOrNull()
        var matched = 0
        if (lookup != null) {
            items.forEachIndexed { idx, item ->
                val dot = if (item.isFolder) -1 else item.name.lastIndexOf('.')
                val stem = if (keepExtension && dot > 0 && dot < item.name.lastIndex) item.name.substring(0, dot) else item.name
                val ext = if (keepExtension && dot > 0 && dot < item.name.lastIndex) item.name.substring(dot + 1) else ""
                val resolved = applyLookup(lookup, rule, item, stem, ext, idx, keepExtension)
                if (resolved != stem && resolved.isNotEmpty()) matched++
            }
        }
        val dataRows = if (rule.csvSkipHeader) (rows.size - 1).coerceAtLeast(0) else rows.size
        return CsvSummary(dataRows, colCount, labels, matched)
    }
}
