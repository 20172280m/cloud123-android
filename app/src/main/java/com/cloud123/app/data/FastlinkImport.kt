package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.Http
import com.cloud123.app.core.OrganizeNaming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.IOException
import java.math.BigInteger
import java.util.Base64

/** 可导入或导出的秒传记录；123 使用 32 位 etag，光鸭可同时携带 gcid/cid。 */
data class FastlinkEntry(
    val path: String,
    val etag: String,
    val size: Long,
    val gcid: String = "",
    val cid: String = "",
) {
    val fileName: String get() = path.substringAfterLast('/')
}

data class ParsedFastlink(
    val files: List<FastlinkEntry>,
    val invalid: Int = 0,
)

enum class FastlinkImportStatus { SUCCESS, SKIPPED, MISS, FAILED, UNKNOWN }

data class FastlinkImportItemResult(
    val entry: FastlinkEntry,
    val status: FastlinkImportStatus,
    val message: String = "",
    /** 仅明确未执行写请求/明确失败的项目可重试。 */
    val retryable: Boolean = false,
)

data class FastlinkImportResult(
    val items: List<FastlinkImportItemResult>,
    val invalid: Int = 0,
    /** 二级种子已转存并读取，但为防误删而保留在目标目录。 */
    val retainedSeeds: List<String> = emptyList(),
) {
    val succeeded: Int get() = items.count { it.status == FastlinkImportStatus.SUCCESS }
    val skipped: Int get() = items.count { it.status == FastlinkImportStatus.SKIPPED }
    val misses: Int get() = items.count { it.status == FastlinkImportStatus.MISS }
    val failures: Int get() = items.count { it.status == FastlinkImportStatus.FAILED }
    val unknown: Int get() = items.count { it.status == FastlinkImportStatus.UNKNOWN }
    val retryableCount: Int get() = items.count { it.status == FastlinkImportStatus.FAILED && it.retryable }
}

data class FastlinkShareSelection(val file: SharedLinkFile, val relativePath: String)
data class FastlinkShareCollection(val files: List<FastlinkEntry>, val missingEtag: Int, val unusablePaths: List<String>)
data class FastlinkGeneratedData(val link: String, val json: String, val fileCount: Int)

private data class RawFastlinkEntry(val path: String, val etag: String, val size: Long)
private data class FastlinkPrefix(val text: String, val hasCommonPath: Boolean, val base62Etag: Boolean)
internal data class FastlinkLeafPlan(val entries: List<FastlinkEntry>, val conflicts: List<FastlinkEntry>)

/** Identical duplicate records collapse; any differing record invalidates that entire path. */
internal fun planFastlinkLeaves(entries: List<FastlinkEntry>): FastlinkLeafPlan {
    val grouped = linkedMapOf<String, MutableList<FastlinkEntry>>()
    entries.forEach { entry -> grouped.getOrPut(entry.path) { mutableListOf() } += entry }
    val accepted = mutableListOf<FastlinkEntry>()
    val conflicts = mutableListOf<FastlinkEntry>()
    for (group in grouped.values) {
        val distinct = group.distinct()
        if (distinct.size == 1) accepted += distinct.single() else conflicts += group
    }
    return FastlinkLeafPlan(accepted, conflicts)
}

private val FASTLINK_PREFIXES = listOf(
    FastlinkPrefix("123FLCPV2\$", hasCommonPath = true, base62Etag = true),
    FastlinkPrefix("123FLCPV1\$", hasCommonPath = true, base62Etag = false),
    FastlinkPrefix("123FSLinkV2\$", hasCommonPath = false, base62Etag = true),
    FastlinkPrefix("123FSLinkV1\$", hasCommonPath = false, base62Etag = false),
)
private val FASTLINK_HEX_ETAG = Regex("^[0-9a-f]{32}$", RegexOption.IGNORE_CASE)
private val FASTLINK_HEX_GCID = Regex("^[0-9a-f]{40}$", RegexOption.IGNORE_CASE)
private const val MAX_FASTLINK_INPUT_CHARS = 16 * 1024 * 1024
private const val MAX_FASTLINK_FILES = 10_000
private const val MAX_FASTLINK_RAW_ENTRIES = 20_000
private const val MAX_FASTLINK_JSON_TOKENS = MAX_FASTLINK_RAW_ENTRIES * 16
private const val MAX_FASTLINK_DEPTH = 32
private const val MAX_SEED_BYTES = 16L * 1024 * 1024

internal class FastlinkExpansionBudget(private val maximum: Int) {
    init { require(maximum > 0) }
    private var admitted = 0

    fun admit(): Boolean {
        if (admitted >= maximum) return false
        admitted++
        return true
    }
}

internal fun fastlinkRequestOutcomeUnknown(error: ApiException): Boolean =
    error.code == 0 || error.code == 408 || error.code in 500..599

internal fun fastlinkMkdirFailureIsDefinite(error: ApiException): Boolean =
    error.code in 400..499 && !fastlinkRequestOutcomeUnknown(error)

/** Reject pathological JSON structure before constructing a full JsonElement tree. */
internal fun fastlinkJsonExceedsTokenBudget(text: String): Boolean {
    var tokens = 0
    var depth = 0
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
        } else if (char == '{' || char == '[') {
            depth++
            if (depth > MAX_FASTLINK_DEPTH) return true
            tokens++
            if (tokens > MAX_FASTLINK_JSON_TOKENS) return true
        } else if (char == '}' || char == ']') {
            depth--
            if (depth < 0) return true
        } else if (char == ',' || char == ':') {
            tokens++
            if (tokens > MAX_FASTLINK_JSON_TOKENS) return true
        }
    }
    return false
}

/** 拒绝绝对路径、控制字符和 ..；清除空段与 .，并限制路径深度。 */
internal fun cleanImportPath(raw: String): String? {
    if (raw.length > 4096 || raw.startsWith('/') || raw.startsWith('\\')) return null
    val normalized = raw.replace('\\', '/')
    if (Regex("^[A-Za-z]:").containsMatchIn(normalized)) return null
    val segments = normalized.split('/')
    if (segments.any { segment -> segment == ".." || segment.any { it.isISOControl() } }) return null
    val clean = segments.filter { it.isNotEmpty() && it != "." }
    if (clean.isEmpty() || clean.size > MAX_FASTLINK_DEPTH) return null
    if (clean.any { it.length > 255 || it.isBlank() }) return null
    return clean.joinToString("/")
}

private fun base62ToEtag(value: String): String? {
    val clean = value.trim()
    if (FASTLINK_HEX_ETAG.matches(clean)) return clean.lowercase()
    if (clean.isEmpty() || clean.length > 64) return null
    val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    if (clean.any { it !in alphabet }) return null
    var number = BigInteger.ZERO
    val radix = BigInteger.valueOf(62)
    for (char in clean) number = number.multiply(radix).add(BigInteger.valueOf(alphabet.indexOf(char).toLong()))
    if (number.signum() < 0 || number.bitLength() > 128) return null
    return number.toString(16).padStart(32, '0').takeIf(FASTLINK_HEX_ETAG::matches)
}

private fun parseEtag(value: String, base62: Boolean): String? {
    val clean = value.trim().trim('"', '\'')
    val decoded = if (base62) base62ToEtag(clean) else clean.lowercase().takeIf(FASTLINK_HEX_ETAG::matches)
    return decoded?.lowercase()
}

/** 解析粘贴文本：JSON、123FLCP/123FSLink V1/V2、多条文本链接以及 Base64 .123share。 */
fun parseFastlinkInput(input: String): ParsedFastlink {
    val text = input.trim().removePrefix("\uFEFF")
    require(text.isNotEmpty()) { "请粘贴秒传内容" }
    require(text.length <= MAX_FASTLINK_INPUT_CHARS) { "秒传内容超过16MiB限制" }

    val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty)
    if (lines.firstOrNull()?.let { line -> FASTLINK_PREFIXES.any { line.startsWith(it.text) } } == true) {
        var count = 0
        var allFastlink = true
        for (line in lines) {
            require(++count <= MAX_FASTLINK_RAW_ENTRIES) { "多条秒传链接超过 $MAX_FASTLINK_RAW_ENTRIES 项上限" }
            if (FASTLINK_PREFIXES.none { line.startsWith(it.text) }) {
                allFastlink = false
                break
            }
        }
        if (allFastlink && count > 1) {
            val parsed = mutableListOf<ParsedFastlink>()
            var totalEntries = 0L
            for (line in lines) {
                val item = parseFastlinkText(line)
                totalEntries += item.files.size
                require(totalEntries <= MAX_FASTLINK_RAW_ENTRIES) {
                    "合并后的原始秒传条目超过 $MAX_FASTLINK_RAW_ENTRIES 项上限"
                }
                parsed += item
            }
            return combineParsed(parsed)
        }
    }
    if (FASTLINK_PREFIXES.any { text.startsWith(it.text) }) return parseFastlinkText(text)

    if (text.startsWith('{') || text.startsWith('[')) {
        require(!fastlinkJsonExceedsTokenBudget(text)) { "秒传 JSON 结构超过支持上限" }
        val root = runCatching { Json.parseToJsonElement(text) }
            .getOrElse { throw IllegalArgumentException("秒传 JSON 格式无效") }
        return parseFastlinkJson(root)
    }

    val decoded = decodeShareFile(text)
    if (decoded != null) {
        val decodedText = decoded.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (decodedText.startsWith('{') || decodedText.startsWith('[')) {
            require(!fastlinkJsonExceedsTokenBudget(decodedText)) { "秒传 JSON 结构超过支持上限" }
            val root = runCatching { Json.parseToJsonElement(decodedText) }
                .getOrElse { throw IllegalArgumentException(".123share 内容不是有效 JSON") }
            return parseFastlinkJson(root)
        }
        if (FASTLINK_PREFIXES.any { decodedText.startsWith(it.text) }) return parseFastlinkInput(decodedText)
    }
    throw IllegalArgumentException("未识别秒传内容；支持 JSON、123FLCP/123FSLink V1/V2 和 .123share")
}

private fun decodeShareFile(text: String): ByteArray? {
    val compact = text.removePrefix(".123share:").trim().filterNot { it.isWhitespace() }
    if (compact.isEmpty() || compact.length > MAX_FASTLINK_INPUT_CHARS * 2) return null
    return runCatching { Base64.getUrlDecoder().decode(compact) }.getOrNull()
        ?: runCatching { Base64.getMimeDecoder().decode(compact) }.getOrNull()
}

private fun parseFastlinkText(text: String): ParsedFastlink {
    val prefix = FASTLINK_PREFIXES.firstOrNull { text.startsWith(it.text) }
        ?: throw IllegalArgumentException("不支持的秒传链接版本")
    var body = text.removePrefix(prefix.text).replace(Regex("\\r?\\n")) { "\$" }
    var common = ""
    if (prefix.hasCommonPath) {
        val separator = body.indexOf('%')
        require(separator >= 0) { "秒传链接缺少路径分隔符" }
        val rawCommon = body.substring(0, separator)
        common = if (rawCommon.isBlank()) "" else cleanImportPath(rawCommon)?.plus('/')
            ?: throw IllegalArgumentException("秒传公共路径无效")
        body = body.substring(separator + 1)
    }
    val rawEntries = mutableListOf<RawFastlinkEntry>()
    var invalid = 0
    var recordCount = 0
    var start = 0
    while (start <= body.length) {
        val separator = body.indexOf('$', start)
        val end = if (separator < 0) body.length else separator
        val record = body.substring(start, end)
        start = if (separator < 0) body.length + 1 else separator + 1
        if (record.isBlank()) continue
        require(++recordCount <= MAX_FASTLINK_RAW_ENTRIES) { "单条秒传链接超过 $MAX_FASTLINK_RAW_ENTRIES 项上限" }
        val fields = record.split('#', limit = 3)
        if (fields.size < 3) {
            invalid++
            continue
        }
        val path = listOf(common, fields[2]).joinToString("")
        rawEntries += RawFastlinkEntry(path, fields[0], fields[1].toLongOrNull() ?: -1L)
    }
    val normalized = normalizeFastlinkEntries(rawEntries, prefix.base62Etag)
    return ParsedFastlink(normalized.first, invalid + normalized.second)
}

private fun combineParsed(parsed: List<ParsedFastlink>): ParsedFastlink {
    require(parsed.sumOf { it.files.size.toLong() } <= MAX_FASTLINK_RAW_ENTRIES) {
        "合并后的原始秒传条目超过 $MAX_FASTLINK_RAW_ENTRIES 项上限"
    }
    val all = parsed.flatMap { it.files }
    val byPath = linkedMapOf<String, FastlinkEntry>()
    val conflicts = mutableSetOf<String>()
    var invalid = parsed.sumOf { it.invalid }
    for (entry in all) {
        if (entry.path in conflicts) {
            invalid++
            continue
        }
        val previous = byPath[entry.path]
        when {
            previous == null -> byPath[entry.path] = entry
            previous == entry -> invalid++
            else -> {
                byPath.remove(entry.path)
                conflicts += entry.path
                invalid += 2
            }
        }
    }
    require(byPath.size <= MAX_FASTLINK_FILES) { "秒传文件数超过 $MAX_FASTLINK_FILES 项限制" }
    return ParsedFastlink(byPath.values.toList(), invalid)
}

private fun parseFastlinkJson(root: JsonElement): ParsedFastlink {
    if (root is JsonArray) {
        val rows = root
        require(rows.size <= MAX_FASTLINK_RAW_ENTRIES) { "秒传 JSON 条目超过 $MAX_FASTLINK_RAW_ENTRIES 项上限" }
        if (rows.firstOrNull() is JsonArray) {
            val raw = mutableListOf<RawFastlinkEntry>()
            var invalid = 0
            for (rowElement in rows) {
                val row = rowElement as? JsonArray
                if (row == null || row.size < 3) {
                    invalid++
                    continue
                }
                raw += RawFastlinkEntry(
                    path = primitiveText(row[2]).orEmpty(),
                    etag = primitiveText(row[0]).orEmpty(),
                    size = primitiveLong(row[1]) ?: -1L,
                )
            }
            val (entries, rejected) = normalizeFastlinkEntries(raw, base62 = false)
            return ParsedFastlink(entries, invalid + rejected)
        }
        return parseObjectRows(rows, commonPath = "", base62 = false)
    }

    val obj = root as? JsonObject ?: throw IllegalArgumentException("秒传 JSON 根节点必须是对象或数组")
    val base62 = obj["usesBase62EtagsInExport"]?.jsonPrimitive?.booleanOrNull == true
    val rawCommon = obj["commonPath"]?.let(::primitiveText).orEmpty()
    val commonPath = if (rawCommon.isBlank()) "" else cleanImportPath(rawCommon)?.plus('/')
        ?: throw IllegalArgumentException("秒传 JSON 公共路径无效")

    val entriesArray = sequenceOf("files", "data", "list", "fileList", "InfoList")
        .mapNotNull { obj[it] as? JsonArray }
        .firstOrNull()
    if (entriesArray != null) return parseObjectRows(entriesArray, commonPath, base62)

    if (obj.containsKey("etag") || obj.containsKey("Etag") || obj.containsKey("md5")) {
        val raw = listOf(
            RawFastlinkEntry(
                path = obj.flString("path", "fileName", "FileName", "name", "Name").orEmpty(),
                etag = obj.flString("etag", "Etag", "md5").orEmpty(),
                size = obj.flLong("size", "Size"),
            ),
        )
        val (entries, invalid) = normalizeFastlinkEntries(raw, base62, commonPath)
        return ParsedFastlink(entries, invalid)
    }
    throw IllegalArgumentException("秒传 JSON 缺少 files 或文件校验字段")
}

private fun parseObjectRows(rows: JsonArray, commonPath: String, base62: Boolean): ParsedFastlink {
    require(rows.size <= MAX_FASTLINK_RAW_ENTRIES) { "秒传 JSON 条目超过 $MAX_FASTLINK_RAW_ENTRIES 项上限" }
    val objects = rows.mapNotNull { it as? JsonObject }
    var invalid = rows.size - objects.size
    val byId = objects.mapNotNull { item ->
        item.flString("FileId", "fileId", "id")?.takeIf(String::isNotBlank)?.let { it to item }
    }.toMap()
    val raw = mutableListOf<RawFastlinkEntry>()
    for (item in objects) {
        val type = item.flLong("Type", "type")
        if (type == 1L || item.flBool("isFolder", "IsFolder")) continue
        val explicitPath = item.flString("path", "Path", "relativePath", "RelativePath")
        var path = explicitPath.orEmpty()
        if (path.isBlank()) {
            val name = item.flString("FileName", "fileName", "name", "Name").orEmpty()
            val names = mutableListOf(name)
            var parent = item.flString("ParentFileId", "parentFileId", "parentId").orEmpty()
            val seen = mutableSetOf<String>()
            while (parent.isNotBlank() && parent != "0" && seen.add(parent)) {
                val parentItem = byId[parent] ?: break
                val parentName = parentItem.flString("FileName", "fileName", "name", "Name").orEmpty()
                if (parentName.isNotBlank()) names.add(0, parentName)
                parent = parentItem.flString("ParentFileId", "parentFileId", "parentId").orEmpty()
            }
            path = names.filter(String::isNotBlank).joinToString("/")
        }
        val etag = item.flString("etag", "Etag", "md5", "MD5").orEmpty()
        val size = item.flLong("size", "Size")
        if (path.isBlank() || etag.isBlank() || size < 0) invalid++
        else raw += RawFastlinkEntry(path, etag, size)
    }
    val (entries, rejected) = normalizeFastlinkEntries(raw, base62, commonPath)
    return ParsedFastlink(entries, invalid + rejected)
}

private fun normalizeFastlinkEntries(
    raw: List<RawFastlinkEntry>,
    base62: Boolean,
    commonPath: String = "",
): Pair<List<FastlinkEntry>, Int> {
    require(raw.size <= MAX_FASTLINK_RAW_ENTRIES) { "秒传条目超过 $MAX_FASTLINK_RAW_ENTRIES 项上限" }
    val byPath = linkedMapOf<String, FastlinkEntry>()
    val conflicts = mutableSetOf<String>()
    var invalid = 0
    for (item in raw) {
        val relativePath = cleanImportPath(item.path)
        val path = relativePath?.let { cleanImportPath(commonPath + it) }
        val etag = parseEtag(item.etag, base62)
        if (path == null || etag == null || item.size < 0) {
            invalid++
            continue
        }
        val entry = FastlinkEntry(path, etag, item.size)
        if (path in conflicts) {
            invalid++
            continue
        }
        val previous = byPath[path]
        if (previous == null) byPath[path] = entry
        else if (previous == entry) invalid++
        else {
            byPath.remove(path)
            conflicts += path
            invalid += 2
        }
    }
    require(byPath.size <= MAX_FASTLINK_FILES) { "秒传文件数超过 $MAX_FASTLINK_FILES 项限制" }
    return byPath.values.toList() to invalid
}

private fun JsonObject.flString(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> this[key]?.let(::primitiveText)?.takeIf(String::isNotBlank) }

private fun JsonObject.flLong(vararg keys: String): Long =
    keys.firstNotNullOfOrNull { key -> this[key]?.let(::primitiveLong) } ?: -1L

private fun JsonObject.flBool(vararg keys: String): Boolean =
    keys.firstNotNullOfOrNull { key -> this[key]?.jsonPrimitive?.booleanOrNull } ?: false

private fun primitiveText(value: JsonElement): String? =
    runCatching { value.jsonPrimitive.contentOrNull }.getOrNull()

private fun primitiveLong(value: JsonElement): Long? =
    runCatching { value.jsonPrimitive.longOrNull ?: value.jsonPrimitive.contentOrNull?.toLongOrNull() }.getOrNull()

private class ImportStageException(
    val status: FastlinkImportStatus,
    message: String,
    val retryable: Boolean = false,
) : Exception(message)

/** 秒传导入；写请求不自动重发，失败重试只接收明确失败且标记可重试的普通文件项。 */
class FastlinkImporter(
    private val files: CloudFileBackend,
    private val uploads: UploadApi,
    private val providerStore: com.cloud123.app.core.CloudProviderStore? = null,
    private val guangyaFastTransfer: com.cloud123.app.data.guangya.GuangyaFastTransferBackend? = null,
) {
    private fun requireFastlinkImportProvider() {
        val current = providerStore?.current ?: return
        if (current != com.cloud123.app.core.CloudProvider.CLOUD123 &&
            current != com.cloud123.app.core.CloudProvider.GUANGYA
        ) {
            throw com.cloud123.app.core.ApiException("${current.displayName}不支持 123/光鸭秒传导入")
        }
    }

    suspend fun importText(
        input: String,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        requireFastlinkImportProvider()
        if (providerStore?.current == com.cloud123.app.core.CloudProvider.GUANGYA && guangyaFastTransfer != null) {
            return guangyaFastTransfer.importText(input, targetFolderId, onProgress)
        }
        return importParsed(parseFastlinkInput(input), targetFolderId, onProgress)
    }

    suspend fun importParsed(
        parsed: ParsedFastlink,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        requireFastlinkImportProvider()
        if (providerStore?.current == com.cloud123.app.core.CloudProvider.GUANGYA && guangyaFastTransfer != null) {
            return guangyaFastTransfer.importFastlinkEntries(
                entries = parsed.files,
                targetFolderId = targetFolderId,
                invalidCount = parsed.invalid,
                onProgress = onProgress,
            )
        }
        require(targetFolderId.toLongOrNull()?.let { it >= 0 } == true) { "目标目录 ID 无效" }
        require(parsed.files.isNotEmpty()) { "秒传内容没有可导入的有效文件" }
        require(parsed.files.size <= MAX_FASTLINK_FILES) { "秒传文件数超过 $MAX_FASTLINK_FILES 项限制" }

        val leaves = mutableListOf<FastlinkEntry>()
        val seedResults = mutableListOf<FastlinkImportItemResult>()
        val retainedSeeds = mutableListOf<String>()
        val seenSeeds = mutableSetOf<String>()
        val expansionBudget = FastlinkExpansionBudget(MAX_FASTLINK_FILES)
        var invalid = parsed.invalid

        suspend fun expand(entry: FastlinkEntry, depth: Int) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!expansionBudget.admit()) {
                seedResults += FastlinkImportItemResult(
                    entry, FastlinkImportStatus.FAILED,
                    "展开条目超过 $MAX_FASTLINK_FILES 项限制，已处理项目结果保留；未请求当前项",
                )
                return
            }
            if (!isSeedEntry(entry)) {
                leaves += entry
                return
            }
            val seedKey = "${entry.etag}:${entry.size}"
            if (depth >= 2 || !seenSeeds.add(seedKey)) {
                seedResults += FastlinkImportItemResult(
                    entry, FastlinkImportStatus.FAILED,
                    if (depth >= 2) "二级种子嵌套超过支持层数，未继续处理" else "检测到重复种子，已停止以避免循环",
                )
                return
            }
            if (entry.size !in 1..MAX_SEED_BYTES) {
                seedResults += FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "种子大小须在 1..16MiB，未发起请求")
                return
            }

            val session = try {
                uploads.request(
                    name = entry.fileName,
                    parentId = targetFolderId,
                    size = entry.size,
                    md5 = entry.etag,
                    duplicate = 0,
                    notReuse = false,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                seedResults += seedRequestFailure(entry, error)
                return
            }
            if (!session.reuse) {
                seedResults += FastlinkImportItemResult(
                    entry, FastlinkImportStatus.MISS,
                    "未命中可复用的种子；没有上传种子内容，也不会重发",
                )
                return
            }
            if (session.fileId.isBlank()) {
                seedResults += FastlinkImportItemResult(entry, FastlinkImportStatus.UNKNOWN, "种子请求已命中但未返回文件 ID；请核对目标目录，不要盲目重试")
                return
            }

            val retainedLabel = "${entry.fileName}（ID ${session.fileId}）"
            retainedSeeds += retainedLabel
            val childParsed = try {
                val info = files.info(session.fileId)
                    ?: throw IllegalStateException("种子详情不存在")
                require(info.id == session.fileId && !info.trashed && !info.isFolder) { "种子详情与请求文件不匹配" }
                val url = info.downloadUrl.takeIf { MediaSourceRepository.isDirectMediaUrl(it) }
                    ?: MediaSourceRepository.downloadInfo(info)
                val body = withContext(Dispatchers.IO) {
                    val request = Request.Builder().url(url).build()
                    com.cloud123.app.core.CancellableHttp.use(Http.client.newCall(request)) { response, job ->
                        if (!response.isSuccessful) throw IOException("种子读取失败（HTTP ${response.code}）")
                        val bytes = response.body?.byteStream()?.use { stream ->
                            BoundedInput.read(stream, MAX_SEED_BYTES) { job.ensureActive() }
                        } ?: throw IOException("种子内容为空")
                        bytes.toString(Charsets.UTF_8)
                    }
                }
                parseFastlinkInput(body)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                seedResults += FastlinkImportItemResult(
                    entry, FastlinkImportStatus.FAILED,
                    "种子已转存并保留，但读取或解析失败；不会自动删除或重新提交（${error.message ?: "内容无效"}）",
                )
                return
            }
            invalid += childParsed.invalid
            if (childParsed.files.isEmpty()) {
                seedResults += FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "种子中没有有效文件；种子已保留，请核对后手动处理")
                return
            }
            childParsed.files.forEach { expand(it, depth + 1) }
        }

        for (entry in parsed.files) expand(entry, 0)
        require(leaves.size <= MAX_FASTLINK_FILES) { "展开种子后文件数超过 $MAX_FASTLINK_FILES 项限制" }
        val leafPlan = planFastlinkLeaves(leaves)
        leafPlan.conflicts.forEach { entry ->
            seedResults += FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "种子展开后出现同路径不同校验值，已跳过")
        }
        val imported = importEntries(leafPlan.entries, targetFolderId, onProgress)
        return FastlinkImportResult(seedResults + imported, invalid, retainedSeeds)
    }

    suspend fun retryFailed(
        previous: FastlinkImportResult,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        requireFastlinkImportProvider()
        if (providerStore?.current == com.cloud123.app.core.CloudProvider.GUANGYA && guangyaFastTransfer != null) {
            return guangyaFastTransfer.retryFailed(previous, targetFolderId, onProgress)
        }
        val candidates = previous.items.filter { it.status == FastlinkImportStatus.FAILED && it.retryable }
        if (candidates.isEmpty()) return previous
        val retriedItems = importEntries(candidates.map { it.entry }, targetFolderId, onProgress)
        val replacements = retriedItems.associateBy { entryKey(it.entry) }
        val merged = previous.items.map { old -> replacements[entryKey(old.entry)] ?: old }
        // 只重试失败文件；二次导入不会产生新的种子，保留初次结果中的种子记录。
        return previous.copy(items = merged)
    }

    private suspend fun importEntries(
        entries: List<FastlinkEntry>,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit,
    ): List<FastlinkImportItemResult> {
        if (entries.isEmpty()) return emptyList()
        val folderCache = mutableMapOf<String, String>()
        val uncertainFolders = mutableSetOf<String>()
        var done = 0
        val output = mutableListOf<FastlinkImportItemResult>()
        for (entry in entries) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val item = importOne(entry, targetFolderId, folderCache, uncertainFolders)
            output += item
            done++
            onProgress(done, entries.size, entry.fileName)
        }
        return output
    }

    private suspend fun importOne(
        entry: FastlinkEntry,
        targetFolderId: String,
        folderCache: MutableMap<String, String>,
        uncertainFolders: MutableSet<String>,
    ): FastlinkImportItemResult {
        if (!FASTLINK_HEX_ETAG.matches(entry.etag) || entry.size < 0 || cleanImportPath(entry.path) != entry.path) {
            return FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "路径、etag 或大小无效，未发起请求")
        }
        val segments = entry.path.split('/')
        val name = segments.last()
        if (runCatching { OrganizeNaming.requireOutput(name) }.isFailure) {
            return FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "文件名含云盘不支持的字符，未发起请求")
        }
        val parentId = try {
            ensureFolders(targetFolderId, segments.dropLast(1), folderCache, uncertainFolders)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: ImportStageException) {
            return FastlinkImportItemResult(entry, error.status, error.message.orEmpty(), error.retryable)
        } catch (error: Exception) {
            return FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, "目录准备失败：${error.message ?: "未知错误"}", retryable = true)
        }

        val session = try {
            uploads.request(
                name = name,
                parentId = parentId,
                size = entry.size,
                md5 = entry.etag,
                // duplicate=0 与不发送 NotReuse：不覆盖、不主动保留副本，碰撞按失败处理。
                duplicate = 0,
                notReuse = false,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            return uploadRequestFailure(entry, error)
        }
        return when {
            session.reuse && session.fileId.isNotBlank() -> FastlinkImportItemResult(entry, FastlinkImportStatus.SUCCESS, "秒传命中（ID ${session.fileId}）")
            session.reuse -> FastlinkImportItemResult(entry, FastlinkImportStatus.UNKNOWN, "秒传已命中但未返回文件 ID；请核对目标目录，不要盲目重试")
            else -> FastlinkImportItemResult(entry, FastlinkImportStatus.MISS, "云端没有可复用内容；未上传文件内容，也不会自动补传")
        }
    }

    private suspend fun ensureFolders(
        rootId: String,
        parts: List<String>,
        cache: MutableMap<String, String>,
        uncertainFolders: MutableSet<String>,
    ): String {
        var parent = rootId
        val path = mutableListOf<String>()
        for (part in parts) {
            OrganizeNaming.requireOutput(part)
            path += part
            val key = "$rootId/${path.joinToString("/")}"
            if (key in uncertainFolders) {
                throw ImportStageException(
                    FastlinkImportStatus.UNKNOWN,
                    "此前创建目录的结果仍不明；本批未再次提交：$part",
                )
            }
            val cached = cache[key]
            if (cached != null) {
                parent = cached
                continue
            }
            val listing = try {
                files.listAll(parent)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                throw ImportStageException(FastlinkImportStatus.FAILED, "无法读取目标目录：${error.message ?: "请求失败"}", retryable = true)
            }
            val matches = listing.filter { it.name == part }
            if (matches.size > 1) throw ImportStageException(FastlinkImportStatus.FAILED, "目标中有多个同名目录：$part")
            val existing = matches.singleOrNull()
            if (existing != null) {
                if (!existing.isFolder) throw ImportStageException(FastlinkImportStatus.FAILED, "目标路径被同名文件占用：$part")
                parent = existing.id
                cache[key] = parent
                continue
            }
            parent = try {
                files.mkdir(parent, part)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                // mkdir 响应可能丢失：先查云端，确认目录确实存在后才继续；无法确认则禁止重发。
                val after = try {
                    files.listAll(parent)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    uncertainFolders += key
                    throw ImportStageException(FastlinkImportStatus.UNKNOWN, "创建目录结果不明；请检查目标目录后再决定是否重试")
                }
                val created = after.filter { it.name == part }
                when {
                    created.size == 1 && created.single().isFolder -> created.single().id
                    created.isEmpty() && error is ApiException && fastlinkMkdirFailureIsDefinite(error) ->
                        throw ImportStageException(FastlinkImportStatus.FAILED, "创建目录失败：${error.message ?: part}", retryable = true)
                    created.isEmpty() -> {
                        uncertainFolders += key
                        throw ImportStageException(FastlinkImportStatus.UNKNOWN, "创建目录结果不明；请检查目标目录后再决定是否重试")
                    }
                    else -> throw ImportStageException(FastlinkImportStatus.FAILED, "目标中同名项目冲突：$part")
                }
            }
            cache[key] = parent
        }
        return parent
    }

    private fun uploadRequestFailure(entry: FastlinkEntry, error: Exception): FastlinkImportItemResult = when (error) {
        is AuthExpiredException -> FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, error.message.orEmpty(), retryable = true)
        is ApiException -> if (fastlinkRequestOutcomeUnknown(error)) {
            FastlinkImportItemResult(entry, FastlinkImportStatus.UNKNOWN, "秒传请求结果不明；核对目标目录后再操作（${error.message ?: "网络错误"}）")
        } else {
            FastlinkImportItemResult(entry, FastlinkImportStatus.FAILED, error.message.orEmpty(), retryable = error.code != 5060)
        }
        is IOException -> FastlinkImportItemResult(entry, FastlinkImportStatus.UNKNOWN, "秒传请求结果不明；核对目标目录后再操作（${error.message ?: "网络错误"}）")
        else -> FastlinkImportItemResult(entry, FastlinkImportStatus.UNKNOWN, "秒传请求结果不明；核对目标目录后再操作（${error.message ?: "请求异常"}）")
    }

    private fun seedRequestFailure(entry: FastlinkEntry, error: Exception): FastlinkImportItemResult =
        uploadRequestFailure(entry, error).copy(retryable = false)

    /** 递归收集分享元数据，不转存；缺少可靠 etag/gcid 的文件计入 missingEtag。 */
    suspend fun collectShareRecords(
        sharedLinks: CloudSharedLinkBackend,
        ref: SharedLinkRef,
        selected: List<FastlinkShareSelection>,
        allowGcid40: Boolean = providerStore?.current == com.cloud123.app.core.CloudProvider.GUANGYA,
        onProgress: (scanned: Int, name: String) -> Unit = { _, _ -> },
    ): FastlinkShareCollection {
        val output = linkedMapOf<String, FastlinkEntry>()
        val visitedFolders = mutableSetOf<String>()
        var scanned = 0
        var missingEtag = 0
        val unusablePaths = mutableListOf<String>()
        var visitedNodes = 0
        suspend fun walk(item: SharedLinkFile, path: String, depth: Int) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            visitedNodes++
            require(visitedNodes <= MAX_FASTLINK_FILES * 2) { "分享扫描超过20000项限制" }
            require(depth <= MAX_FASTLINK_DEPTH) { "分享目录超过 $MAX_FASTLINK_DEPTH 层，停止扫描" }
            val safePath = cleanImportPath(path) ?: throw IllegalArgumentException("分享内路径无效：$path")
            if (item.isFolder) {
                require(visitedFolders.add(item.id)) { "分享目录出现循环或重复文件夹：${item.name}" }
                val children = sharedLinks.listAll(ref, item.id)
                for (child in children) walk(child, "$safePath/${child.name}", depth + 1)
            } else {
                scanned++
                val rawHash = item.etag.trim()
                val isMd5 = FASTLINK_HEX_ETAG.matches(rawHash)
                val isGcid = allowGcid40 && FASTLINK_HEX_GCID.matches(rawHash)
                if ((!isMd5 && !isGcid) || item.size < 0) {
                    missingEtag++
                    unusablePaths += safePath
                } else {
                    val entry = if (isMd5) {
                        FastlinkEntry(safePath, rawHash.lowercase(), item.size)
                    } else {
                        FastlinkEntry(safePath, rawHash.uppercase(), item.size, gcid = rawHash.uppercase())
                    }
                    val old = output[entry.path]
                    require(old == null) { "分享路径重复或搜索结果缺少目录路径：${entry.path}；请缩小选择范围" }
                    output[entry.path] = entry
                }
                require(output.size + missingEtag <= MAX_FASTLINK_FILES) { "分享文件超过 $MAX_FASTLINK_FILES 项限制" }
                onProgress(scanned, item.name)
            }
        }
        for (selection in selected) {
            val path = cleanImportPath(selection.relativePath) ?: throw IllegalArgumentException("所选分享路径无效")
            walk(selection.file, path, 0)
        }
        return FastlinkShareCollection(output.values.toList(), missingEtag, unusablePaths)
    }

    private fun isSeedEntry(entry: FastlinkEntry): Boolean =
        Regex("\\.123fastlink\\.(?:json|txt)$", RegexOption.IGNORE_CASE).containsMatchIn(entry.fileName)

    private fun entryKey(entry: FastlinkEntry): String =
        "${entry.path}\u0000${entry.etag}\u0000${entry.gcid}\u0000${entry.cid}\u0000${entry.size}"
}
