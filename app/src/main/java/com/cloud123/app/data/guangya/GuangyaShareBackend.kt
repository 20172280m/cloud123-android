package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.SharePage
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.data.SharesFetchResult
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GuangyaShareBackend(private val http: GuangyaHttpClient) : CloudShareBackend {

    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage {
        val startPageIndex = cursor.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val pageSize = limit.coerceIn(1, 100)
        val q = keyword.trim()
        val collected = mutableListOf<ShareRecord>()
        var pageIndex = startPageIndex
        var hasMore = false
        val maxPagesPerCall = if (q.isEmpty()) 1 else 200

        repeat(maxPagesPerCall) {
            currentCoroutineContext().ensureActive()
            val resp = http.apiPost(
                "/nd.bizuserres.s/v1/get_share_list",
                buildJsonObject {
                    put("page", pageIndex)
                    put("pageSize", pageSize)
                    put("orderType", 1)
                    put("sortType", 1)
                },
            )
            val rows = GuangyaMappers.extractRows(resp)
            val batch = rows.mapNotNull { GuangyaMappers.toShareRecord(it) }.let { list ->
                if (q.isEmpty()) list else list.filter { it.shareName.contains(q, ignoreCase = true) }
            }
            collected += batch
            val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
            hasMore = rows.isNotEmpty() && rows.size >= pageSize && (total == null || (pageIndex + 1L) * pageSize < total)
            pageIndex += 1
            if (q.isEmpty() || !hasMore || collected.size >= pageSize) {
                return SharePage(
                    records = collected,
                    nextCursor = if (hasMore) pageIndex.toString() else "",
                    hasMore = hasMore,
                )
            }
        }
        return SharePage(
            records = collected,
            nextCursor = if (hasMore) pageIndex.toString() else "",
            hasMore = hasMore,
        )
    }

    override suspend fun enrichStats(record: ShareRecord): ShareRecord {
        if (record.shareKey.isBlank()) return record.copy(statsResolved = true)
        val summary = http.apiPost(
            "/nd.bizuserres.s/v1/get_share_summary",
            buildJsonObject { put("shareId", record.shareKey) },
        )
        return GuangyaMappers.mergeShareSummary(record, summary)
    }

    override suspend fun cancel(shareId: String) {
        require(shareId.isNotBlank()) { "分享记录 ID 无效" }
        http.apiPost(
            "/nd.bizuserres.s/v1/delete_share",
            buildJsonObject {
                put("shareIds", JsonArray(listOf(JsonPrimitive(shareId))))
            },
        )
    }

    override suspend fun create(name: String, fileIds: List<String>, password: String): String {
        val cleanIds = fileIds.filter { it.isNotBlank() }.distinct()
        require(cleanIds.isNotEmpty()) { "未选择要分享的文件" }
        val cleanPwd = password.trim()
        val resp = http.apiPost(
            "/nd.bizuserres.s/v1/share_file",
            buildJsonObject {
                put("fileIds", JsonArray(cleanIds.map { JsonPrimitive(it) }))
                put("title", name.ifBlank { "光鸭分享" })
                put("validateDuration", 0)
                put("shareType", 1)
                put("code", cleanPwd)
                put("autoFillCode", cleanPwd.isEmpty())
                put("trafficLimit", "0")
                put("maxRestoreCount", 0)
                put("downloadType", 1)
            },
        )
        val directUrl = JsonDeep.findString(resp, listOf("url", "shareUrl", "share_url", "link"))
        if (!directUrl.isNullOrBlank()) return directUrl
        val shareId = JsonDeep.findString(resp, listOf("shareId", "share_id"))
            ?: throw ApiException("分享已创建，但未返回分享链接")
        val code = JsonDeep.findString(resp, listOf("code", "shareCode", "share_code")) ?: cleanPwd
        return GuangyaConfig.shareUrl(shareId, code)
    }

    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        val results = mutableListOf<ShareResultItem>()
        files.forEachIndexed { idx, file ->
            currentCoroutineContext().ensureActive()
            val url = create(file.name, listOf(file.id), "")
            val item = ShareResultItem(
                name = file.name,
                url = url,
                copyText = "📁 ${file.name}\n🔗 $url",
                reused = false,
                fileId = file.id,
            )
            results += item
            onResult?.invoke(item)
            onProgress?.invoke(idx + 1, files.size)
        }
        return results
    }

    override suspend fun listAll(keyword: String): SharesFetchResult {
        val all = mutableListOf<ShareRecord>()
        var cursor = "0"
        var complete = true
        val seen = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        while (seenCursors.add(cursor)) {
            currentCoroutineContext().ensureActive()
            val page = try {
                list(cursor = cursor, keyword = keyword, limit = 100)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                complete = false
                break
            }
            for (r in page.records) {
                if (seen.add(r.shareId)) {
                    all += r
                }
            }
            if (!page.hasMore || page.nextCursor.isBlank() || page.nextCursor in seenCursors) break
            cursor = page.nextCursor
        }
        return SharesFetchResult(records = all, complete = complete)
    }
}
