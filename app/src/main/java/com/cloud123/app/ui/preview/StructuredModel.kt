package com.cloud123.app.ui.preview

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

private const val MAX_TREE_NODES = 3000

enum class TreeValueType { OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL }

data class TreeNode(
    val label: String,
    val value: String = "",
    val type: TreeValueType = TreeValueType.OBJECT,
    val children: List<TreeNode> = emptyList(),
    val depth: Int = 0,
)

data class TreeDocument(
    val root: TreeNode,
    val truncated: Boolean = false,
    val total: Int = 0,
)

/** JSON / XML / YAML → 可折叠树。失败返回 null，由界面回落到源码文本。 */
fun structuredTreeOf(text: String, format: ReadingFormat): TreeDocument? = when (format) {
    ReadingFormat.JSON -> parseJsonTree(text)
    ReadingFormat.STRUCTURED -> if (text.trimStart().startsWith("<")) parseXmlTree(text) else parseYamlTree(text)
    else -> null
}

fun parseJsonTree(text: String): TreeDocument? = runCatching {
    com.cloud123.app.data.BackupValidation.depth(text, 64)
    require(!jsonInputExceedsTreeBudget(text)) { "结构化预览超过节点上限" }
    val root = Json.parseToJsonElement(text)
    val counter = Counter()
    val node = jsonNode("JSON", root, 0, counter)
    TreeDocument(node, counter.value > MAX_TREE_NODES, counter.value)
}.getOrNull()

/** Bound structural tokens before kotlinx.serialization allocates the full JsonElement tree. */
internal fun jsonInputExceedsTreeBudget(text: String): Boolean {
    var tokens = 0
    var quoted = false
    var escaped = false
    for (char in text) {
        if (quoted) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> quoted = false
            }
            continue
        }
        if (char == '"') {
            quoted = true
        } else if (char == '{' || char == '[' || char == ',' || char == ':') {
            tokens++
            if (tokens > MAX_TREE_NODES * 2) return true
        }
    }
    return false
}

private fun jsonNode(label: String, element: JsonElement, depth: Int, counter: Counter): TreeNode {
    require(depth <= 64 && ++counter.value <= MAX_TREE_NODES) { "结构化预览超过节点或嵌套上限" }
    return when (element) {
        is JsonObject -> TreeNode(
            label = label,
            type = TreeValueType.OBJECT,
            depth = depth,
            children = element.entries.map { (key, value) -> jsonNode(key, value, depth + 1, counter) },
        )
        is JsonArray -> TreeNode(
            label = label,
            type = TreeValueType.ARRAY,
            depth = depth,
            children = element.mapIndexed { index, value -> jsonNode("[$index]", value, depth + 1, counter) },
        )
        is JsonNull -> TreeNode(label, "null", TreeValueType.NULL, depth = depth)
        is JsonPrimitive -> when {
            element.isString -> TreeNode(label, element.content, TreeValueType.STRING, depth = depth)
            element.content == "true" || element.content == "false" ->
                TreeNode(label, element.content, TreeValueType.BOOLEAN, depth = depth)
            else -> TreeNode(label, element.content, TreeValueType.NUMBER, depth = depth)
        }
    }
}

private class Counter(var value: Int = 0)

fun parseXmlTree(text: String): TreeDocument? = runCatching {
    OfficeArchiveReader.validateXml(text, maximumNodes = MAX_TREE_NODES)
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }
    val document = factory.newDocumentBuilder()
        .parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    val counter = Counter()
    val root = xmlNode(document.documentElement, 0, counter)
    TreeDocument(root, counter.value > MAX_TREE_NODES, counter.value)
}.getOrNull()

private fun xmlNode(element: Element, depth: Int, counter: Counter): TreeNode {
    require(depth <= 64 && ++counter.value <= MAX_TREE_NODES) { "结构化预览超过节点或嵌套上限" }
    val attrs = buildString {
        val map = element.attributes
        for (i in 0 until map.length) {
            val attr = map.item(i)
            if (isNotEmpty()) append(' ')
            append(attr.nodeName).append("=\"").append(attr.nodeValue).append('"')
        }
    }
    val childElements = buildList {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child is Element) add(child)
        }
    }
    val ownText = buildString {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == org.w3c.dom.Node.TEXT_NODE || child.nodeType == org.w3c.dom.Node.CDATA_SECTION_NODE) {
                append(child.nodeValue.orEmpty())
            }
        }
    }.trim()
    return if (childElements.isEmpty()) {
        TreeNode(element.tagName, if (attrs.isNotBlank()) "$attrs · $ownText" else ownText, TreeValueType.STRING, depth = depth)
    } else {
        TreeNode(
            label = element.tagName,
            value = attrs,
            type = TreeValueType.OBJECT,
            depth = depth,
            children = childElements.map { xmlNode(it, depth + 1, counter) },
        )
    }
}

private data class MutableYamlNode(
    val label: String,
    val value: String,
    val depth: Int,
    val children: MutableList<MutableYamlNode> = mutableListOf(),
)

fun parseYamlTree(text: String): TreeDocument? {
    val roots = mutableListOf<MutableYamlNode>()
    val stack = mutableListOf<MutableYamlNode>()
    var parsed = 0
    var truncated = false
    text.lineSequence().forEach { raw ->
        if (raw.isBlank()) return@forEach
        if (parsed >= MAX_TREE_NODES) { truncated = true; return@forEach }
        val trimmed = raw.trimStart()
        if (trimmed.startsWith("#") || trimmed == "---" || trimmed == "...") return@forEach
        val indent = raw.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) 0 else it } / 2
        val content = trimmed.removePrefix("- ").let { if (trimmed.startsWith("- ")) "• $it" else it }
        val colon = content.indexOf(':')
        val label: String
        val value: String
        if (colon > 0 && !content.startsWith("• ")) {
            label = content.substring(0, colon).trim()
            value = content.substring(colon + 1).trim()
        } else {
            label = content
            value = ""
        }
        if (stack.size >= 64 && stack.last().depth < indent) return null
        val node = MutableYamlNode(label, value, indent)
        while (stack.isNotEmpty() && stack.last().depth >= indent) stack.removeAt(stack.lastIndex)
        if (stack.isEmpty()) roots += node else stack.last().children += node
        stack += node
        parsed++
    }
    if (parsed == 0) return null
    fun freeze(node: MutableYamlNode): TreeNode = TreeNode(
        label = node.label,
        value = node.value,
        type = if (node.children.isEmpty()) TreeValueType.STRING else TreeValueType.OBJECT,
        depth = node.depth,
        children = node.children.map(::freeze),
    )
    val root = TreeNode(
        "YAML",
        type = TreeValueType.OBJECT,
        children = roots.map(::freeze),
    )
    return TreeDocument(root, truncated, parsed)
}

data class NfoInfo(
    val title: String,
    val originalTitle: String,
    val year: String,
    val rating: String,
    val genres: String,
    val runtime: String,
    val studio: String,
    val director: String,
    val actors: String,
    val plot: String,
    val fields: List<Pair<String, String>>,
)

/** Emby / Kodi NFO：影视信息卡片；解析失败返回 null 走纯文本。 */
fun parseNfo(text: String): NfoInfo? = runCatching {
    OfficeArchiveReader.validateXml(text)
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    }
    val document = factory.newDocumentBuilder()
        .parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    val root = document.documentElement ?: return@runCatching null
    fun tag(name: String): String {
        val nodes = root.getElementsByTagName(name)
        if (nodes.length == 0) return ""
        return nodes.item(0).textContent.orEmpty().trim()
    }
    fun tags(name: String): List<String> {
        val nodes = root.getElementsByTagName(name)
        return (0 until nodes.length).mapNotNull { nodes.item(it).textContent?.trim()?.takeIf(String::isNotEmpty) }
    }
    val actors = run {
        val nodes = root.getElementsByTagName("actor")
        (0 until nodes.length).mapNotNull { index ->
            val actor = nodes.item(index) as? Element ?: return@mapNotNull null
            val name = actor.getElementsByTagName("name").item(0)?.textContent?.trim().orEmpty()
            val role = actor.getElementsByTagName("role").item(0)?.textContent?.trim().orEmpty()
            when {
                name.isBlank() -> null
                role.isBlank() -> name
                else -> "$name（$role）"
            }
        }.take(10)
    }
    val fields = buildList {
        fun add(label: String, value: String) {
            if (value.isNotBlank()) add(label to value)
        }
        add("标题", tag("title"))
        add("原名", tag("originaltitle"))
        add("年份", tag("year"))
        add("首播", tag("premiered").ifBlank { tag("aired") })
        add("评分", tag("rating").ifBlank { tag("voteaverage") })
        add("类型", tags("genre").joinToString(" / "))
        add("制片公司", tag("studio"))
        add("片长", tag("runtime").let { if (it.isNotBlank()) "$it 分钟" else "" })
        add("导演", tags("director").joinToString(" / "))
        add("编剧", tags("credits").joinToString(" / "))
        add("演员", actors.joinToString(" / "))
        add("简介", tag("plot").ifBlank { tag("outline") })
    }
    NfoInfo(
        title = tag("title"),
        originalTitle = tag("originaltitle"),
        year = tag("year"),
        rating = tag("rating").ifBlank { tag("voteaverage") },
        genres = tags("genre").joinToString(" / "),
        runtime = tag("runtime").let { if (it.isNotBlank()) "$it 分钟" else "" },
        studio = tag("studio"),
        director = tags("director").joinToString(" / "),
        actors = actors.joinToString(" / "),
        plot = tag("plot").ifBlank { tag("outline") },
        fields = fields,
    )
}.getOrNull()
