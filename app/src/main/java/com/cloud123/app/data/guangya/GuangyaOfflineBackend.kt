package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GuangyaOfflineBackend(private val http: GuangyaHttpClient) : CloudOfflineBackend {

    override suspend fun listAll(): List<OfflineTask> {
        val output = mutableListOf<OfflineTask>()
        val seenIds = mutableSetOf<String>()
        var page = 0
        val pageSize = 50
        while (page < 100) {
            currentCoroutineContext().ensureActive()
            val resp = http.apiPost(
                "/nd.bizcloudcollection.s/v1/list_task",
                buildJsonObject {
                    put("page", page)
                    put("pageSize", pageSize)
                    put("status", JsonArray(listOf(0, 1, 3, 4).map { JsonPrimitive(it) }))
                },
            )
            val rows = GuangyaMappers.extractRows(resp)
            var added = 0
            for (row in rows) {
                val task = GuangyaMappers.toOfflineTask(row) ?: continue
                if (seenIds.add(task.id)) {
                    output += task
                    added++
                }
            }
            val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
            val hasMore = rows.size >= pageSize && (total == null || (page + 1L) * pageSize < total)
            if (!hasMore || added == 0) break
            page++
        }
        return output
    }

    override suspend fun resolve(url: String): OfflineApi.Resolved {
        val clean = url.trim()
        require(clean.isNotBlank()) { "请输入有效的磁力链接或下载链接" }
        val resp = http.apiPost(
            "/nd.bizcloudcollection.s/v1/resolve_res",
            buildJsonObject { put("url", clean) },
        )
        return GuangyaMappers.toResolvedOffline(clean, resp)
    }

    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray): OfflineApi.Resolved {
        require(bytes.isNotEmpty()) { "种子文件内容为空" }
        val resp = http.apiMultipart(
            path = "/nd.bizcloudcollection.s/v1/resolve_torrent",
            fieldName = "torrent",
            fileName = fileName.ifBlank { "task.torrent" },
            bytes = bytes,
        )
        return GuangyaMappers.toResolvedOffline(fileName, resp)
    }

    override suspend fun submit(resourceId: String, fileIds: List<String>) =
        submitToFolder(resourceId, fileIds, "")

    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) {
        require(resourceId.isNotBlank()) { "离线资源链接无效" }
        http.apiPost(
            "/nd.bizcloudcollection.s/v1/create_task",
            buildJsonObject {
                put("url", resourceId)
                put("parentId", GuangyaMappers.toApiParentId(targetParentId))
            },
        )
    }

    override suspend fun abort(ids: List<String>): Unit =
        throw ApiException("光鸭云盘协议暂不支持取消离线任务")

    override suspend fun retry(ids: List<String>): Unit =
        throw ApiException("光鸭云盘协议暂不支持重试离线任务，请重新提交链接")

    override suspend fun remove(ids: List<String>): Unit =
        throw ApiException("光鸭云盘协议暂不支持删除离线任务")

    override suspend fun removeByStatus(statuses: List<Int>): Unit =
        throw ApiException("光鸭云盘协议暂不支持清理离线任务")

    override fun clearPendingSubmit(resourceId: String): Boolean = false
}
