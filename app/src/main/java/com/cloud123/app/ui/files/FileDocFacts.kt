package com.cloud123.app.ui.files

import com.cloud123.app.ui.userMessage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.core.Http
import com.cloud123.app.data.MediaSourceRepository
import com.cloud123.app.data.RemoteZip
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.core.CancellableHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.io.InputStream

private val nfoHttpClient by lazy {
    Http.client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

internal data class DocFact(val label: String, val value: String)

/** NFO 结构化字段：只读文件头，不整包下载。 */
@Composable
fun DocumentFactsSection(file: PanFile) {
    val ext = fileExtOf(file.name).lowercase()
    if (file.isFolder || ext != "nfo") return
    var facts by remember(file.id) { mutableStateOf<List<DocFact>>(emptyList()) }
    var loading by remember(file.id) { mutableStateOf(true) }
    var error by remember(file.id) { mutableStateOf("") }

    LaunchedEffect(file.id) {
        loading = true
        error = ""
        try {
            facts = withContext(Dispatchers.IO) { readNfo(file) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            error = e.userMessage("读取失败")
            facts = emptyList()
        } finally {
            loading = false
        }
    }

    if (loading || error.isNotEmpty() || facts.isEmpty()) return

    DocumentFactsContent("NFO 信息", facts)
}

internal const val NFO_MAX_WINDOW_BYTES = 128 * 1024

internal fun readNfoWindow(
    status: Int,
    contentRange: String?,
    contentLength: Long,
    contentEncoding: String?,
    input: InputStream,
    checkActive: () -> Unit = {},
): ByteArray {
    require(contentEncoding.isNullOrBlank() || contentEncoding.equals("identity", ignoreCase = true)) {
        "NFO 响应使用了不支持的压缩编码"
    }
    require(contentLength < 0 || contentLength <= NFO_MAX_WINDOW_BYTES) {
        "NFO 响应超过128KiB预览上限，未整文件读取"
    }
    val expectedRangeLength = when (status) {
        206 -> {
            val match = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)")
                .matchEntire(contentRange.orEmpty()) ?: error("NFO Range 响应无效")
            val start = match.groupValues[1].toLongOrNull() ?: error("NFO Range 起点无效")
            val end = match.groupValues[2].toLongOrNull() ?: error("NFO Range 终点无效")
            val total = match.groupValues[3].toLongOrNull() ?: error("NFO Range 总长无效")
            require(start == 0L && end >= start && end < NFO_MAX_WINDOW_BYTES && total > end) {
                "NFO Range 响应超出请求范围"
            }
            end - start + 1
        }
        200 -> null // Some providers ignore Range; the hard stream limit still prevents whole-file reads.
        else -> error("HTTP $status")
    }
    if (expectedRangeLength != null && contentLength >= 0) {
        require(contentLength == expectedRangeLength) { "NFO Range 响应长度不匹配" }
    }
    val bytes = BoundedInput.read(input, NFO_MAX_WINDOW_BYTES.toLong(), checkActive)
    if (expectedRangeLength != null) require(bytes.size.toLong() == expectedRangeLength) { "NFO Range 响应被截断" }
    return bytes
}

private suspend fun readNfo(file: PanFile): List<DocFact> {
    val url = file.downloadUrl.takeIf { it.startsWith("http", true) }
        ?: MediaSourceRepository.downloadInfo(file)
    val request = Request.Builder().url(url)
        .header("Range", "bytes=0-${NFO_MAX_WINDOW_BYTES - 1}")
        .header("Accept-Encoding", "identity")
        .build()
    val text = CancellableHttp.use(nfoHttpClient.newCall(request)) { response, job ->
        readNfoWindow(
            status = response.code,
            contentRange = response.header("Content-Range"),
            contentLength = response.body?.contentLength() ?: -1L,
            contentEncoding = response.header("Content-Encoding"),
            input = response.body?.byteStream() ?: error("NFO 响应为空"),
            checkActive = { job.ensureActive() },
        ).toString(Charsets.UTF_8).trimStart('\uFEFF')
    }
    fun tag(name: String): String = Regex("(?is)<$name[^>]*>(.*?)</$name>")
        .find(text)?.groupValues?.get(1)
        ?.replace(Regex("<[^>]+>"), " ")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        .orEmpty()
    val facts = mutableListOf<DocFact>()
    fun add(label: String, value: String, max: Int = 160) {
        if (value.isNotBlank()) facts += DocFact(label, value.take(max))
    }
    add("标题", tag("title"))
    add("原名", tag("originaltitle"))
    add("年份", tag("year"))
    add("评分", tag("rating").ifBlank { tag("voteaverage") })
    add("类型", tag("genre"))
    add("制片公司", tag("studio"))
    add("片长", tag("runtime").let { if (it.isNotBlank()) "$it 分钟" else "" })
    add("导演", tag("director"))
    val actors = Regex("(?is)<actor[^>]*>.*?<name[^>]*>(.*?)</name>.*?</actor>")
        .findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.take(3).toList()
    add("演员", actors.joinToString(" / "))
    add("简介", tag("plot"), max = 220)
    return facts.take(10)
}

private val archiveExts = setOf("zip", "cbz")
private val officeExts = setOf("docx", "xlsx", "pptx")

/** 压缩包目录 / Office 文档结构：远程读 ZIP 中央目录与指定条目，不解压整包。 */
@Composable
fun ArchiveFactsSection(file: PanFile) {
    val ext = fileExtOf(file.name).lowercase()
    if (file.isFolder || ext !in archiveExts && ext !in officeExts) return
    var facts by remember(file.id) { mutableStateOf<List<DocFact>>(emptyList()) }
    var title by remember(file.id) { mutableStateOf("") }
    var loading by remember(file.id) { mutableStateOf(true) }

    LaunchedEffect(file.id) {
        loading = true
        var computedTitle = ""
        facts = try {
            val url = file.downloadUrl.takeIf { it.startsWith("http", true) }
                ?: MediaSourceRepository.downloadInfo(file)
            withContext(Dispatchers.IO) {
                val listing = RemoteZip.entries(url)
                if (!listing.complete) {
                    computedTitle = if (ext in archiveExts) "压缩包目录" else "文档信息"
                    val status = if (listing.truncated) {
                        "目录超过读取上限，仅读取前 ${listing.entries.size} 项；结果不完整"
                    } else {
                        "无法完整读取压缩包目录；未把部分结果当成完整内容"
                    }
                    return@withContext listOf(DocFact("读取状态", status))
                }
                val entries = listing.entries
                if (entries.isEmpty()) return@withContext emptyList()
                if (ext in archiveExts) {
                    computedTitle = "压缩包目录"
                    val total = entries.sumOf { it.uncompressedSize.coerceAtLeast(0) }
                    val names = entries.take(8).joinToString(" / ") { it.name }
                    buildList {
                        add(DocFact("条目数量", "${entries.size} 个文件"))
                        if (total > 0) add(DocFact("解压后大小", formatDocSize(total)))
                        add(DocFact("文件列表", names + if (entries.size > 8) " 等" else ""))
                    }
                } else {
                    computedTitle = "文档信息"
                    val core = entries.firstOrNull { it.name == "docProps/core.xml" }
                        ?.let { RemoteZip.readText(url, it) }.orEmpty()
                    fun coreTag(name: String): String = Regex("(?is)<$name[^>]*>(.*?)</$name>")
                        .find(core)?.groupValues?.get(1)?.trim().orEmpty()
                    buildList {
                        coreTag("dc:title").takeIf { it.isNotBlank() }?.let { add(DocFact("标题", it)) }
                        coreTag("dc:creator").takeIf { it.isNotBlank() }?.let { add(DocFact("作者", it)) }
                        coreTag("cp:lastModifiedBy").takeIf { it.isNotBlank() }?.let { add(DocFact("最后修改者", it)) }
                        coreTag("dcterms:created").takeIf { it.isNotBlank() }?.let { add(DocFact("创建时间", it.take(16).replace('T', ' '))) }
                        coreTag("dcterms:modified").takeIf { it.isNotBlank() }?.let { add(DocFact("修改时间", it.take(16).replace('T', ' '))) }
                        when (ext) {
                            "docx" -> {
                                val doc = entries.firstOrNull { it.name == "word/document.xml" }
                                    ?.let { RemoteZip.readText(url, it, 3_000_000) }.orEmpty()
                                val text = Regex("(?is)<w:t[^>]*>(.*?)</w:t>").findAll(doc)
                                    .joinToString("") { it.groupValues[1] }
                                if (text.isNotBlank()) {
                                    add(DocFact("字数", "${text.count { !it.isWhitespace() }} 字"))
                                    add(DocFact("段落", "${Regex("<w:p[ >]").findAll(doc).count()} 段"))
                                }
                            }
                            "xlsx" -> {
                                val book = entries.firstOrNull { it.name == "xl/workbook.xml" }
                                    ?.let { RemoteZip.readText(url, it) }.orEmpty()
                                val sheets = Regex("<sheet[^>]*name=\"([^\"]*)\"").findAll(book)
                                    .map { it.groupValues[1] }.toList()
                                if (sheets.isNotEmpty()) {
                                    add(DocFact("工作表", "${sheets.size} 个"))
                                    add(DocFact("表名", sheets.take(6).joinToString(" / ") + if (sheets.size > 6) " 等" else ""))
                                }
                            }
                            "pptx" -> {
                                val slides = entries.count { Regex("ppt/slides/slide\\d+\\.xml").matches(it.name) }
                                if (slides > 0) add(DocFact("幻灯片", "$slides 页"))
                            }
                        }
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptyList()
        }
        title = computedTitle
        loading = false
    }

    if (loading || facts.isEmpty()) return
    DocumentFactsContent(title, facts)
}

private fun formatDocSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    return if (kb < 1024) String.format(java.util.Locale.US, "%.1f KB", kb)
    else if (kb < 1024 * 1024) String.format(java.util.Locale.US, "%.1f MB", kb / 1024)
    else String.format(java.util.Locale.US, "%.2f GB", kb / 1024 / 1024)
}

@Composable
internal fun DocumentFactsContent(
    title: String,
    facts: List<DocFact>,
) {
    Column(Modifier.fillMaxWidth().padding(top = Space.sm)) {
        Text(
            title,
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = Space.xs, bottom = 2.dp),
        )
        facts.forEach { DetailRow(it.label, it.value, maxLines = 3) }
    }
}
