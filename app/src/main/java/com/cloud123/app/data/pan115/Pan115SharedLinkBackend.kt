package com.cloud123.app.data.pan115

import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.Pan115HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 115 网盘他人分享浏览与转存后端（`115cdn.com/webapi/share/snap` + `webapi.115.com/share/receive`）。 */
class Pan115SharedLinkBackend(
    private val http: Pan115HttpClient,
) : CloudSharedLinkBackend {
    override fun isSavePending(shareKey: String, account: String): Boolean = false
    override fun clearSavePending(shareKey: String, account: String): Boolean = false

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo {
        val resp = snap(ref, cid = "0", offset = 0, limit = 1)
        val data = resp["data"] as? JsonObject ?: throw ApiException("未获取到 115 分享信息")
        return Pan115Mappers.toSharedLinkInfo(data)
    }

    override suspend fun list(ref: SharedLinkRef, parentFileId: String, page: Int, limit: Int): SharedLinkPage {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 200)
        val offset = (safePage - 1) * safeLimit
        val resp = snap(ref, cid = Pan115Mappers.normalizeParentId(parentFileId), offset = offset, limit = safeLimit)
        val data = resp["data"] as? JsonObject ?: return SharedLinkPage(emptyList(), 0)
        val rows = (data["list"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val files = rows.mapNotNull(Pan115Mappers::toSharedLinkFile)
        val count = Pan115Mappers.directInt(data, "count") ?: files.size
        val hasMore = offset + rows.size < count && rows.isNotEmpty()
        return SharedLinkPage(files = files, nextPage = if (hasMore) safePage + 1 else 0)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val all = mutableListOf<SharedLinkFile>()
        var page = 1
        repeat(50) {
            val res = list(ref, parentFileId, page, limit = 100)
            all += res.files
            if (res.nextPage <= 0) return all
            page = res.nextPage
        }
        return all
    }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val kw = keyword.trim().lowercase()
        val root = listAll(ref, "0")
        return if (kw.isEmpty()) root else root.filter { it.name.lowercase().contains(kw) }
    }

    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> =
        items.distinctBy { it.id }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        require(items.isNotEmpty()) { "请至少选择一个要转存的项目" }
        http.postForm(
            url = Pan115Config.API_SHARE_RECEIVE,
            referer = Pan115Config.shareReferer(ref.shareKey, ref.sharePwd),
            form = listOf(
                "share_code" to ref.shareKey,
                "receive_code" to ref.sharePwd,
                "file_id" to items.joinToString(",") { it.id },
                "cid" to Pan115Mappers.normalizeParentId(targetParentId),
            ),
        )
        return ""
    }

    override suspend fun awaitSave(taskId: String) {
        // 115 share/receive 为同步返回，无需轮询。
    }

    private suspend fun snap(ref: SharedLinkRef, cid: String, offset: Int, limit: Int): JsonObject =
        http.getJson(
            url = Pan115Config.API_SHARE_SNAP,
            referer = Pan115Config.shareReferer(ref.shareKey, ref.sharePwd),
            query = mapOf(
                "share_code" to ref.shareKey,
                "receive_code" to ref.sharePwd,
                "cid" to cid,
                "offset" to offset.toString(),
                "limit" to limit.toString(),
                "asc" to "0",
                "format" to "json",
            ),
        )
}
