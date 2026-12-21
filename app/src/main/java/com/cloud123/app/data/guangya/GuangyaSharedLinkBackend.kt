package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.data.CloudSharedLinkBackend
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
}
