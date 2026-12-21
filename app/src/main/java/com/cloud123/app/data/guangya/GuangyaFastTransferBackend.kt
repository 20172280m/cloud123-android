package com.cloud123.app.data.guangya

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.core.OrganizeNaming
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.data.FastlinkEntry
import com.cloud123.app.data.FastlinkImportItemResult
import com.cloud123.app.data.FastlinkImportResult
import com.cloud123.app.data.FastlinkImportStatus
import com.cloud123.app.data.FastlinkResultItem
import com.cloud123.app.data.FolderUploadPlanner
import com.cloud123.app.data.cleanImportPath
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class GuangyaFastTransferEntry(
    val path: String,
    val size: Long,
    val md5: String = "",
    val gcid: String = "",
    val cid: String = "",
) {
    val fileName: String get() = path.substringAfterLast('/')
    fun toFastlinkEntry(): FastlinkEntry = FastlinkEntry(
        path = path,
        etag = md5.ifBlank { gcid },
        size = size,
        gcid = gcid,
        cid = cid,
    )
}

data class GuangyaFastTransferMeta(
    val totalFilesCount: Int? = null,
    val totalSize: Long? = null,
    val formattedTotalSize: String? = null,
    val generatedAt: Long? = null,
    val scannedFoldersCount: Int? = null,
    val commonPath: String = "",
)

data class GuangyaFastTransferParsed(
    val entries: List<GuangyaFastTransferEntry>,
    val meta: GuangyaFastTransferMeta? = null,
    val skippedCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

data class GuangyaFastTransferOptions(
    val createDirectories: Boolean = true,
    val skipExisting: Boolean = true,
    val concurrency: Int = 3,
)

data class GuangyaFastTransferExport(
    val entries: List<GuangyaFastTransferEntry>,
    val jsonText: String,
    val totalSize: Long,
    val foldersCount: Int,
    val cidComputedCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

/**
 * 光鸭秒传导入与导出：对齐 `guangya_flutter` `_FastTransferTool` 与 `flashjson` 双通道协议：
 * - 导入解析支持 `{files/list/items/resources}`、`{data: ...}`、顶层数组与 `commonPath`，
 *   MD5 兼容 32 位 hex、`g-v` 偏移 hex 及 16 字节 Base64/Base64URL，并兼容 40 位 `gcid` 与 `cid`。
 * - 导入支持自动建目录 / 严格已有目录、跳过同名文件、并发控制、MD5 (`code=156`) 与
 *   `GCID(+CID)` (`check_can_flash_upload` + `get_info_by_task_id`) 双通道、失败任务退回配额、`code=166` 温和改名。
 * - 导出支持云盘目录/文件递归（可选 HTTP Range 60KB 采样 `cid`）与本地文件流式散列，输出标准光鸭秒传 JSON。
 */
class GuangyaFastTransferBackend(
    private val http: GuangyaHttpClient,
    private val files: GuangyaFileBackend,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prettyJson = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }

    fun buildExportJson(
        entries: List<GuangyaFastTransferEntry>,
        totalSize: Long? = entries.sumOf { it.size.coerceAtLeast(0L) },
        foldersCount: Int? = null,
        pretty: Boolean = true,
    ): String {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val obj = buildJsonObject {
            put("totalFilesCount", entries.size)
            if (totalSize != null) {
                put("totalSize", totalSize)
                put("formattedTotalSize", formatSize(totalSize))
            }
            put("generatedAt", nowSeconds)
            if (foldersCount != null) {
                put("scannedFoldersCount", foldersCount)
            }
            put(
                "files",
                buildJsonArray {
                    entries.forEach { e ->
                        add(buildJsonObject {
                            put("path", e.path)
                            put("size", e.size)
                            if (e.gcid.isNotBlank()) put("gcid", e.gcid)
                            if (e.md5.isNotBlank()) put("etag", e.md5)
                            if (e.cid.isNotBlank()) put("cid", e.cid)
                        })
                    }
                },
            )
        }
        return if (pretty) prettyJson.encodeToString(JsonElement.serializer(), obj) else obj.toString()
    }

    suspend fun generate(
        targets: List<PanFile>,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
        onResult: (FastlinkResultItem) -> Unit = {},
    ): List<FastlinkResultItem> = coroutineScope {
        val output = arrayOfNulls<FastlinkResultItem>(targets.size)
        val gate = Semaphore(3)
        val done = AtomicInteger(0)
        targets.mapIndexed { idx, target ->
            async {
                val item = try {
                    val scanned = gate.withPermit { collectCloudEntries(listOf(target), includeCid = false) }
                    if (scanned.entries.isEmpty()) {
                        FastlinkResultItem(target.name, "", "", "所选项目没有包含有效 GCID/MD5 的文件")
                    } else {
                        val exportedJson = buildExportJson(
                            entries = scanned.entries,
                            totalSize = scanned.totalSize,
                            foldersCount = scanned.foldersCount,
                            pretty = true,
                        )
                        FastlinkResultItem(
                            name = target.name,
                            link = exportedJson,
                            copyText = exportedJson,
                        )
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    FastlinkResultItem(target.name, "", "", error.message ?: "生成秒传 JSON 失败")
                }
                output[idx] = item
                onResult(item)
                val c = done.incrementAndGet()
                onProgress(c, targets.size, target.name)
            }
        }.awaitAll()
        output.map { it ?: FastlinkResultItem("", "", "", "未返回结果") }
    }

    suspend fun generateFromCloud(
        targets: List<PanFile>,
        includeCid: Boolean = false,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): GuangyaFastTransferExport {
        val scanned = collectCloudEntries(targets, includeCid = includeCid, onProgress = onProgress)
        val jsonText = buildExportJson(
            entries = scanned.entries,
            totalSize = scanned.totalSize,
            foldersCount = scanned.foldersCount,
            pretty = true,
        )
        return GuangyaFastTransferExport(
            entries = scanned.entries,
            jsonText = jsonText,
            totalSize = scanned.totalSize,
            foldersCount = scanned.foldersCount,
            cidComputedCount = scanned.cidComputedCount,
            warnings = scanned.warnings,
        )
    }

    suspend fun generateFromLocalUris(
        context: Context,
        uris: List<Uri>,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): GuangyaFastTransferExport = withContext(Dispatchers.IO) {
        val entries = mutableListOf<GuangyaFastTransferEntry>()
        val warnings = mutableListOf<String>()
        val usedPaths = mutableSetOf<String>()
        var totalSize = 0L

        uris.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            val (rawName, resolvedSize) = queryLocalFileMeta(context, uri)
            val safeName = uniqueRelativePath(cleanImportPath(rawName) ?: "file_${index + 1}", usedPaths)
            onProgress(index, uris.size, safeName)
            try {
                val size = if (resolvedSize >= 0L) resolvedSize else measureUriSize(context, uri)
                val hashes = GuangyaHashes.calculate(size) {
                    openLocalUri(context, uri)
                }
                totalSize += size
                entries += GuangyaFastTransferEntry(
                    path = safeName,
                    size = size,
                    md5 = hashes.md5Hex,
                    gcid = hashes.gcid,
                    cid = hashes.cid,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                warnings += "$safeName：${error.message ?: "读取失败"}"
            }
            onProgress(index + 1, uris.size, safeName)
        }

        val sorted = entries.sortedBy { it.path }
        val jsonText = buildExportJson(
            entries = sorted,
            totalSize = totalSize,
            foldersCount = 0,
            pretty = true,
        )
        GuangyaFastTransferExport(
            entries = sorted,
            jsonText = jsonText,
            totalSize = totalSize,
            foldersCount = 0,
            cidComputedCount = sorted.count { it.cid.isNotBlank() },
            warnings = warnings,
        )
    }

    private data class CloudCollectionResult(
        val entries: List<GuangyaFastTransferEntry>,
        val totalSize: Long,
        val foldersCount: Int,
        val cidComputedCount: Int,
        val warnings: List<String>,
    )

    private suspend fun collectCloudEntries(
        targets: List<PanFile>,
        includeCid: Boolean,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): CloudCollectionResult {
        val rawFiles = mutableListOf<Pair<String, PanFile>>()
        var foldersCount = 0
        for (target in targets) {
            currentCoroutineContext().ensureActive()
            if (target.isFolder) {
                val nodes = ConcurrentHashMap<String, PanFile>().apply { put(target.id, target) }
                val plan = FolderUploadPlanner.scan(
                    root = FolderUploadPlanner.Node(target.id, target.name, true),
                    directoryConcurrency = 3,
                ) { id ->
                    files.listAll(id).map { child ->
                        nodes[child.id] = child
                        FolderUploadPlanner.Node(child.id, child.name, child.isFolder)
                    }
                }
                foldersCount += 1 + plan.folders.size
                plan.files.forEach { (segments, id) ->
                    val file = nodes.getValue(id)
                    val path = (segments + file.name).joinToString("/")
                    cleanImportPath(path)?.let { rawFiles += it to file }
                }
            } else {
                cleanImportPath(target.name)?.let { rawFiles += it to target }
            }
        }

        val entries = mutableListOf<GuangyaFastTransferEntry>()
        val warnings = mutableListOf<String>()
        var cidComputed = 0
        rawFiles.forEachIndexed { idx, (path, row) ->
            currentCoroutineContext().ensureActive()
            val detail = if (row.etag.isNotBlank()) row else (files.info(row.id) ?: row)
            val hash = detail.etag.trim()
            val isGcid = HASH_40.matches(hash)
            val decodedMd5 = if (!isGcid) decodeMd5Token(hash) else ""
            if (!isGcid && decodedMd5.isBlank()) {
                warnings += "$path：缺少 GCID/MD5"
                onProgress(idx + 1, rawFiles.size, row.name)
                return@forEachIndexed
            }
            val gcid = if (isGcid) hash.uppercase(Locale.ROOT) else ""
            var cid = ""
            if (includeCid && gcid.isNotBlank()) {
                cid = runCatching { computeCloudCid(detail) }
                    .onSuccess { cidComputed += 1 }
                    .onFailure {
                        if (it is CancellationException) throw it
                        warnings += "$path CID 采样失败：${it.message ?: "网络异常"}"
                    }
                    .getOrDefault("")
            }
            entries += GuangyaFastTransferEntry(
                path = path,
                size = detail.size,
                md5 = decodedMd5,
                gcid = gcid,
                cid = cid,
            )
            onProgress(idx + 1, rawFiles.size, row.name)
        }
        val sorted = entries.sortedBy { it.path }
        return CloudCollectionResult(
            entries = sorted,
            totalSize = sorted.sumOf { it.size.coerceAtLeast(0L) },
            foldersCount = foldersCount,
            cidComputedCount = cidComputed,
            warnings = warnings,
        )
    }

    private suspend fun computeCloudCid(file: PanFile): String {
        if (file.size == 0L) return GuangyaHashes.EMPTY_SHA1_HEX_UPPER
        val url = files.directDownloadUrls(file).firstOrNull()
            ?: throw IOException("无法获取光鸭文件直链")
        val ranges = GuangyaHashes.cidRangesFor(file.size)
        if (ranges.isEmpty()) return GuangyaHashes.EMPTY_SHA1_HEX_UPPER
        val digest = java.security.MessageDigest.getInstance("SHA-1")
        for (range in ranges) {
            val expectedLen = (range.last - range.first + 1).toInt()
            val bytes = fetchRangeBytes(url, range.first, range.last)
            require(bytes.size == expectedLen) {
                "Range ${range.first}-${range.last} 返回字节数不匹配：期望 $expectedLen，实际 ${bytes.size}"
            }
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02X".format(it) }
    }

    private suspend fun fetchRangeBytes(url: String, start: Long, endInclusive: Long): ByteArray {
        val expected = (endInclusive - start + 1).toInt()
        require(start >= 0L && expected > 0) { "Range 范围无效" }
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=$start-$endInclusive")
            .get()
            .build()
        return CancellableHttp.use(Http.client.newCall(request)) { response, job ->
            if (!response.isSuccessful) throw IOException("直链请求失败（HTTP ${response.code}）")
            if (start > 0L && response.code == 200) {
                throw IOException("服务端不支持 Range 请求（返回 HTTP 200）")
            }
            val stream = response.body?.byteStream() ?: throw IOException("响应内容为空")
            stream.use { input ->
                val out = ByteArray(expected)
                var offset = 0
                while (offset < expected) {
                    job.ensureActive()
                    val n = input.read(out, offset, expected - offset)
                    if (n < 0) break
                    offset += n
                }
                if (offset != expected) {
                    throw IOException("Range 字节数不一致：期望 $expected，实际 $offset")
                }
                if (response.code == 206 && input.read() >= 0) {
                    throw IOException("Range 响应长度超出预期")
                }
                out
            }
        }
    }

    suspend fun importText(
        input: String,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult = importText(input, targetFolderId, GuangyaFastTransferOptions(), onProgress)

    suspend fun importText(
        input: String,
        targetFolderId: String,
        options: GuangyaFastTransferOptions,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        val parsed = parseFastTransfer(input)
        require(parsed.entries.isNotEmpty()) { "未解析到有效的光鸭秒传文件（需包含 path、size 以及 gcid 或 etag/md5）" }
        return importParsedEntries(
            entries = parsed.entries,
            targetFolderId = targetFolderId,
            options = options,
            invalidCount = parsed.skippedCount,
            onProgress = onProgress,
        )
    }

    suspend fun importFastlinkEntries(
        entries: List<FastlinkEntry>,
        targetFolderId: String,
        options: GuangyaFastTransferOptions = GuangyaFastTransferOptions(),
        invalidCount: Int = 0,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        val converted = entries.mapNotNull { entry ->
            val clean = cleanImportPath(entry.path) ?: return@mapNotNull null
            val gcid = entry.gcid.trim().takeIf { HASH_40.matches(it) }
                ?: entry.etag.trim().takeIf { HASH_40.matches(it) }
                ?: ""
            val md5 = decodeMd5Token(entry.etag).takeIf { gcid.isBlank() || HASH_32.matches(entry.etag.trim()) }.orEmpty()
            val cid = entry.cid.trim().takeIf { HASH_40.matches(it) }.orEmpty()
            if (gcid.isBlank() && md5.isBlank()) return@mapNotNull null
            GuangyaFastTransferEntry(
                path = clean,
                size = entry.size,
                md5 = md5,
                gcid = gcid,
                cid = cid,
            )
        }
        require(converted.isNotEmpty()) { "秒传清单中没有包含有效 MD5 或 GCID 的条目" }
        return importParsedEntries(
            entries = converted,
            targetFolderId = targetFolderId,
            options = options,
            invalidCount = invalidCount,
            onProgress = onProgress,
        )
    }

    suspend fun retryFailed(
        previous: FastlinkImportResult,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
        options: GuangyaFastTransferOptions = GuangyaFastTransferOptions(),
    ): FastlinkImportResult {
        val candidates = previous.items.filter { it.status == FastlinkImportStatus.FAILED && it.retryable }
        if (candidates.isEmpty()) return previous
        val converted = candidates.mapNotNull { item ->
            val e = item.entry
            val clean = cleanImportPath(e.path) ?: return@mapNotNull null
            val gcid = e.gcid.trim().takeIf { HASH_40.matches(it) }
                ?: e.etag.trim().takeIf { HASH_40.matches(it) }
                ?: ""
            val md5 = decodeMd5Token(e.etag)
            val cid = e.cid.trim().takeIf { HASH_40.matches(it) }.orEmpty()
            if (gcid.isBlank() && md5.isBlank()) null
            else GuangyaFastTransferEntry(path = clean, size = e.size, md5 = md5, gcid = gcid, cid = cid)
        }
        val retried = importParsedEntries(converted, targetFolderId, options, invalidCount = 0, onProgress = onProgress)
        val replacements = retried.items.associateBy { "${it.entry.path}\u0000${it.entry.size}" }
        val merged = previous.items.map { old ->
            replacements["${old.entry.path}\u0000${old.entry.size}"] ?: old
        }
        return previous.copy(items = merged)
    }

    suspend fun importParsedEntries(
        entries: List<GuangyaFastTransferEntry>,
        targetFolderId: String,
        options: GuangyaFastTransferOptions = GuangyaFastTransferOptions(),
        invalidCount: Int = 0,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        require(entries.isNotEmpty()) { "未解析到有效的光鸭秒传条目" }
        val folderCache = ConcurrentHashMap<String, String>()
        val listingCache = ConcurrentHashMap<String, MutableMap<String, PanFile>>()
        val folderLock = Mutex()
        val listingLocks = ConcurrentHashMap<String, Mutex>()
        folderCache[""] = targetFolderId

        suspend fun listingMap(parentId: String): MutableMap<String, PanFile> {
            listingCache[parentId]?.let { return it }
            val lock = listingLocks.getOrPut(parentId) { Mutex() }
            return lock.withLock {
                listingCache[parentId]?.let { return@withLock it }
                val map = linkedMapOf<String, PanFile>()
                files.listAll(parentId).forEach { child -> map.putIfAbsent(child.name, child) }
                listingCache[parentId] = map
                map
            }
        }

        suspend fun resolveParentDir(parts: List<String>): String {
            var curPath = ""
            var curId = targetFolderId
            for (seg in parts) {
                OrganizeNaming.requireOutput(seg)
                curPath = if (curPath.isEmpty()) seg else "$curPath/$seg"
                folderCache[curPath]?.let { cached -> curId = cached; continue }
                curId = folderLock.withLock {
                    folderCache[curPath]?.let { return@withLock it }
                    val children = listingMap(curId)
                    val existing = children[seg]
                    val nextId = when {
                        existing != null && existing.isFolder -> existing.id
                        existing != null -> throw IllegalStateException("目标路径存在同名文件：$seg")
                        !options.createDirectories -> throw IllegalStateException("目标目录不存在：$curPath")
                        else -> {
                            val createdId = files.mkdir(curId, seg)
                            val now = System.currentTimeMillis()
                            children[seg] = PanFile(
                                id = createdId,
                                name = seg,
                                isFolder = true,
                                size = 0L,
                                downloadSize = 0L,
                                modifiedAt = now,
                                createdAt = now,
                                isSystem = false,
                                parentId = curId,
                                etag = "",
                                s3KeyFlag = "",
                                downloadUrl = "",
                                thumbnail = "",
                                directLink = 0,
                                liveSize = 0L,
                                liveLink = "",
                            )
                            createdId
                        }
                    }
                    folderCache[curPath] = nextId
                    nextId
                }
            }
            return curId
        }

        val concurrency = options.concurrency.coerceIn(1, 8)
        val gate = Semaphore(concurrency)
        val completed = AtomicInteger(0)
        val targetReservations = ConcurrentHashMap.newKeySet<String>()

        val results = coroutineScope {
            entries.map { entry ->
                async {
                    val fastEntry = entry.toFastlinkEntry()
                    val res = gate.withPermit {
                        importSingleEntry(
                            entry = entry,
                            fastEntry = fastEntry,
                            targetFolderId = targetFolderId,
                            options = options,
                            resolveParentDir = ::resolveParentDir,
                            listingMap = ::listingMap,
                            targetReservations = targetReservations,
                        )
                    }
                    val count = completed.incrementAndGet()
                    onProgress(count, entries.size, entry.fileName)
                    res
                }
            }.awaitAll()
        }
        return FastlinkImportResult(items = results, invalid = invalidCount)
    }

    private suspend fun importSingleEntry(
        entry: GuangyaFastTransferEntry,
        fastEntry: FastlinkEntry,
        targetFolderId: String,
        options: GuangyaFastTransferOptions,
        resolveParentDir: suspend (List<String>) -> String,
        listingMap: suspend (String) -> MutableMap<String, PanFile>,
        targetReservations: MutableSet<String>,
    ): FastlinkImportItemResult {
        return try {
            val cleanPath = cleanImportPath(entry.path)
                ?: return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.FAILED, "路径无效")
            val parts = cleanPath.split('/')
            val origName = parts.last()
            OrganizeNaming.requireOutput(origName)
            val parentId = if (parts.size > 1) {
                try {
                    resolveParentDir(parts.dropLast(1))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (error: Exception) {
                    return FastlinkImportItemResult(
                        fastEntry,
                        FastlinkImportStatus.FAILED,
                        "目录准备失败：${error.message ?: "未知错误"}",
                        retryable = true,
                    )
                }
            } else targetFolderId
            if (!targetReservations.add("$parentId/$origName")) {
                return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.SKIPPED, "同批清单存在重复路径")
            }
            val children = listingMap(parentId)
            val existing = children[origName]
            if (options.skipExisting && existing != null && !existing.isFolder) {
                return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.SKIPPED, "目标目录已有同名文件")
            }
            executeFlashTransfer(entry, fastEntry, origName, parentId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (error: ApiException) {
            val miss = error.code in setOf(404, 156) || "不存在" in error.message.orEmpty()
            FastlinkImportItemResult(
                fastEntry,
                if (miss) FastlinkImportStatus.MISS else FastlinkImportStatus.FAILED,
                error.message ?: "秒传失败",
                retryable = error.code !in setOf(172, 173),
            )
        } catch (error: Exception) {
            FastlinkImportItemResult(
                fastEntry,
                FastlinkImportStatus.FAILED,
                error.message ?: "秒传失败",
                retryable = true,
            )
        }
    }

    private suspend fun executeFlashTransfer(
        entry: GuangyaFastTransferEntry,
        fastEntry: FastlinkEntry,
        origName: String,
        parentId: String,
    ): FastlinkImportItemResult {
        val candidates = nameCandidates(origName, entry.md5.ifBlank { entry.gcid })
        val useCapacity2 = entry.gcid.isNotBlank()
        var taskId = ""
        var usedName = origName
        var instantHit = false

        for (candidateName in candidates) {
            usedName = candidateName
            var needRename = false
            val resJson = buildJsonObject {
                put("fileSize", entry.size)
                if (entry.md5.isNotBlank()) put("md5", entry.md5.lowercase(Locale.ROOT))
                if (!useCapacity2 && entry.cid.isNotBlank()) put("cid", entry.cid.uppercase(Locale.ROOT))
            }
            val body = buildJsonObject {
                put("capacity", if (useCapacity2) 2 else 1)
                put("name", candidateName)
                put("parentId", GuangyaMappers.toApiParentId(parentId))
                put("res", resJson)
            }
            for (attempt in 0..2) {
                currentCoroutineContext().ensureActive()
                try {
                    val resp = http.apiPost(
                        "/nd.bizuserres.s/v1/get_res_center_token",
                        body,
                        allowedCodes = setOf(156),
                    )
                    val code = GuangyaHttpClient.parseBusinessCode(resp["code"])
                    val data = (resp["data"] as? JsonObject) ?: resp
                    val fileId = JsonDeep.findString(data, listOf("fileId", "id"))
                    if (code == 156 || (!useCapacity2 && !fileId.isNullOrBlank())) {
                        instantHit = true
                    } else {
                        taskId = JsonDeep.findString(resp, listOf("taskId", "task_id")).orEmpty()
                    }
                    break
                } catch (error: ApiException) {
                    when (error.code) {
                        156 -> {
                            instantHit = true
                            break
                        }
                        172, 173 -> return FastlinkImportItemResult(
                            fastEntry,
                            FastlinkImportStatus.FAILED,
                            "光鸭空间或上传流量配额不足：${error.message ?: error.code}",
                            retryable = false,
                        )
                        166 -> {
                            needRename = true
                            break
                        }
                        127 -> {
                            if (attempt < 2) {
                                delay(350L * (attempt + 1) * (attempt + 1))
                                continue
                            }
                            return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.FAILED, "触发光鸭频控，请降低并发后重试", retryable = true)
                        }
                        else -> throw error
                    }
                }
            }
            if (instantHit || taskId.isNotBlank() || !needRename) break
        }

        if (instantHit) {
            val note = if (usedName != origName) "MD5 秒传命中（自动改名为 $usedName）" else "MD5 秒传命中"
            return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.SUCCESS, note)
        }

        if (taskId.isBlank()) {
            return if (entry.gcid.isBlank()) {
                FastlinkImportItemResult(fastEntry, FastlinkImportStatus.MISS, "MD5 未命中秒传库且条目无 GCID")
            } else {
                FastlinkImportItemResult(fastEntry, FastlinkImportStatus.FAILED, "上传任务初始化未返回 taskId", retryable = true)
            }
        }

        var committed = false
        try {
            if (entry.gcid.isNotBlank()) {
                val gcidUpper = entry.gcid.uppercase(Locale.ROOT)
                val cidUpper = entry.cid.uppercase(Locale.ROOT)
                val canFlashInfo = checkFlashWithFallback(taskId, gcidUpper, cidUpper)
                if (canFlashInfo != null) {
                    committed = true
                    val confirmTaskId = JsonDeep.findString(canFlashInfo, listOf("taskId", "task_id")).orEmpty().ifBlank { taskId }
                    waitForTaskCompletion(confirmTaskId)
                    val channel = if (cidUpper.isNotBlank()) "GCID+CID" else "GCID"
                    val note = if (usedName != origName) "$channel 秒传命中（自动改名为 $usedName）" else "$channel 秒传命中"
                    return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.SUCCESS, note)
                }
            }
            val missReason = if (entry.gcid.isNotBlank() && entry.cid.isBlank()) {
                "未命中秒传库（条目缺少 cid；若从光鸭导出请开启 CID 采样）"
            } else {
                "光鸭资源库未命中该文件"
            }
            return FastlinkImportItemResult(fastEntry, FastlinkImportStatus.MISS, missReason)
        } finally {
            if (!committed && taskId.isNotBlank()) {
                withContext(kotlinx.coroutines.NonCancellable) {
                    runCatching {
                        http.apiPost(
                            "/nd.bizuserres.s/v1/file/delete_upload_task",
                            buildJsonObject {
                                put("taskIds", buildJsonArray { add(JsonPrimitive(taskId)) })
                            },
                        )
                    }
                }
            }
        }
    }

    private suspend fun checkFlashWithFallback(taskId: String, gcid: String, cid: String): JsonObject? {
        val paths = if (cid.isNotBlank()) {
            listOf("/userres/v1/check_can_flash_upload", "/nd.bizuserres.s/v1/check_can_flash_upload")
        } else {
            listOf("/nd.bizuserres.s/v1/check_can_flash_upload")
        }
        val body = buildJsonObject {
            put("taskId", taskId)
            put("gcid", gcid)
            if (cid.isNotBlank()) put("cid", cid)
        }
        for (path in paths) {
            val resp = try {
                http.apiPost(path, body)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (error: ApiException) {
                if (error.code in setOf(404, 405, 501)) continue
                throw error
            }
            val hit = JsonDeep.findBoolean(resp, listOf("canFlashUpload", "can_flash_upload")) == true
            if (hit) return resp
        }
        return null
    }

    private suspend fun waitForTaskCompletion(taskId: String) {
        val infoPaths = listOf("/nd.bizuserres.s/v1/file/get_info_by_task_id", "/nd.bizuserres.s/v1/get_info_by_task_id")
        var activePath = infoPaths.first()
        for (attempt in 0 until 40) {
            currentCoroutineContext().ensureActive()
            val info = try {
                http.apiPost(
                    activePath,
                    buildJsonObject { put("taskId", taskId) },
                    allowedCodes = setOf(145, 146, 147, 155, 163),
                )
            } catch (error: ApiException) {
                if (error.code in setOf(404, 405) && activePath != infoPaths.last()) {
                    activePath = infoPaths.last()
                    continue
                }
                throw error
            }
            val code = GuangyaHttpClient.parseBusinessCode(info["code"])
            val fileId = JsonDeep.findString(info, listOf("fileId", "file_id", "resId"))
            if (code in setOf(145, 146, 155, 163)) {
                throw ApiException(JsonDeep.findString(info, listOf("msg", "message")) ?: "光鸭云端校验未通过（$code）", code ?: 0)
            }
            if ((code == null || code == 0 || code == 200) && (!fileId.isNullOrBlank() || attempt >= 1)) {
                return
            }
            delay(1_000L)
        }
        throw ApiException("秒传已命中但确认入库超时，请刷新目录核对")
    }

    fun parseFastTransferEntries(input: String): List<GuangyaFastTransferEntry> =
        parseFastTransfer(input).entries

    fun parseFastTransfer(input: String): GuangyaFastTransferParsed {
        val trimmed = input.trim().trimStart('\uFEFF')
        require(trimmed.isNotEmpty()) { "请输入秒传内容" }
        val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
            ?: return GuangyaFastTransferParsed(emptyList())

        val metaObj = when (root) {
            is JsonObject -> (root["data"] as? JsonObject) ?: root
            else -> null
        }
        val commonPath = metaObj?.let { obj ->
            listOf("commonPath", "common_path", "basePath", "rootPath").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
        }.orEmpty()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> findCandidateArray(root) ?: findCandidateArray(metaObj)
            else -> null
        } ?: return GuangyaFastTransferParsed(emptyList())

        val meta = metaObj?.let { obj ->
            val filesCount = obj["totalFilesCount"]?.jsonPrimitiveOrNull()?.intOrNull
            val totalSize = obj["totalSize"]?.jsonPrimitiveOrNull()?.longOrNull
            val fmtSize = obj["formattedTotalSize"]?.jsonPrimitiveOrNull()?.contentOrNull?.takeIf { it.isNotBlank() }
            val generatedAt = obj["generatedAt"]?.jsonPrimitiveOrNull()?.longOrNull
            val foldersCount = obj["scannedFoldersCount"]?.jsonPrimitiveOrNull()?.intOrNull
            if (listOf(filesCount, totalSize, fmtSize, generatedAt, foldersCount).any { it != null } || commonPath.isNotBlank()) {
                GuangyaFastTransferMeta(filesCount, totalSize, fmtSize, generatedAt, foldersCount, commonPath)
            } else null
        }

        val entries = mutableListOf<GuangyaFastTransferEntry>()
        val warnings = mutableListOf<String>()
        var skipped = 0
        for (el in array) {
            val obj = el as? JsonObject ?: run { skipped++; continue }
            val rawPath = listOf("path", "filePath", "file_path", "fullPath", "localPath", "server_path")
                .firstNotNullOfOrNull { k -> obj[k]?.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.ifEmpty { null } }
                ?: listOf("name", "fileName", "filename", "resName").firstNotNullOfOrNull { k ->
                    obj[k]?.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.ifEmpty { null }
                }
            if (rawPath.isNullOrBlank()) {
                skipped++
                continue
            }
            val joined = joinCommonPath(rawPath, commonPath)
            val clean = cleanImportPath(joined)
            if (clean == null) {
                skipped++
                continue
            }
            val size = listOf("size", "fileSize", "file_size", "resSize", "bytes", "length").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitiveOrNull()?.let { p -> p.longOrNull ?: p.contentOrNull?.toLongOrNull() }
            }
            if (size == null || size < 0L) {
                skipped++
                continue
            }
            val gcid = listOf("gcid", "gcId", "fileGcid", "file_gcid").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.ifEmpty { null }
            }.orEmpty().let { if (HASH_40.matches(it)) it else "" }
            val cid = listOf("cid", "fileCid", "file_cid").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.ifEmpty { null }
            }.orEmpty().let { if (HASH_40.matches(it)) it else "" }
            val md5 = listOf("etag", "eTag", "md5", "fileMd5", "file_md5", "contentMd5", "content_md5")
                .firstNotNullOfOrNull { k ->
                    decodeMd5Token(obj[k]?.jsonPrimitiveOrNull()?.contentOrNull).ifBlank { null }
                } ?: extractContentHashMd5(obj)

            if (gcid.isBlank() && md5.isBlank()) {
                skipped++
                continue
            }
            entries += GuangyaFastTransferEntry(
                path = clean,
                size = size,
                md5 = md5,
                gcid = gcid,
                cid = cid,
            )
        }
        val effectiveMeta = meta ?: if (entries.isNotEmpty()) {
            val total = entries.sumOf { it.size.coerceAtLeast(0L) }
            GuangyaFastTransferMeta(
                totalFilesCount = entries.size,
                totalSize = total,
                formattedTotalSize = formatSize(total),
            )
        } else null
        return GuangyaFastTransferParsed(entries, effectiveMeta, skipped, warnings)
    }

    private fun extractContentHashMd5(obj: JsonObject): String {
        val raw = (obj["content_hash"] ?: obj["contentHash"])?.jsonPrimitiveOrNull()?.contentOrNull ?: return ""
        val kind = (obj["content_hash_name"] ?: obj["contentHashName"])?.jsonPrimitiveOrNull()?.contentOrNull?.lowercase(Locale.ROOT).orEmpty()
        return if (kind.isEmpty() || kind == "md5") decodeMd5Token(raw) else ""
    }

    private fun findCandidateArray(obj: JsonObject?): JsonArray? {
        if (obj == null) return null
        return LIST_ARRAY_KEYS.firstNotNullOfOrNull { obj[it] as? JsonArray }
    }

    private fun joinCommonPath(rawPath: String, commonPath: String): String {
        val cleanRaw = rawPath.replace('\\', '/').trimStart('/')
        val cleanCommon = commonPath.replace('\\', '/').trim('/')
        if (cleanCommon.isEmpty()) return cleanRaw
        return if (cleanRaw == cleanCommon || cleanRaw.startsWith("$cleanCommon/")) cleanRaw else "$cleanCommon/$cleanRaw"
    }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

    private fun nameCandidates(origName: String, hashSeed: String): List<String> {
        val out = mutableListOf(origName)
        val dot = origName.lastIndexOf('.')
        val stem = if (dot > 0) origName.substring(0, dot) else origName
        val ext = if (dot > 0) origName.substring(dot) else ""
        val splitCjk = buildString {
            for (i in stem.indices) {
                val ch = stem[i]
                append(ch)
                if (i < stem.lastIndex && ch.code >= 0x4E00 && stem[i + 1].code >= 0x4E00) {
                    append('_')
                }
            }
        }
        if (splitCjk.isNotBlank() && splitCjk != stem) out += "$splitCjk$ext"
        val fallback = "file_${hashSeed.take(8).ifBlank { "item" }}$ext"
        if (fallback !in out) out += fallback
        return out
    }

    private fun queryLocalFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        if (uri.scheme == "file") {
            val file = File(uri.path.orEmpty())
            return (file.name.ifBlank { "file" }) to file.length()
        }
        var displayName = ""
        var size = -1L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx).orEmpty()
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        if (displayName.isBlank()) displayName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        return displayName.ifBlank { "file" } to size
    }

    private fun measureUriSize(context: Context, uri: Uri): Long {
        var total = 0L
        val buf = ByteArray(16 * 1024)
        openLocalUri(context, uri).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
            }
        }
        return total
    }

    private fun openLocalUri(context: Context, uri: Uri): InputStream =
        if (uri.scheme == "file") {
            File(uri.path ?: error("文件路径无效")).inputStream()
        } else {
            context.contentResolver.openInputStream(uri) ?: error("无法读取选中的文件")
        }

    private fun uniqueRelativePath(path: String, seen: MutableSet<String>): String {
        if (seen.add(path)) return path
        val slash = path.lastIndexOf('/')
        val dir = if (slash >= 0) path.substring(0, slash + 1) else ""
        val file = if (slash >= 0) path.substring(slash + 1) else path
        val dot = file.lastIndexOf('.')
        val stem = if (dot > 0) file.substring(0, dot) else file
        val ext = if (dot > 0) file.substring(dot) else ""
        var seq = 2
        while (true) {
            val cand = "$dir$stem ($seq)$ext"
            if (seen.add(cand)) return cand
            seq++
        }
    }

    companion object {
        private val LIST_ARRAY_KEYS = listOf("files", "fileList", "file_list", "items", "list", "resources", "records")
        private val HASH_32 = Regex("^[0-9a-fA-F]{32}$")
        private val GV_32 = Regex("^[0-9a-fA-Fg-vG-V]{32}$")
        private val HASH_40 = Regex("^[0-9a-fA-F]{40}$")

        /** 解码社区秒传 MD5：32 位 hex / g-v 偏移 hex / 16 字节 Base64(URL) → 32 位小写 hex。 */
        fun decodeMd5Token(rawHash: String?): String {
            val text = rawHash?.trim()?.trim('"')?.trim().orEmpty()
            if (text.isEmpty()) return ""
            if (HASH_32.matches(text)) return text.lowercase(Locale.ROOT)
            if (GV_32.matches(text)) {
                val decoded = buildString(32) {
                    for (ch in text.lowercase(Locale.ROOT)) {
                        if (ch in 'g'..'v') append((ch - 'g').toString(16)) else append(ch)
                    }
                }
                if (HASH_32.matches(decoded)) return decoded
            }
            val cleaned = text.replace("\\s+".toRegex(), "").replace('-', '+').replace('_', '/')
            val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
            return runCatching {
                val bytes = Base64.getDecoder().decode(padded)
                if (bytes.size == 16) bytes.joinToString("") { "%02x".format(it) } else ""
            }.getOrDefault("")
        }
    }
}
