package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.SharePage
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.data.SharesFetchResult
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 115 网盘我的分享后端（`share/slist` / `share/send` / `share/updateshare`）。 */
class Pan115ShareBackend(
    private val http: Pan115HttpClient,
    private val userIdProvider: () -> String,
) : CloudShareBackend {
    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage {
        val offset = cursor.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val safeLimit = limit.coerceIn(1, 200)
        val resp = http.getJson(
            url = Pan115Config.API_SHARE_LIST,
            query = mapOf(
                "offset" to offset.toString(),
                "limit" to safeLimit.toString(),
            ),
        )
        val rows = (resp["list"] as? JsonArray
            ?: (resp["data"] as? JsonObject)?.get("list") as? JsonArray
            ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }
        val kw = keyword.trim().lowercase()
        val records = rows.mapNotNull(Pan115Mappers::toShareRecord)
            .let { list -> if (kw.isEmpty()) list else list.filter { it.shareName.lowercase().contains(kw) || it.shareKey.lowercase().contains(kw) } }
        val total = Pan115Mappers.directInt(resp, "count") ?: rows.size
        val nextOffset = offset + rows.size
        val hasMore = nextOffset < total && rows.isNotEmpty()
        return SharePage(records = records, nextCursor = if (hasMore) nextOffset.toString() else "", hasMore = hasMore)
    }

    override suspend fun cancel(shareId: String) {
        http.postForm(
            url = Pan115Config.API_SHARE_UPDATE,
            form = listOf(
                "share_code" to shareId,
                "action" to "cancel",
            ),
        )
    }

    override suspend fun create(name: String, fileIds: List<String>, password: String): String {
        require(fileIds.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        val uid = userIdProvider().ifBlank {
            val nav = http.getJson(Pan115Config.API_USER_NAV)
            JsonDeep.findString(nav, listOf("user_id", "uid")).orEmpty()
        }
        val form = mutableListOf(
            "user_id" to uid,
            "file_ids" to fileIds.joinToString(","),
            "ignore_warn" to "1",
        )
        val resp = http.postForm(url = Pan115Config.API_SHARE_SEND, form = form)
        val data = resp["data"] as? JsonObject ?: resp
        val shareCode = JsonDeep.findString(data, listOf("share_code")).orEmpty()
        val receiveCode = JsonDeep.findString(data, listOf("receive_code")).orEmpty()
        val shareUrl = JsonDeep.findString(data, listOf("share_url")).orEmpty()
            .ifBlank { if (shareCode.isNotBlank()) "https://115cdn.com/s/$shareCode" else "" }
        if (shareUrl.isBlank()) throw ApiException("115 创建分享未返回链接")
        return if (receiveCode.isNotBlank() && !shareUrl.contains("password=")) {
            "$shareUrl?password=$receiveCode"
        } else {
            shareUrl
        }
    }

    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        val results = mutableListOf<ShareResultItem>()
        files.forEachIndexed { idx, file ->
            val url = create(file.name, listOf(file.id), "")
            val pwd = if (url.contains("password=")) url.substringAfter("password=").substringBefore('&') else ""
            val copyText = if (pwd.isNotBlank()) "${file.name}\n链接：$url\n提取码：$pwd" else "${file.name}\n链接：$url"
            val item = ShareResultItem(
                name = file.name,
                url = url,
                copyText = copyText,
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
        var cursor = ""
        var complete = true
        repeat(50) {
            try {
                val page = list(cursor = cursor, keyword = keyword, limit = 100)
                all += page.records
                if (!page.hasMore || page.nextCursor.isBlank()) return SharesFetchResult(all, complete)
                cursor = page.nextCursor
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                complete = false
                return SharesFetchResult(all, complete)
            }
        }
        return SharesFetchResult(all, complete)
    }
}
