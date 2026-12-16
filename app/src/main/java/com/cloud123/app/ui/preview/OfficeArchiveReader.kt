package com.cloud123.app.ui.preview

import com.cloud123.app.data.BoundedInput
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/** 不把图片等忽略条目交给 closeEntry 无界解压；每个条目都计入总解压预算。 */
internal object OfficeArchiveReader {
    const val MAX_EXPANDED = 80L * 1024 * 1024
    const val MAX_XML = 12L * 1024 * 1024
    fun read(bytes: ByteArray, checkActive: () -> Unit = {}): Map<String, String> {
        val files = linkedMapOf<String, String>()
        val names = mutableSetOf<String>()
        var expanded = 0L
        var entries = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                checkActive()
                val entry = zip.nextEntry ?: break
                require(++entries <= 10_000) { "文档压缩条目过多" }
                val name = entry.name.replace('\\', '/')
                require(name.length <= 1024 && !name.startsWith('/') && name.split('/').none { it == ".." } && names.add(name)) { "文档压缩路径无效或重复" }
                val xml = !entry.isDirectory && (name.endsWith(".xml") || name.endsWith(".rels"))
                val remaining = MAX_EXPANDED - expanded
                require(remaining > 0) { "文档解压后过大" }
                val limit = if (xml) minOf(MAX_XML, remaining) else remaining
                if (xml) {
                    val content = BoundedInput.read(zip, limit, checkActive)
                    expanded += content.size
                    files[name] = content.toString(Charsets.UTF_8)
                } else {
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        checkActive()
                        val n = zip.read(buffer, 0, minOf(buffer.size.toLong(), MAX_EXPANDED - expanded + 1).toInt())
                        if (n < 0) break
                        require(expanded + n <= MAX_EXPANDED) { "文档解压后过大" }
                        expanded += n
                    }
                }
            }
        }
        return files
    }

    /** DOM 构建之前检查深度、节点和实体声明，避免小型深层 XML 触发栈或堆耗尽。 */
    fun validateXml(text: String, maximumNodes: Int = 100_000) {
        require(maximumNodes in 1..100_000)
        require(!Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) { "不支持含 DTD 或实体声明的 Office XML" }
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        val reader = factory.newSAXParser().xmlReader
        runCatching { reader.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val handler = object : DefaultHandler() {
            var depth = 0
            var nodes = 0
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                require(++depth <= 64 && ++nodes <= maximumNodes) { "Office XML 嵌套或节点超过上限" }
            }
            override fun endElement(uri: String?, localName: String?, qName: String?) { depth-- }
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource = throw SAXException("禁止外部 XML 实体")
        }
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.errorHandler = handler
        reader.parse(InputSource(java.io.StringReader(text)))
    }
}
