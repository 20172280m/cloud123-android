package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.OrganizeNaming
import com.cloud123.app.data.FastlinkEntry
import com.cloud123.app.data.FastlinkImportItemResult
import com.cloud123.app.data.FastlinkImportResult
import com.cloud123.app.data.FastlinkImportStatus
import com.cloud123.app.data.FastlinkResultItem
import com.cloud123.app.data.FolderUploadPlanner
import com.cloud123.app.data.cleanImportPath
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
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
}

/**
 * 光鸭秒传导人与导出：对齐 guangya_flutter `flashTransferToken` / `flashTransferGCIDToken` 与 JSON 格式
 * `{"files": [{"path": "...", "size": 123, "gcid": "..."}]}`（同时兼容 md5 / etag）。
 */
class GuangyaFastTransferBackend(
    private val http: GuangyaHttpClient,
    private val files: GuangyaFileBackend,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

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
                    val entries = gate.withPermit { collectExportEntries(target) }
                    if (entries.isEmpty()) {
                        FastlinkResultItem(target.name, "", "", "所选项目没有包含有效 GCID/MD5 的文件")
                    } else {
                        val exportedJson = buildJsonObject {
                            put(
                                "files",
                                buildJsonArray {
                                    entries.forEach { e ->
                                        add(buildJsonObject {
                                            put("path", e.path)
                                            put("size", e.size)
                                            if (e.gcid.isNotBlank()) put("gcid", e.gcid)
                                            if (e.md5.isNotBlank()) put("etag", e.md5)
                                        })
                                    }
                                },
                            )
                        }.toString()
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

    private suspend fun collectExportEntries(target: PanFile): List<GuangyaFastTransferEntry> {
        val rawFiles = if (target.isFolder) {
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
            plan.files.map { (segments, id) ->
                (segments + nodes.getValue(id).name).joinToString("/") to nodes.getValue(id)
            }
        } else {
            listOf(target.name to target)
        }
        val result = mutableListOf<GuangyaFastTransferEntry>()
        for ((path, row) in rawFiles) {
            currentCoroutineContext().ensureActive()
            val detail = if (row.etag.isNotBlank()) row else (files.info(row.id) ?: row)
            val hash = detail.etag.trim()
            if (hash.isBlank()) continue
            val isGcid = HASH_40.matches(hash)
            val isMd5 = HASH_32.matches(hash)
            if (!isGcid && !isMd5) continue
            result += GuangyaFastTransferEntry(
                path = path,
                size = detail.size,
                md5 = if (isMd5) hash.lowercase() else "",
                gcid = if (isGcid) hash.uppercase() else "",
            )
        }
        return result.sortedBy { it.path }
    }

    suspend fun importText(
        input: String,
        targetFolderId: String,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> },
    ): FastlinkImportResult {
        val entries = parseFastTransferEntries(input)
        require(entries.isNotEmpty()) { "未解析到有效的光鸭秒传文件（需包含 path、size 以及 gcid 或 etag/md5）" }

        val folderCache = ConcurrentHashMap<String, String>()
        val folderLock = Mutex()
        folderCache[""] = targetFolderId

        suspend fun ensureDir(parts: List<String>): String {
            var curPath = ""
            var curId = targetFolderId
            for (seg in parts) {
                curPath = if (curPath.isEmpty()) seg else "$curPath/$seg"
                folderCache[curPath]?.let { cached -> curId = cached; continue }
                curId = folderLock.withLock {
                    folderCache[curPath]?.let { return@withLock it }
                    val existing = files.listAll(curId).firstOrNull { it.isFolder && it.name == seg }?.id
                    val nextId = existing ?: files.mkdir(curId, seg)
                    folderCache[curPath] = nextId
                    nextId
                }
            }
            return curId
        }

        val gate = Semaphore(4)
        val completed = AtomicInteger(0)
        val results = coroutineScope {
            entries.map { entry ->
                async {
                    val fastEntry = FastlinkEntry(
                        path = entry.path,
                        etag = entry.md5.ifBlank { entry.gcid },
                        size = entry.size,
                    )
                    val res = gate.withPermit {
                        try {
                            val parts = entry.path.split('/')
                            val fileName = parts.last().also { OrganizeNaming.requireOutput(it) }
                            val parentId = if (parts.size > 1) ensureDir(parts.dropLast(1)) else targetFolderId
                            val resMap = buildMap<String, kotlinx.serialization.json.JsonElement> {
                                put("fileSize", JsonPrimitive(entry.size))
                                if (entry.md5.isNotBlank()) {
                                    put("md5", JsonPrimitive(entry.md5.lowercase()))
                                } else {
                                    put("gcid", JsonPrimitive(entry.gcid.uppercase()))
                                    if (entry.cid.isNotBlank()) put("cid", JsonPrimitive(entry.cid.uppercase()))
                                }
                            }
                            val body = JsonObject(
                                mapOf(
                                    "capacity" to JsonPrimitive(1),
                                    "name" to JsonPrimitive(fileName),
                                    "parentId" to JsonPrimitive(GuangyaMappers.toApiParentId(parentId)),
                                    "res" to JsonObject(resMap),
                                ),
                            )
                            http.apiPost(
                                "/nd.bizuserres.s/v1/get_res_center_token",
                                body,
                                allowedCodes = setOf(156),
                            )
                            FastlinkImportItemResult(fastEntry, FastlinkImportStatus.SUCCESS)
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
                                retryable = true,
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
                    val count = completed.incrementAndGet()
                    onProgress(count, entries.size, entry.fileName)
                    res
                }
            }.awaitAll()
        }
        return FastlinkImportResult(items = results)
    }

    internal fun parseFastTransferEntries(input: String): List<GuangyaFastTransferEntry> {
        val trimmed = input.trim()
        require(trimmed.isNotEmpty()) { "请输入秒传内容" }
        val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["files"] ?: root["list"] ?: root["items"]) as? JsonArray
            else -> null
        } ?: return emptyList()

        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val rawPath = listOf("path", "filePath", "name", "fileName").firstNotNullOfOrNull { k ->
                (obj[k]?.jsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
            } ?: return@mapNotNull null
            val clean = cleanImportPath(rawPath) ?: return@mapNotNull null
            val size = listOf("size", "fileSize", "resSize").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitive?.let { p -> p.longOrNull ?: p.contentOrNull?.toLongOrNull() }
            } ?: return@mapNotNull null
            if (size < 0) return@mapNotNull null
            val gcid = listOf("gcid", "gcId").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
            }.orEmpty().let { if (HASH_40.matches(it)) it else "" }
            val md5 = listOf("etag", "eTag", "md5").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
            }.orEmpty().let { if (HASH_32.matches(it)) it else "" }
            val cid = listOf("cid").firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
            }.orEmpty().let { if (HASH_40.matches(it)) it else "" }
            if (gcid.isBlank() && md5.isBlank()) return@mapNotNull null
            GuangyaFastTransferEntry(path = clean, size = size, md5 = md5, gcid = gcid, cid = cid)
        }
    }

    private companion object {
        val HASH_32 = Regex("^[0-9a-fA-F]{32}$")
        val HASH_40 = Regex("^[0-9a-fA-F]{40}$")
    }
}
