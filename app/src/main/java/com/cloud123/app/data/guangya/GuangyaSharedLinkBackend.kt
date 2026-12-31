package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.data.CloudShareUpdateRecord
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.CloudTransferredItem
import com.cloud123.app.data.SaveResultPending
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.sharedSavePendingKey
import com.cloud123.app.data.sharedSaveRequestOutcomeUnknown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

class GuangyaSharedLinkBackend(private val http: GuangyaHttpClient) : CloudSharedLinkBackend {
    private val accessTokens = ConcurrentHashMap<String, String>()
    private val pendingSaves = ConcurrentHashMap.newKeySet<Pair<String, String>>()

    private fun tokenCacheKey(ref: SharedLinkRef): String = "${ref.shareKey}|${ref.sharePwd}"

    override fun isSavePending(shareKey: String, account: String): Boolean =
        (account to sharedSavePendingKey(shareKey)) in pendingSaves

    override fun clearSavePending(shareKey: String, account: String): Boolean =
        pendingSaves.remove(account to sharedSavePendingKey(shareKey))

    private suspend fun ensureAccessToken(ref: SharedLinkRef): String {
        val key = tokenCacheKey(ref)
        accessTokens[key]?.takeIf { it.isNotBlank() }?.let { return it }
        val resp = http.apiPost(
            "/nd.bizuserres.s/v1/get_share_access_token",
            buildJsonObject {
                put("shareId", ref.shareKey)
                put("code", ref.sharePwd)
            },
        )
        val token = JsonDeep.findString(resp, listOf("accessToken", "access_token", "token"))
            ?: throw ApiException("无法获取光鸭分享访问令牌，请确认提取码")
        accessTokens[key] = token
        return token
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo {
        val summary = http.apiPost(
            "/nd.bizuserres.s/v1/get_share_summary",
            buildJsonObject { put("shareId", ref.shareKey) },
        )
        return GuangyaMappers.toSharedLinkInfo(summary, fallbackTitle = null)
    }

    override suspend fun list(
        ref: SharedLinkRef,
        parentFileId: String,
        page: Int,
        limit: Int,
    ): SharedLinkPage {
        val accessToken = ensureAccessToken(ref)
        val safePage = page.coerceAtLeast(1)
        val pageSize = limit.coerceIn(1, 100)
        val resp = http.apiPost(
            "/nd.bizuserres.s/v1/get_share_page_files_list",
            buildJsonObject {
                put("accessToken", accessToken)
                put("parentId", GuangyaMappers.toApiParentId(parentFileId))
                put("page", safePage)
                put("pageSize", pageSize)
                put("orderBy", 0)
                put("sortType", 0)
            },
        )
        val rows = GuangyaMappers.extractRows(resp)
        val files = rows.mapNotNull { GuangyaMappers.toSharedLinkFile(it) }
        val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
        val hasMore = rows.size >= pageSize && (total == null || safePage.toLong() * pageSize < total)
        return SharedLinkPage(files = files, nextPage = if (hasMore) safePage + 1 else 0)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val output = mutableListOf<SharedLinkFile>()
        val seen = mutableSetOf<String>()
        var page = 1
        while (page <= 200) {
            currentCoroutineContext().ensureActive()
            val batch = list(ref, parentFileId, page, limit = 100)
            var added = 0
            for (file in batch.files) {
                if (seen.add(file.id)) {
                    output += file
                    added++
                }
            }
            if (batch.nextPage <= 0 || added == 0) break
            page = batch.nextPage
        }
        return output
    }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val q = keyword.trim()
        val root = listAll(ref, "0")
        return if (q.isEmpty()) root else root.filter { it.name.contains(q, ignoreCase = true) }
    }

    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> {
        if (items.size <= 1) return items
        val folders = items.filter { it.isFolder }
        if (folders.isEmpty()) return items
        val covered = hashSetOf<String>()
        val visited = hashSetOf<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        folders.forEach { if (visited.add(it.id)) queue.addLast(it.id to 0) }
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (folderId, depth) = queue.removeFirst()
            if (depth >= 16) continue
            val children = listAll(ref, folderId)
            for (child in children) {
                covered += child.id
                if (child.isFolder && visited.add(child.id)) queue.addLast(child.id to depth + 1)
            }
        }
        return items.filterNot { it.id in covered }
    }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        val cleanIds = items.map { it.id }.filter { it.isNotBlank() }.distinct()
        require(cleanIds.isNotEmpty()) { "请选择至少一个要转存的项目" }
        val pendingPair = account to sharedSavePendingKey(ref.shareKey)
        if (pendingPair in pendingSaves) {
            throw SaveResultPending("未知", ApiException("上次转存结果尚未核对"))
        }
        val accessToken = ensureAccessToken(ref)
        pendingSaves.add(pendingPair)
        try {
            http.apiPost(
                "/nd.bizuserres.s/v1/restore_share",
                buildJsonObject {
                    put("accessToken", accessToken)
                    put("fileIds", JsonArray(cleanIds.map { JsonPrimitive(it) }))
                    put("parentId", GuangyaMappers.toApiParentId(targetParentId))
                },
            )
            pendingSaves.remove(pendingPair)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (pending: SaveResultPending) {
            throw pending
        } catch (expired: AuthExpiredException) {
            pendingSaves.remove(pendingPair)
            throw expired
        } catch (error: ApiException) {
            if (sharedSaveRequestOutcomeUnknown(error)) {
                throw SaveResultPending("未知", error)
            }
            pendingSaves.remove(pendingPair)
            throw error
        } catch (error: Exception) {
            throw SaveResultPending("未知", error)
        }
        return ""
    }

    override suspend fun awaitSave(taskId: String) = Unit

    override val supportsCloudTransferredHistory: Boolean = true
    override val supportsCloudShareUpdateHistory: Boolean = true

    override suspend fun fetchCloudTransferred(limit: Int): List<CloudTransferredItem> {
        val safeLimit = limit.coerceIn(1, 100)
        val resp = http.apiPost(
            "/userres/v1/get_restore_list",
            buildJsonObject {
                put("pageSize", safeLimit)
                put("cursor", 0)
                put("orderBy", 2)
                put("sortType", 1)
            },
        )
        val rows = GuangyaMappers.extractRows(resp)
        return rows.mapNotNull { row ->
            val pan = GuangyaMappers.toPanFile(row) ?: return@mapNotNull null
            val parentId = pan.parentId.ifBlank { "0" }
            val parentLabel = JsonDeep.findString(row, listOf("parentName", "parentPath", "dirName", "path"))
                ?.takeIf { it.isNotBlank() }
                ?: if (parentId == "0") "全部文件" else "网盘目录"
            val savedAt = maxOf(pan.createdAt, pan.modifiedAt)
            CloudTransferredItem(
                id = pan.id,
                provider = CloudProvider.GUANGYA,
                name = pan.name,
                isFolder = pan.isFolder,
                size = pan.size,
                savedAt = savedAt,
                targetFolderId = parentId,
                targetFolderLabel = parentLabel,
                thumbnail = pan.thumbnail,
                etag = pan.etag,
                cloudRecordId = pan.id,
            )
        }
    }

    override suspend fun fetchCloudShareUpdates(limit: Int): List<CloudShareUpdateRecord> {
        val targetLimit = limit.coerceIn(1, 100)
        val pageSize = targetLimit.coerceAtMost(20)
        val output = mutableListOf<CloudShareUpdateRecord>()
        val seen = hashSetOf<String>()
        var cursor = 0
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val resp = http.apiPost(
                "/userres/v1/get_subscription_list",
                buildJsonObject {
                    put("pageSize", pageSize)
                    put("cursor", cursor)
                    put("orderBy", 2)
                    put("sortType", 1)
                },
            )
            val rows = GuangyaMappers.extractRows(resp)
            if (rows.isEmpty()) return output
            var added = 0
            for (row in rows) {
                val rec = parseSubscriptionRow(row) ?: continue
                if (seen.add(rec.shareKey)) {
                    output += rec
                    added++
                    if (output.size >= targetLimit) return output
                }
            }
            val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
            cursor += rows.size
            if (rows.size < pageSize || added == 0 || (total != null && cursor >= total)) {
                return output
            }
        }
        return output
    }

    override suspend fun deleteCloudShareUpdate(cloudRecordId: String) {
        val clean = cloudRecordId.trim()
        if (clean.isEmpty()) return
        try {
            http.apiPost(
                "/userres/v1/delete_subscription",
                buildJsonObject {
                    put("subscriptionId", clean)
                    put("subscriptionIds", JsonArray(listOf(JsonPrimitive(clean))))
                },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            // 部分版本接口可能仅按单字段或未在服务端启用删除，忽略以免阻塞本地移除。
        }
    }

    internal fun parseSubscriptionRow(row: kotlinx.serialization.json.JsonObject): CloudShareUpdateRecord? {
        val rawUrl = JsonDeep.findString(row, listOf("shareUrl", "share_url", "url")).orEmpty()
        val shareId = JsonDeep.findString(row, listOf("shareId", "share_id", "shareKey", "share_key"))
            ?: extractShareIdFromUrl(rawUrl)
            ?: return null
        val subId = JsonDeep.findString(row, listOf("subscriptionId", "subscription_id", "id")).orEmpty()
        val code = JsonDeep.findString(row, listOf("code", "shareCode", "sharePwd", "passcode", "pwd")).orEmpty()
        val shareUrl = rawUrl.ifBlank { GuangyaConfig.shareUrl(shareId, code) }
        val title = JsonDeep.findString(row, listOf("title", "shareName", "shareTitle", "name"))
            .orEmpty().ifBlank { "光鸭分享" }
        val sharerName = JsonDeep.findString(row, listOf("sharerName", "ownerName", "nickName", "nickname", "userName", "creatorName"))
            .orEmpty()
        val targetFolderId = GuangyaMappers.normalizeParentId(
            JsonDeep.findString(row, listOf("targetParentId", "parentId", "parent_id", "dirId", "restoreParentId")),
        )
        val targetFolderLabel = JsonDeep.findString(row, listOf("targetPath", "parentPath", "parentName", "dirName"))
            .orEmpty().ifBlank { if (targetFolderId == "0") "全部文件" else "网盘目录" }
        val rawUpdated = JsonDeep.findLong(row, listOf("updateTime", "updatedAt", "utime", "mtime", "lastUpdateTime", "createTime", "ctime")) ?: 0L
        val updatedAt = when {
            rawUpdated <= 0L -> 0L
            rawUpdated < 10_000_000_000L -> rawUpdated * 1000L
            else -> rawUpdated
        }
        val status = JsonDeep.findInt(row, listOf("status", "shareStatus"))
        val expired = JsonDeep.findBoolean(row, listOf("expired", "isExpired", "deleted")) == true ||
            (status != null && status != 0 && status != 1)
        val expiration = when {
            expired -> "文件已删除"
            else -> JsonDeep.findString(row, listOf("expiration", "expireDesc", "validText")).orEmpty()
        }
        val nestedFiles = listOf("updateFiles", "files", "newFiles", "fileList", "items", "list")
            .firstNotNullOfOrNull { key -> row[key] as? JsonArray }
            .orEmpty()
        val updateFiles = nestedFiles.mapNotNull { elem ->
            val obj = elem as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val mapped = GuangyaMappers.toSharedLinkFile(obj) ?: return@mapNotNull null
            val thumb = JsonDeep.findString(obj, listOf("thumbnail", "cover", "thumbUrl", "posterUrl")).orEmpty()
            if (thumb.isNotBlank()) mapped.copy(thumbnail = thumb) else mapped
        }
        val updateCount = (JsonDeep.findInt(row, listOf("updateCount", "newCount", "updateFileCount")) ?: updateFiles.size)
            .coerceAtLeast(updateFiles.size)
        return CloudShareUpdateRecord(
            cloudRecordId = subId.ifBlank { shareId },
            provider = CloudProvider.GUANGYA,
            shareKey = shareId,
            sharePwd = code,
            shareUrl = shareUrl,
            title = title,
            sharerName = sharerName,
            expiration = expiration,
            targetFolderId = targetFolderId,
            targetFolderLabel = targetFolderLabel,
            updatedAt = updatedAt,
            updateCount = updateCount,
            expired = expired,
            updateFiles = updateFiles,
        )
    }

    private fun extractShareIdFromUrl(url: String): String? {
        if (url.isBlank()) return null
        return Regex("""/s/([A-Za-z0-9_-]+)""").find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }
}
