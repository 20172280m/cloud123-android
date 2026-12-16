package com.cloud123.app.ui.preview

import kotlinx.coroutines.ensureActive
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import java.util.zip.ZipInputStream

/** 自研 OOXML 解析结果：只取阅读所需文本与轻量结构，不还原版式。 */
sealed interface OfficeDocument {
    data class Docx(val blocks: List<DocxBlock>, val truncated: Boolean = false) : OfficeDocument
    data class Xlsx(val sheets: List<Sheet>, val truncated: Boolean = false) : OfficeDocument
    data class Pptx(val slides: List<Slide>, val truncated: Boolean = false) : OfficeDocument
}

sealed interface DocxBlock {
    data class Paragraph(
        val text: String,
        val headingLevel: Int = 0,
        val bullet: Boolean = false,
        val runs: List<DocxRun> = emptyList(),
    ) : DocxBlock
    data class Table(val rows: List<List<String>>) : DocxBlock
}

data class DocxRun(val text: String, val bold: Boolean = false, val italic: Boolean = false)

data class Sheet(val name: String, val rows: List<List<String>>)

data class Slide(val index: Int, val title: String, val lines: List<String>)

private const val MAX_DOCX_BLOCKS = 800
private const val MAX_DOCX_TABLE_ROWS = 200
private const val MAX_DOCX_TABLE_COLUMNS = 30
private const val MAX_DOCX_TABLE_CELLS = 2_000
private const val MAX_DOCX_CELL_CHARS = 512
private const val MAX_SHEET_ROWS = 200
private const val MAX_SHEET_COLUMNS = 30
private const val MAX_SLIDES = 60

suspend fun parseOfficeDocument(url: String, extension: String): OfficeDocument = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    val archive = fetchOfficeArchive(url)
    if (archive.isEmpty()) throw IllegalStateException("无法读取文档目录")
    when (extension.lowercase()) {
        "docx" -> parseDocx(archive)
        "xlsx" -> parseXlsx(archive)
        "pptx" -> parsePptx(archive)
        else -> throw IllegalStateException("暂不支持该 Office 格式")
    }
}

private const val MAX_OFFICE_BYTES = 40L * 1024 * 1024

/**
 * Office 文件先整包下载再用 ZipInputStream 在内存解析：DOCX/XLSX/PPTX 通常只有几 MB，
 * 一次 GET 比远程逐个 Range 读中央目录快一个数量级；40MB 上限避免异常大包占内存。
 */
private suspend fun fetchOfficeArchive(url: String): Map<String, String> {
    val bytes = downloadUrlBytes(url, MAX_OFFICE_BYTES)
    val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
    return OfficeArchiveReader.read(bytes) { job.ensureActive() }
}

typealias OfficeArchive = Map<String, String>

internal fun parseDocx(archive: OfficeArchive): OfficeDocument.Docx {
    val xml = archive["word/document.xml"]
        ?: throw IllegalStateException("DOCX 缺少正文")
    val document = parseXml(xml) ?: throw IllegalStateException("DOCX 正文解析失败")
    val body = document.documentElement ?: return OfficeDocument.Docx(emptyList())
    val blocks = mutableListOf<DocxBlock>()
    var seen = 0
    var truncated = false

    fun walk(element: Element) {
        if (blocks.size >= MAX_DOCX_BLOCKS) { truncated = true; return }
        for (child in element.childElements()) {
            when (child.localNameOrTag()) {
                "p" -> {
                    val block = docxParagraph(child)
                    if (block.text.isNotBlank()) {
                        blocks += block
                        seen++
                    }
                }
                "tbl" -> {
                    val sourceRows = child.childElements().filter { it.localNameOrTag() == "tr" }
                    if (sourceRows.size > MAX_DOCX_TABLE_ROWS) truncated = true
                    val rows = mutableListOf<List<String>>()
                    var cellBudget = MAX_DOCX_TABLE_CELLS
                    for ((rowIndex, row) in sourceRows.take(MAX_DOCX_TABLE_ROWS).withIndex()) {
                        val sourceCells = row.childElements().filter { it.localNameOrTag() == "tc" }
                        val allowed = minOf(sourceCells.size, MAX_DOCX_TABLE_COLUMNS, cellBudget)
                        if (allowed < sourceCells.size) truncated = true
                        if (allowed == 0 && sourceCells.isNotEmpty()) {
                            truncated = true
                            break
                        }
                        rows += sourceCells.take(allowed).map { cell ->
                            val text = textOf(cell, "t").trim()
                            if (text.length > MAX_DOCX_CELL_CHARS) truncated = true
                            text.take(MAX_DOCX_CELL_CHARS)
                        }
                        cellBudget -= allowed
                        if (cellBudget == 0 && rowIndex < sourceRows.take(MAX_DOCX_TABLE_ROWS).lastIndex) {
                            truncated = true
                            break
                        }
                    }
                    if (rows.isNotEmpty()) {
                        blocks += DocxBlock.Table(rows)
                        seen++
                    }
                }
                "sdt", "sdtContent", "body" -> walk(child)
            }
            if (blocks.size >= MAX_DOCX_BLOCKS) return
        }
    }
    walk(body)
    return OfficeDocument.Docx(blocks, truncated || seen >= MAX_DOCX_BLOCKS)
}

private fun docxParagraph(paragraph: Element): DocxBlock.Paragraph {
    val pPr = paragraph.childElements().firstOrNull { it.localNameOrTag() == "pPr" }
    val style = pPr?.childElements()?.firstOrNull { it.localNameOrTag() == "pStyle" }
        ?.getAttributeLocal("val").orEmpty()
    val outline = pPr?.childElements()?.firstOrNull { it.localNameOrTag() == "outlineLvl" }
        ?.getAttributeLocal("val")?.toIntOrNull()
    val heading = parseHeadingLevel(style, outline)
    val bullet = pPr?.childElements()?.any { it.localNameOrTag() == "numPr" } == true
    val runs = paragraph.childElements()
        .filter { it.localNameOrTag() == "r" }
        .mapNotNull { run ->
            val text = textOf(run, "t")
            if (text.isEmpty()) return@mapNotNull null
            val rPr = run.childElements().firstOrNull { it.localNameOrTag() == "rPr" }
            DocxRun(
                text = text,
                bold = rPr?.childElements()?.any { it.localNameOrTag() == "b" } == true,
                italic = rPr?.childElements()?.any { it.localNameOrTag() == "i" } == true,
            )
        }
    return DocxBlock.Paragraph(
        text = textOf(paragraph, "t").trim(),
        headingLevel = heading,
        bullet = bullet,
        runs = runs,
    )
}

private fun parseHeadingLevel(style: String, outline: Int?): Int {
    val normalized = style.lowercase().replace(" ", "")
    val fromStyle = when {
        normalized.startsWith("heading") -> normalized.removePrefix("heading").toIntOrNull()
        normalized.startsWith("标题") -> normalized.removePrefix("标题").toIntOrNull()
        normalized == "title" -> 1
        normalized == "subtitle" -> 2
        else -> null
    }
    return (fromStyle ?: outline?.plus(1) ?: 0).coerceIn(0, 6)
}

private fun parseXlsx(archive: OfficeArchive): OfficeDocument.Xlsx {
    val shared = archive["xl/sharedStrings.xml"]?.let { xml ->
        parseXml(xml)?.documentElement?.childElements()
            ?.filter { it.localNameOrTag() == "si" }
            ?.map { textOf(it, "t") }
            ?: emptyList()
    } ?: emptyList()

    val workbook = archive["xl/workbook.xml"]
        ?: throw IllegalStateException("XLSX 缺少工作簿")
    val workbookDoc = parseXml(workbook) ?: throw IllegalStateException("XLSX 工作簿解析失败")
    val sheets = workbookDoc.documentElement?.childElements()
        ?.firstOrNull { it.localNameOrTag() == "sheets" }
        ?.childElements()
        ?.filter { it.localNameOrTag() == "sheet" }
        ?: emptyList()

    val rels = archive["xl/_rels/workbook.xml.rels"]?.let { xml ->
        parseXml(xml)?.documentElement?.childElements()?.associate { rel ->
            rel.getAttributeLocal("Id") to rel.getAttributeLocal("Target")
        }.orEmpty()
    } ?: emptyMap()

    val result = mutableListOf<Sheet>()
    var truncated = false
    for (sheet in sheets.take(12)) {
        val name = sheet.getAttributeLocal("name").ifBlank { "工作表" }
        val relId = sheet.getAttributeLocal("id", "r")
        val target = rels[relId] ?: continue
        val path = normalizeZipPath(target)
        val xml = archive[path] ?: continue
        val doc = parseXml(xml) ?: continue
        val sheetData = doc.documentElement?.childElements()?.firstOrNull { it.localNameOrTag() == "sheetData" }
        val rows = mutableListOf<List<String>>()
        sheetData?.childElements()?.filter { it.localNameOrTag() == "row" }?.forEach { row ->
            if (rows.size >= MAX_SHEET_ROWS) {
                truncated = true
                return@forEach
            }
            val values = MutableList(MAX_SHEET_COLUMNS) { "" }
            row.childElements().filter { it.localNameOrTag() == "c" }.forEach { cell ->
                val index = columnIndex(cell.getAttributeLocal("r"))
                if (index !in values.indices) return@forEach
                val type = cell.getAttributeLocal("t")
                val raw = cell.childElements().firstOrNull { it.localNameOrTag() == "v" }?.textContent.orEmpty()
                values[index] = when (type) {
                    "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                    "inlineStr" -> textOf(cell, "t")
                    else -> raw
                }
            }
            var last = values.indexOfLast { it.isNotBlank() }
            if (last < 0) last = 0
            if (values.any { it.isNotBlank() }) rows += values.take(last + 1)
        }
        result += Sheet(name, rows)
    }
    if (sheets.size > 12) truncated = true
    if (result.isEmpty()) throw IllegalStateException("XLSX 没有可读工作表")
    return OfficeDocument.Xlsx(result, truncated)
}

private fun parsePptx(archive: OfficeArchive): OfficeDocument.Pptx {
    val slideNames = archive.keys.filter { Regex("^ppt/slides/slide\\d+\\.xml$").matches(it) }
        .sortedBy { Regex("(\\d+)").find(it)?.value?.toIntOrNull() ?: 0 }
    if (slideNames.isEmpty()) throw IllegalStateException("PPTX 没有幻灯片")
    val slides = mutableListOf<Slide>()
    for ((index, name) in slideNames.take(MAX_SLIDES).withIndex()) {
        val xml = archive[name] ?: continue
        val doc = parseXml(xml) ?: continue
        val paragraphs = doc.documentElement?.childElements()
            ?.flatMap { it.descendantsByTag("p") }
            ?.map { textOf(it, "t").trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        if (paragraphs.isEmpty()) continue
        slides += Slide(
            index = index + 1,
            title = paragraphs.first().take(80),
            lines = paragraphs.drop(1).take(30),
        )
    }
    return OfficeDocument.Pptx(slides, slideNames.size > MAX_SLIDES)
}

private fun normalizeZipPath(target: String): String {
    var path = target.replace('\\', '/').trim()
    if (path.startsWith("/")) path = path.removePrefix("/")
    if (path.startsWith("xl/")) return path
    return "xl/$path"
}

private fun columnIndex(reference: String): Int {
    var value = 0
    for (ch in reference) {
        if (ch !in 'A'..'Z') break
        value = value * 26 + (ch - 'A' + 1)
    }
    return (value - 1).coerceAtLeast(0)
}

private fun parseXml(text: String) = runCatching {
    OfficeArchiveReader.validateXml(text)
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }
    factory.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
}.getOrNull()

private fun Element.localNameOrTag(): String = localName ?: tagName.substringAfter(':')

private fun Element.childElements(): List<Element> = buildList {
    val children = childNodes
    for (i in 0 until children.length) {
        val node = children.item(i)
        if (node is Element) add(node)
    }
}

private fun Element.getAttributeLocal(name: String, namespacePrefix: String? = null): String {
    if (namespacePrefix != null) {
        val value = getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", name)
        if (value.isNotBlank()) return value
        getAttribute("$namespacePrefix:$name").takeIf { it.isNotBlank() }?.let { return it }
    }
    if (hasAttribute(name)) return getAttribute(name)
    val attrs = attributes
    for (i in 0 until attrs.length) {
        val attr = attrs.item(i)
        if (attr.localName == name || attr.nodeName == name || attr.nodeName.endsWith(":$name")) {
            return attr.nodeValue.orEmpty()
        }
    }
    return ""
}

private fun textOf(element: Element, tag: String): String {
    val nodes = element.getElementsByTagName("*")
    val out = StringBuilder()
    for (i in 0 until nodes.length) {
        val node = nodes.item(i)
        if (node is Element && node.localNameOrTag() == tag) {
            out.append(node.textContent.orEmpty())
        }
    }
    return out.toString()
}

private fun Element.descendantsByTag(tag: String): List<Element> = buildList {
    val nodes = getElementsByTagName("*")
    for (i in 0 until nodes.length) {
        val node = nodes.item(i)
        if (node is Element && node.localNameOrTag() == tag) add(node)
    }
}
