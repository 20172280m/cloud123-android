package com.cloud123.app.data

import com.cloud123.app.core.Http
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal const val MAX_FASTLINK_GENERATION_TARGETS = 10_000
internal const val MAX_FASTLINK_GENERATION_FILES = 10_000
private const val FASTLINK_GENERATION_WORKERS = 3

internal fun fastlinkGenerationTargetCountAllowed(count: Int): Boolean =
    count in 0..MAX_FASTLINK_GENERATION_TARGETS

internal class FastlinkGenerationBudget(private val maximum: Int) {
    init { require(maximum > 0) }
    private var reserved = 0

    @Synchronized fun reserve(count: Int): Boolean {
        require(count >= 0)
        if (count > maximum - reserved) return false
        reserved += count
        return true
    }

    @Synchronized fun release(count: Int) {
        require(count >= 0 && count <= reserved)
        reserved -= count
    }
}

data class FastlinkResultItem(
    val name: String,
    val link: String,
    val copyText: String,
    val error: String = "",
)

private data class FastlinkFileRecord(
    val path: String,
    val fileName: String,
    val etag: String,
    val size: Long,
    val type: Int = 0,
    val s3KeyFlag: String = "",
)

private data class SeedUpload(val id: String, val etag: String, val size: Long)

/**
 * 二级秒传：与鸿蒙 `CloudRepository.generateFastlinksForFiles` 同一套种子 JSON 与口令格式。
 * 种子写入根目录「秒传」中转夹，上传后立即移入回收站；口令仍可被服务端复用。
 */
class FastlinkRepository(
    private val files: CloudFileBackend,
    private val uploads: UploadApi,
    private val providerStore: com.cloud123.app.core.CloudProviderStore? = null,
    private val guangyaFastTransfer: com.cloud123.app.data.guangya.GuangyaFastTransferBackend? = null,
) {
    private var seedFolderId: String = ""
    private val seedFolderLock = Mutex()
    fun clearSession() { seedFolderId = "" }

    private fun requireFastlinkProvider() {
        val current = providerStore?.current ?: return
        if (current != com.cloud123.app.core.CloudProvider.CLOUD123 &&
            current != com.cloud123.app.core.CloudProvider.GUANGYA
        ) {
            throw com.cloud123.app.core.ApiException("${current.displayName}不支持 123/光鸭秒传生成")
        }
    }

    suspend fun generate(
        targets: List<PanFile>,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
        onResult: (FastlinkResultItem) -> Unit = {},
    ): List<FastlinkResultItem> {
        requireFastlinkProvider()
        require(fastlinkGenerationTargetCountAllowed(targets.size)) {
            "单批最多生成 $MAX_FASTLINK_GENERATION_TARGETS 条秒传，请分批选择"
        }
        if (providerStore?.current == com.cloud123.app.core.CloudProvider.GUANGYA && guangyaFastTransfer != null) {
            return guangyaFastTransfer.generate(targets, onProgress, onResult)
        }
        // Refresh selected files in batches rather than doing per-file detail calls. Folder children already
        // arrive with etag/size from the paged list response.
        val batchFiles = if (targets.size > 1) {
            val ids = targets.filterNot { it.isFolder }.map { it.id }
            if (ids.isEmpty()) emptyMap() else files.filesByIds(ids).associateBy { it.id }
        } else emptyMap()
        return coroutineScope {
            val nextIndex = AtomicInteger()
            val done = AtomicInteger()
            val output = arrayOfNulls<FastlinkResultItem>(targets.size)
            val fileBudget = FastlinkGenerationBudget(MAX_FASTLINK_GENERATION_FILES)
            val workerCount = minOf(FASTLINK_GENERATION_WORKERS, targets.size)
            List(workerCount) {
                async {
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val index = nextIndex.getAndIncrement()
                        if (index >= targets.size) break
                        val file = targets[index]
                        var reservedRecords = 0
                        val item = try {
                            val current = if (targets.size > 1 && !file.isFolder) {
                                batchFiles[file.id] ?: error("${file.name} 已不存在或在回收站，无法生成秒传")
                            } else file
                            val records = mutableListOf<FastlinkFileRecord>()
                            var skipped = 0
                            collect(current, records) { skipped += 1 }
                            if (records.isEmpty()) {
                                throw IllegalStateException(
                                    if (skipped > 0) "所选项目没有可导出的文件（$skipped 个文件缺少有效校验值）"
                                    else "所选项目没有可导出的文件",
                                )
                            }
                            if (!fileBudget.reserve(records.size)) {
                                throw IllegalStateException(
                                    "本批秒传生成累计超过 $MAX_FASTLINK_GENERATION_FILES 个文件，请分批选择",
                                )
                            }
                            reservedRecords = records.size
                            val seedName = "${cleanPathPart(current.name).ifBlank { "123FastLink_Export" }}.123fastlink.json"
                            val seedJson = buildSeedJson(records)
                            val seed = uploadSeed(seedName, seedJson)
                            val link = buildLink(
                                FastlinkFileRecord(
                                    path = seedName,
                                    fileName = seedName,
                                    etag = seed.etag,
                                    size = seed.size,
                                ),
                            )
                            val result = FastlinkResultItem(
                                name = current.name,
                                link = link,
                                copyText = "🎬：${current.name}\n🔗：$link",
                            )
                            // Successful seed output consumes this batch's file budget.
                            reservedRecords = 0
                            result
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            FastlinkResultItem(
                                name = file.name,
                                link = "",
                                copyText = "",
                                error = error.message?.takeIf { it.isNotBlank() } ?: "生成失败",
                            )
                        } finally {
                            if (reservedRecords > 0) fileBudget.release(reservedRecords)
                        }
                        output[index] = item
                        onResult(item)
                        val completed = done.incrementAndGet()
                        onProgress(completed, targets.size, file.name)
                        if (completed % 16 == 0) kotlinx.coroutines.yield()
                    }
                }
            }.awaitAll()
            output.map { it ?: error("秒传生成任务未返回结果") }
        }
    }

    /** 从分享元数据直接生成二级链接与 JSON；不转存分享文件本身。 */
    suspend fun generateFromEntries(name: String, entries: List<FastlinkEntry>): FastlinkGeneratedData {
        requireFastlinkProvider()
        require(entries.isNotEmpty()) { "没有可生成的文件（可能缺少可靠 etag）" }
        require(entries.size <= 10_000) { "文件数量超过10000项限制" }
        val seen = mutableSetOf<String>()
        val records = entries.map { entry ->
            require(cleanImportPath(entry.path) == entry.path) { "导出路径无效：${entry.path}" }
            val path = cleanFastlinkPath(entry.path)
            require(path.isNotBlank() && path == entry.path) { "导出路径含秒传格式保留字符：${entry.path}" }
            require(validEtag(entry.etag) && entry.size >= 0) { "文件校验信息无效：$path" }
            require(seen.add(path)) { "存在重复导出路径：$path" }
            FastlinkFileRecord(
                path = path,
                fileName = path.substringAfterLast('/'),
                etag = entry.etag.lowercase(),
                size = entry.size,
            )
        }
        val safeName = cleanPathPart(name).ifBlank { "123FastLink_Export" }
        val seedName = "$safeName.123fastlink.json"
        val json = buildSeedJson(records)
        val seed = uploadSeed(seedName, json)
        val link = buildLink(FastlinkFileRecord(seedName, seedName, seed.etag, seed.size))
        return FastlinkGeneratedData(link, json, records.size)
    }

    private suspend fun collect(
        root: PanFile,
        out: MutableList<FastlinkFileRecord>,
        onSkip: () -> Unit,
    ) {
        val paths = mutableSetOf<String>()
        if (root.isFolder) {
            val nodes = ConcurrentHashMap<String, PanFile>().apply { put(root.id, root) }
            val plan = FolderUploadPlanner.scan(
                root = FolderUploadPlanner.Node(root.id, root.name, true),
                directoryConcurrency = 3,
            ) { id ->
                files.listAll(id).map { child ->
                    nodes[child.id] = child
                    FolderUploadPlanner.Node(child.id, child.name, child.isFolder)
                }
            }
            for ((path, id) in plan.files) {
                val file = nodes.getValue(id)
                if (!validEtag(file.etag)) { onSkip(); continue }
                val relative = (path + file.name).joinToString("/")
                require(paths.add(cleanFastlinkPath(relative))) { "秒传路径规范化后重名，请先重命名" }
                out += FastlinkFileRecord(relative, file.name, file.etag.lowercase(), file.size)
            }
            return
        }
        if (!validEtag(root.etag)) { onSkip(); return }
        out += FastlinkFileRecord(root.name, root.name, root.etag.lowercase(), root.size)
    }

    private suspend fun uploadSeed(name: String, text: String): SeedUpload {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16 * 1024 * 1024) { "秒传种子超过16MiB，请分批生成" }
        val md5 = md5Hex(bytes)
        val folderId = seedFolder()
        val session = uploads.request(name, folderId, bytes.size.toLong(), md5, duplicate = 1)
        if (session.reuse) {
            check(session.fileId.isNotBlank()) { "秒传种子未返回文件 ID" }
            return SeedUpload(session.fileId, md5, bytes.size.toLong())
        }
        val auth = uploads.prepareSingle(session)
        val url = auth.urls["1"] ?: auth.urls.values.firstOrNull()
            ?: throw IllegalStateException("未返回上传地址")
        putBytes(url, auth.headers, bytes)
        val complete = uploads.complete(session, multipart = false)
        UploadResumePlan.verifyEtag(md5, complete.etag)
        // 仅清理本次确认创建的种子；不按扩展名扫删用户已有文件。
        if (complete.fileId.isNotBlank()) {
            try { files.trash(complete.fileId) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { /* 生成结果仍可用；中转文件保留供用户自行核对。 */ }
        }
        return SeedUpload(complete.fileId, md5, bytes.size.toLong())
    }

    private suspend fun seedFolder(): String = seedFolderLock.withLock {
        if (seedFolderId.isNotBlank()) {
            seedFolderId
        } else {
            val matches = files.listAll("0").filter { it.name == "秒传" }
            require(matches.size <= 1 && matches.none { !it.isFolder }) { "根目录存在同名冲突，无法创建秒传中转目录" }
            val id = matches.singleOrNull()?.id ?: files.mkdir("0", "秒传")
            seedFolderId = id
            id
        }
    }

    private suspend fun putBytes(url: String, headers: Map<String, String>, bytes: ByteArray) {
        withContext(Dispatchers.IO) {
            val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
                ?: "application/json"
            val builder = Request.Builder()
                .url(url)
                .put(bytes.toRequestBody(contentType.toMediaTypeOrNull()))
            headers.forEach { (key, value) ->
                if (!key.equals("Content-Length", ignoreCase = true) &&
                    !key.equals("Content-Type", ignoreCase = true)
                ) {
                    builder.addHeader(key, value)
                }
            }
            com.cloud123.app.core.CancellableHttp.use(Http.client.newCall(builder.build())) { response, _ ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("种子上传失败（HTTP ${response.code}）")
                }
            }
        }
    }

    private fun buildSeedJson(records: List<FastlinkFileRecord>): String {
        val sorted = records.sortedWith { left, right -> naturalCompare(left.path, right.path) }
        val prefix = commonPath(sorted)
        val dataFiles = sorted.map { record ->
            var path = cleanFastlinkPath(record.path.ifBlank { record.fileName })
            if (prefix.isNotEmpty() && path.startsWith(prefix)) path = path.substring(prefix.length)
            val etag = record.etag.trim().lowercase()
            if (path.isBlank()) throw IllegalStateException("文件路径无效")
            if (!validEtag(etag)) throw IllegalStateException("文件 Etag 无效：$path")
            SeedFile(
                path = path,
                fileName = record.fileName.ifBlank { path.substringAfterLast('/') },
                etag = hexToBase62(etag),
                size = record.size,
                type = record.type,
                s3KeyFlag = record.s3KeyFlag,
            )
        }
        val totalSize = dataFiles.sumOf { it.size }
        val body = buildJsonObject {
            put("scriptVersion", "3.2.2-tdr.5")
            put("exportVersion", "1.0")
            put("usesBase62EtagsInExport", true)
            put("commonPath", prefix)
            put("totalFilesCount", dataFiles.size)
            put("totalSize", totalSize)
            put("formattedTotalSize", fastlinkSize(totalSize))
            put(
                "files",
                buildJsonArray {
                    dataFiles.forEach { file ->
                        add(
                            buildJsonObject {
                                put("path", file.path)
                                put("fileName", file.fileName)
                                put("etag", file.etag)
                                put("size", file.size)
                                put("type", file.type)
                                put("s3KeyFlag", file.s3KeyFlag)
                            },
                        )
                    }
                },
            )
        }
        return Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body)
    }

    private fun buildLink(record: FastlinkFileRecord): String {
        val sorted = listOf(record)
        val prefix = commonPath(sorted)
        val file = sorted.first()
        var path = cleanFastlinkPath(file.path.ifBlank { file.fileName })
        if (prefix.isNotEmpty() && path.startsWith(prefix)) path = path.substring(prefix.length)
        return "123FLCPV2\$$prefix%${hexToBase62(file.etag)}#${file.size}#$path"
    }

    private data class SeedFile(
        val path: String,
        val fileName: String,
        val etag: String,
        val size: Long,
        val type: Int,
        val s3KeyFlag: String,
    )
}

private fun validEtag(value: String): Boolean = Regex("^[0-9a-f]{32}$", RegexOption.IGNORE_CASE).matches(value)

private fun cleanName(value: String): String =
    value.replace(Regex("[\\\\/:*?\"<>|]+"), " ")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\.{2,}"), ".")
        .trim()
        .trim('.', ' ')
        .take(255)

private fun cleanPathPart(value: String): String = cleanName(value).replace(Regex("[#$%]"), "").trim()

private fun cleanFastlinkPath(path: String): String =
    path.replace(Regex("[%#$]"), "")
        .split('/')
        .map(::cleanPathPart)
        .filter { it.isNotEmpty() }
        .joinToString("/")

private fun commonPath(files: List<FastlinkFileRecord>): String {
    val paths = files.map { cleanFastlinkPath(it.path.ifBlank { it.fileName }) }.filter { it.isNotEmpty() }
    if (paths.isEmpty()) return ""
    val parts = paths.first().split('/').dropLast(1).toMutableList()
    for (index in 1 until paths.size) {
        val current = paths[index].split('/').dropLast(1)
        while (parts.isNotEmpty() && parts.indices.any { parts[it] != current.getOrNull(it) }) {
            parts.removeAt(parts.lastIndex)
        }
    }
    return if (parts.isEmpty()) "" else parts.joinToString("/") + "/"
}

private fun hexToBase62(value: String): String {
    val clean = value.trim()
    if (clean.isEmpty() || !Regex("^[0-9a-f]+$", RegexOption.IGNORE_CASE).matches(clean)) return clean
    var number = BigInteger(clean, 16)
    if (number == BigInteger.ZERO) return "0"
    val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    val output = StringBuilder()
    val base = BigInteger.valueOf(62)
    while (number > BigInteger.ZERO) {
        val result = number.divideAndRemainder(base)
        output.append(alphabet[result[1].toInt()])
        number = result[0]
    }
    return output.reverse().toString()
}

private fun naturalCompare(left: String, right: String): Int {
    val a = left.split(Regex("(?<=\\D)(?=\\d)|(?<=\\d)(?=\\D)"))
    val b = right.split(Regex("(?<=\\D)(?=\\d)|(?<=\\d)(?=\\D)"))
    for (i in 0 until minOf(a.size, b.size)) {
        val x = a[i]
        val y = b[i]
        val xn = x.toLongOrNull()
        val yn = y.toLongOrNull()
        val cmp = if (xn != null && yn != null) xn.compareTo(yn) else x.compareTo(y, ignoreCase = true)
        if (cmp != 0) return cmp
    }
    return a.size - b.size
}

private fun md5Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }


private fun fastlinkSize(bytes: Long): String {
    var value = bytes.coerceAtLeast(0).toDouble()
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var index = 0
    while (value >= 1024 && index < units.size - 1) {
        value /= 1024
        index += 1
    }
    if (index == 0) return "${Math.round(value)} B"
    val text = String.format(java.util.Locale.US, "%.2f", value).removeSuffix(".00")
    return "$text ${units[index]}"
}
