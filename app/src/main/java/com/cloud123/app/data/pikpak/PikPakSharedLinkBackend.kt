package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.Http
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.CloudShareUpdateRecord
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.CloudTransferredItem
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.JsonDeep
import io.github.nihildigit.pikpak.ShareInfo
import io.github.nihildigit.pikpak.ShareStatus
import io.github.nihildigit.pikpak.ShareUnavailableException
import io.github.nihildigit.pikpak.awaitTasks
import io.github.nihildigit.pikpak.getShareInfo
import io.github.nihildigit.pikpak.listShareFiles
import io.github.nihildigit.pikpak.restoreShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** PikPak 他人分享解析与转存后端（复用 pikpak-kotlin 的 getShareInfo / listShareFiles / restoreShare）。 */
class PikPakSharedLinkBackend(
    private val auth: PikPakAuthRepository,
) : CloudSharedLinkBackend {

    private data class CachedShare(
        val passCodeToken: String,
        val info: ShareInfo,
        val ancestorByFolderId: ConcurrentHashMap<String, List<String>> = ConcurrentHashMap(),
        val pageTokenByKey: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
    )

    private val shareCache = ConcurrentHashMap<String, CachedShare>()
    private val eventsJson = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile
    private var discoveredShareUpdates: List<CloudShareUpdateRecord> = emptyList()
    @Volatile
    private var shareTargetFolderByShareId: Map<String, String> = emptyMap()

    fun clearSession() {
        shareCache.clear()
        discoveredShareUpdates = emptyList()
        shareTargetFolderByShareId = emptyMap()
    }

    override fun isSavePending(shareKey: String, account: String): Boolean = false
    override fun clearSavePending(shareKey: String, account: String): Boolean = false

    private fun cacheKey(ref: SharedLinkRef): String = "${ref.shareKey.trim()}|${ref.sharePwd.trim()}"

    private suspend fun ensureShare(ref: SharedLinkRef, forceRefresh: Boolean = false): CachedShare {
        val key = cacheKey(ref)
        if (!forceRefresh) {
            shareCache[key]?.let { return it }
        }
        val info = auth.client().getShareInfo(ref.shareKey.trim(), ref.sharePwd.trim())
        val cached = CachedShare(passCodeToken = info.passCodeToken, info = info)
        info.files.forEach { entry ->
            cached.ancestorByFolderId[entry.id] = if (entry.isFolder) listOf(entry.id) else emptyList()
        }
        if (shareCache.size >= MAX_SHARE_CACHE) {
            shareCache.keys.take(shareCache.size - MAX_SHARE_CACHE + 1).forEach { shareCache.remove(it) }
        }
        shareCache[key] = cached
        return cached
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo = try {
        val cached = ensureShare(ref, forceRefresh = true)
        val info = cached.info
        val exp = info.expirationAt.trim()
        val expirationText = if (exp.isEmpty() || exp == "-1") "" else exp
        SharedLinkInfo(
            shareName = info.title.ifBlank { "PikPak 分享" },
            sharerName = info.owner.nickname,
            sharerAvatar = info.owner.avatar,
            hasPwd = false,
            expired = info.shareStatus.isNotEmpty() && info.shareStatus != ShareStatus.OK,
            expiration = expirationText,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: ShareUnavailableException) {
        if (error.needsPassCode) {
            SharedLinkInfo(
                shareName = "PikPak 加密分享",
                sharerName = "",
                sharerAvatar = "",
                hasPwd = true,
                expired = false,
                expiration = "",
            )
        } else {
            throw ApiException(PikPakMappers.friendlyError(error))
        }
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun list(
        ref: SharedLinkRef,
        parentFileId: String,
        page: Int,
        limit: Int,
    ): SharedLinkPage = try {
        val cached = ensureShare(ref, forceRefresh = false)
        val apiParent = PikPakConfig.toApiParentId(parentFileId)
        val safePage = page.coerceAtLeast(1)
        val keyPrefix = apiParent
        if (safePage == 1) {
            cached.pageTokenByKey.keys.removeAll { it.startsWith("$keyPrefix|") }
        }
        val token = if (safePage == 1) "" else cached.pageTokenByKey["$keyPrefix|$safePage"].orEmpty()
        if (safePage > 1 && token.isEmpty()) {
            return SharedLinkPage(files = emptyList(), nextPage = 0)
        }
        val resp = auth.client().listShareFiles(
            shareId = ref.shareKey.trim(),
            passCodeToken = cached.passCodeToken,
            parentId = apiParent,
            pageToken = token,
        )
        val currentAncestors = if (apiParent.isEmpty()) emptyList() else cached.ancestorByFolderId[apiParent].orEmpty()
        resp.files.forEach { child ->
            cached.ancestorByFolderId[child.id] = if (child.isFolder) currentAncestors + child.id else currentAncestors
        }
        if (resp.nextPageToken.isNotEmpty()) {
            cached.pageTokenByKey["$keyPrefix|${safePage + 1}"] = resp.nextPageToken
        }
        SharedLinkPage(
            files = resp.files.map(PikPakMappers::toSharedLinkFile),
            nextPage = if (resp.nextPageToken.isNotEmpty()) safePage + 1 else 0,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val collected = mutableListOf<SharedLinkFile>()
        var page = 1
        repeat(50) {
            currentCoroutineContext().ensureActive()
            val res = list(ref, parentFileId, page, limit = 100)
            collected += res.files
            if (res.nextPage <= 0) return collected
            page = res.nextPage
        }
        return collected
    }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return listAll(ref, "0")
        // 复用 list() 进行 BFS 递归遍历，确保子目录文件的 ancestorIds 一并写入缓存以便直接转存。
        return searchShareTreeBfs(
            rootParentId = "0",
            keyword = kw,
            maxDirs = MAX_SEARCH_DIRS,
            maxResults = MAX_SEARCH_RESULTS,
        ) { dirId -> listAll(ref, dirId) }
    }

    internal data class ParsedPikPakEvents(
        val items: List<CloudTransferredItem>,
        val shareUpdates: List<CloudShareUpdateRecord>,
        val shareTargets: Map<String, String>,
    )

    companion object {
        private const val MAX_SHARE_CACHE = 32
        private const val MAX_SEARCH_DIRS = 200
        private const val MAX_SEARCH_RESULTS = 500

        internal fun parseEventsPayload(root: JsonObject): ParsedPikPakEvents {
            val events = (root["events"] as? JsonArray).orEmpty()
            val items = mutableListOf<CloudTransferredItem>()
            val shareUpdates = linkedMapOf<String, CloudShareUpdateRecord>()
            val shareTargets = linkedMapOf<String, String>()
            for (elem in events) {
                val ev = elem as? JsonObject ?: continue
                val eventType = JsonDeep.findString(ev, listOf("type")).orEmpty()
                if (eventType.equals("TYPE_PLAY", ignoreCase = true)) continue
                val refRes = ev["reference_resource"] as? JsonObject
                val id = refRes?.let { JsonDeep.findString(it, listOf("id")) }
                    ?: JsonDeep.findString(ev, listOf("file_id", "id"))
                    ?: continue
                val name = refRes?.let { JsonDeep.findString(it, listOf("name")) }
                    ?: JsonDeep.findString(ev, listOf("file_name", "name"))
                    ?: continue
                val kind = refRes?.let { JsonDeep.findString(it, listOf("kind")) }
                    ?: JsonDeep.findString(ev, listOf("kind")).orEmpty()
                val isFolder = kind.equals("drive#folder", ignoreCase = true)
                val size = if (isFolder) 0L else {
                    (refRes?.let { JsonDeep.findLong(it, listOf("size")) }
                        ?: JsonDeep.findLong(ev, listOf("file_size", "size"))
                        ?: 0L).coerceAtLeast(0L)
                }
                val rawParent = refRes?.let { JsonDeep.findString(it, listOf("parent_id")) }
                    ?: JsonDeep.findString(ev, listOf("folder_id", "parent_id")).orEmpty()
                val targetFolderId = PikPakConfig.fromApiParentId(rawParent)
                val thumb = refRes?.let { JsonDeep.findString(it, listOf("thumbnail_link", "icon_link")) }
                    ?: JsonDeep.findString(ev, listOf("thumbnail_link", "icon_link")).orEmpty()
                val savedAt = PikPakConfig.parseIsoMillis(
                    JsonDeep.findString(ev, listOf("created_time", "modified_time"))
                        ?: refRes?.let { JsonDeep.findString(it, listOf("created_time", "modified_time")) },
                )
                items += CloudTransferredItem(
                    id = id,
                    provider = CloudProvider.PIKPAK,
                    name = name,
                    isFolder = isFolder,
                    size = size,
                    savedAt = savedAt,
                    targetFolderId = targetFolderId,
                    targetFolderLabel = if (targetFolderId == "0") "全部文件" else "网盘目录",
                    thumbnail = thumb,
                    etag = refRes?.let { JsonDeep.findString(it, listOf("hash")) }.orEmpty(),
                    cloudRecordId = JsonDeep.findString(ev, listOf("id")).orEmpty().ifBlank { id },
                )
                val refParams = refRes?.get("params") as? JsonObject
                val rawShareUrl = refParams?.let { JsonDeep.findString(it, listOf("url")) }.orEmpty()
                val shareId = refParams?.let { JsonDeep.findString(it, listOf("original_share_id", "share_id")) }
                    ?: JsonDeep.findString(ev, listOf("original_share_id", "share_id"))
                    ?: PikPakConfig.parseShareLinkMatch(rawShareUrl)?.second
                if (!shareId.isNullOrBlank()) {
                    if (targetFolderId != "0") shareTargets.putIfAbsent(shareId, targetFolderId)
                    if (shareId !in shareUpdates) {
                        shareUpdates[shareId] = CloudShareUpdateRecord(
                            cloudRecordId = shareId,
                            provider = CloudProvider.PIKPAK,
                            shareKey = shareId,
                            shareUrl = rawShareUrl.ifBlank { PikPakConfig.shareUrl(shareId) },
                            title = name,
                            targetFolderId = targetFolderId,
                            targetFolderLabel = if (targetFolderId == "0") "全部文件" else "网盘目录",
                            updatedAt = savedAt,
                        )
                    }
                }
            }
            return ParsedPikPakEvents(items, shareUpdates.values.toList(), shareTargets)
        }

        internal fun parsePikPakShareUpdates(
            followRoot: JsonObject?,
            reviewRoot: JsonObject?,
            eventFallback: List<CloudShareUpdateRecord> = emptyList(),
            targetFolderByShareId: Map<String, String> = emptyMap(),
        ): List<CloudShareUpdateRecord> {
            val merged = LinkedHashMap<String, CloudShareUpdateRecord>()

            // 1) /share_updates/v1/list_follow：已关注的全部云端分享链接
            val follows = (followRoot?.get("follow_record") as? JsonArray).orEmpty()
            for (elem in follows) {
                val row = elem as? JsonObject ?: continue
                val shareId = JsonDeep.findString(row, listOf("share_id")).orEmpty()
                if (shareId.isBlank()) continue
                val status = JsonDeep.findString(row, listOf("share_status")).orEmpty()
                val statusText = JsonDeep.findString(row, listOf("share_status_text")).orEmpty()
                val expired = status.isNotBlank() && !status.equals("OK", ignoreCase = true)
                val rawName = JsonDeep.findString(row, listOf("share_name")).orEmpty().trim()
                val cleanName = rawName.trimStart('/').trim().ifBlank {
                    if (expired) "已失效 PikPak 分享" else "PikPak 分享"
                }
                val sharer = JsonDeep.findString(row, listOf("share_user_name")).orEmpty().trim()
                    .replace("\u200B", "")
                val expRaw = JsonDeep.findString(row, listOf("expiration_at", "share_expire_time")).orEmpty()
                val expiration = when {
                    expired -> statusText.ifBlank { "文件已被删除" }
                    expRaw == "-1" -> "永久有效"
                    else -> statusText
                }
                val updatedAt = maxOf(
                    PikPakConfig.parseIsoMillis(JsonDeep.findString(row, listOf("share_update_time"))),
                    PikPakConfig.parseIsoMillis(JsonDeep.findString(row, listOf("follow_time"))),
                    PikPakConfig.parseIsoMillis(JsonDeep.findString(row, listOf("created_time"))),
                )
                val targetId = targetFolderByShareId[shareId].orEmpty().ifBlank { "0" }
                merged[shareId] = CloudShareUpdateRecord(
                    cloudRecordId = shareId,
                    provider = CloudProvider.PIKPAK,
                    shareKey = shareId,
                    shareUrl = PikPakConfig.shareUrl(shareId),
                    title = cleanName,
                    sharerName = sharer,
                    expiration = expiration,
                    targetFolderId = targetId,
                    targetFolderLabel = if (targetId == "0") "全部文件" else "网盘目录",
                    updatedAt = updatedAt,
                    expired = expired,
                )
            }

            // 2) /share_updates/v1/review：云端直出的更新动态（含具体新增 file_ids、大小与缩略图）
            val reviews = (reviewRoot?.get("update_records") as? JsonArray).orEmpty()
            for (elem in reviews) {
                val row = elem as? JsonObject ?: continue
                val shareId = JsonDeep.findString(row, listOf("share_id")).orEmpty()
                if (shareId.isBlank()) continue
                val recType = JsonDeep.findString(row, listOf("record_type")).orEmpty()
                val statusText = JsonDeep.findString(row, listOf("status_text")).orEmpty()
                val isDelete = recType.equals("delete", ignoreCase = true)
                val isUpdate = recType.equals("update", ignoreCase = true)
                val updatedAt = maxOf(
                    PikPakConfig.parseIsoMillis(JsonDeep.findString(row, listOf("updated_at"))),
                    PikPakConfig.parseIsoMillis(JsonDeep.findString(row, listOf("created_at"))),
                )
                val userName = JsonDeep.findString(row, listOf("user_name")).orEmpty().trim().replace("\u200B", "")
                val shareTitle = JsonDeep.findString(row, listOf("share_title")).orEmpty().trim()
                val folderNamePath = JsonDeep.findString(row, listOf("folder_name")).orEmpty().trim()
                val rootTitle = shareTitle.ifBlank {
                    folderNamePath.substringBefore(" > ").trim()
                }.trimStart('/').trim()
                val thumb = JsonDeep.findString(row, listOf("thumbnail")).orEmpty()
                val fileCount = (JsonDeep.findInt(row, listOf("file_count")) ?: 0).coerceAtLeast(0)
                val totalSize = (JsonDeep.findLong(row, listOf("file_total_size")) ?: 0L).coerceAtLeast(0L)
                val rawFileIds = JsonDeep.findString(row, listOf("file_ids")).orEmpty()
                    .split(',')
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                val newFiles = if (isUpdate && rawFileIds.isNotEmpty()) {
                    val displayName = folderNamePath.substringAfterLast(" > ").trim().ifBlank { "新增文件" }
                    rawFileIds.mapIndexed { idx, fid ->
                        val itemName = if (rawFileIds.size == 1) displayName else "$displayName (${idx + 1}/${rawFileIds.size})"
                        val itemSize = if (rawFileIds.size == 1) totalSize else 0L
                        SharedLinkFile(
                            id = fid,
                            name = itemName,
                            isFolder = false,
                            size = itemSize,
                            etag = "",
                            thumbnail = if (idx == 0) thumb else "",
                        )
                    }
                } else {
                    emptyList()
                }

                val existing = merged[shareId]
                if (existing != null) {
                    val combinedFiles = (existing.updateFiles + newFiles).distinctBy { it.id }
                    merged[shareId] = existing.copy(
                        title = if (existing.title.startsWith("PikPak") && rootTitle.isNotBlank()) rootTitle else existing.title,
                        sharerName = existing.sharerName.ifBlank { userName },
                        updatedAt = maxOf(existing.updatedAt, updatedAt),
                        expired = existing.expired || isDelete,
                        expiration = if (isDelete && statusText.isNotBlank()) statusText else existing.expiration,
                        updateFiles = combinedFiles,
                        updateCount = maxOf(existing.updateCount + fileCount, combinedFiles.size),
                    )
                } else {
                    val targetId = targetFolderByShareId[shareId].orEmpty().ifBlank { "0" }
                    merged[shareId] = CloudShareUpdateRecord(
                        cloudRecordId = shareId,
                        provider = CloudProvider.PIKPAK,
                        shareKey = shareId,
                        shareUrl = PikPakConfig.shareUrl(shareId),
                        title = rootTitle.ifBlank { if (isDelete) "已失效 PikPak 分享" else "PikPak 分享" },
                        sharerName = userName,
                        expiration = if (isDelete) statusText.ifBlank { "文件已被删除" } else "永久有效",
                        targetFolderId = targetId,
                        targetFolderLabel = if (targetId == "0") "全部文件" else "网盘目录",
                        updatedAt = updatedAt,
                        updateCount = maxOf(fileCount, newFiles.size),
                        expired = isDelete,
                        updateFiles = newFiles,
                    )
                }
            }

            // 3) 补充来自 /drive/v1/events TYPE_RESTORE 的历史转存原链接（未在关注列表里的也能找回）
            for (evShare in eventFallback) {
                merged.putIfAbsent(evShare.shareKey, evShare)
            }
            return merged.values.sortedByDescending { it.updatedAt }
        }
    }

    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> =
        items.distinctBy { it.id }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        require(items.isNotEmpty()) { "请选择要转存的文件" }
        return try {
            val cached = ensureShare(ref, forceRefresh = false)
            val cli = auth.client()
            val toParentId = PikPakConfig.toApiParentId(targetParentId)
            val groups = items.distinctBy { it.id }.groupBy { item ->
                val storedAncestors = cached.ancestorByFolderId[item.id].orEmpty()
                if (item.isFolder && storedAncestors.isNotEmpty()) {
                    storedAncestors.dropLast(1)
                } else {
                    storedAncestors
                }
            }
            val taskIds = mutableListOf<String>()
            for ((parentAncestors, groupItems) in groups) {
                currentCoroutineContext().ensureActive()
                val result = cli.restoreShare(
                    shareId = ref.shareKey.trim(),
                    passCodeToken = cached.passCodeToken,
                    fileIds = groupItems.map { it.id },
                    toParentId = toParentId,
                    ancestorIds = parentAncestors,
                )
                if (result.restoreTaskId.isNotBlank()) {
                    taskIds += result.restoreTaskId
                }
            }
            taskIds.joinToString(",")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun awaitSave(taskId: String) {
        val ids = taskId.split(',').map(String::trim).filter(String::isNotEmpty)
        if (ids.isEmpty()) return
        try {
            auth.client().awaitTasks(ids, pollIntervalMs = 500L, timeoutMs = 60_000L)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override val supportsCloudTransferredHistory: Boolean = true
    override val supportsCloudShareUpdateHistory: Boolean = true

    private suspend fun pikpakApiGetJson(url: String): JsonObject? = withContext(Dispatchers.IO) {
        val session = auth.currentSdkSessionOrNull()
        val token = session?.accessToken?.trim().orEmpty()
        if (token.isEmpty()) return@withContext null
        val deviceId = session?.deviceId?.takeIf { it.isNotBlank() } ?: auth.store.ensureDeviceId()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("X-Device-Id", deviceId)
            .header("Accept", "application/json")
            .get()
            .build()
        val rawBody = try {
            CancellableHttp.use(Http.client.newCall(req)) { resp, _ ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return@withContext null
        }
        if (rawBody.isBlank()) return@withContext null
        runCatching { eventsJson.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()
    }

    override suspend fun fetchCloudTransferred(limit: Int): List<CloudTransferredItem> {
        val safeLimit = limit.coerceIn(1, 100)
        val root = pikpakApiGetJson(
            "https://api-drive.mypikpak.com/drive/v1/events?page_token=&limit=$safeLimit&thumbnail_size=SIZE_MEDIUM&filters=",
        ) ?: return emptyList()
        return parsePikPakEvents(root)
    }

    override suspend fun fetchCloudShareUpdates(limit: Int): List<CloudShareUpdateRecord> {
        val safeLimit = limit.coerceIn(1, 100)
        val (followRoot, reviewRoot) = coroutineScope {
            val followDeferred = async {
                pikpakApiGetJson("https://api-drive.mypikpak.com/share_updates/v1/list_follow?page_token=")
            }
            val reviewDeferred = async {
                pikpakApiGetJson("https://api-drive.mypikpak.com/share_updates/v1/review?page_token=0")
            }
            followDeferred.await() to reviewDeferred.await()
        }
        return parsePikPakShareUpdates(
            followRoot = followRoot,
            reviewRoot = reviewRoot,
            eventFallback = discoveredShareUpdates,
            targetFolderByShareId = shareTargetFolderByShareId,
        ).take(safeLimit)
    }

    internal fun parsePikPakEvents(root: JsonObject): List<CloudTransferredItem> {
        val parsed = parseEventsPayload(root)
        discoveredShareUpdates = parsed.shareUpdates
        if (parsed.shareTargets.isNotEmpty()) shareTargetFolderByShareId = parsed.shareTargets
        return parsed.items
    }
}

/** 通用 BFS 分享目录递归搜索：防循环、限目录数与结果数，根目录错误上抛、子目录异常跳过。 */
internal suspend fun searchShareTreeBfs(
    rootParentId: String,
    keyword: String,
    maxDirs: Int = 200,
    maxResults: Int = 500,
    listDir: suspend (parentId: String) -> List<SharedLinkFile>,
): List<SharedLinkFile> {
    val kw = keyword.trim()
    if (kw.isEmpty()) return listDir(rootParentId)
    val queue = ArrayDeque<String>()
    val visited = HashSet<String>()
    val matches = LinkedHashMap<String, SharedLinkFile>()
    queue.add(rootParentId)
    visited.add(rootParentId)
    var visitedDirs = 0

    while (queue.isNotEmpty() && visitedDirs < maxDirs && matches.size < maxResults) {
        currentCoroutineContext().ensureActive()
        val currentDir = queue.removeFirst()
        visitedDirs++
        val entries = try {
            listDir(currentDir)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            if (visitedDirs == 1) throw error
            continue
        }
        for (entry in entries) {
            if (entry.name.contains(kw, ignoreCase = true) && matches.size < maxResults) {
                matches.putIfAbsent(entry.id, entry)
            }
            if (entry.isFolder && entry.id.isNotBlank() && visited.size < maxDirs && visited.add(entry.id)) {
                queue.add(entry.id)
            }
        }
    }
    return matches.values.sortedWith(
        compareByDescending<SharedLinkFile> { it.isFolder }.thenBy { it.name.lowercase() },
    )
}
