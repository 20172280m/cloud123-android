package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.MagnetTicket
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GuangyaOfflineBackend(private val http: GuangyaHttpClient) : CloudOfflineBackend {

    override suspend fun listAll(): List<OfflineTask> = listTasks(200)

    internal suspend fun listTasks(maxPages: Int = 1): List<OfflineTask> {
        val output = mutableListOf<OfflineTask>()
        val seenIds = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor = ""
        val pageSize = 50
        repeat(maxPages) {
            currentCoroutineContext().ensureActive()
            val body = buildJsonObject {
                put("pageSize", pageSize)
                put("status", JsonArray(ALL_STATUS_CODES.map { JsonPrimitive(it) }))
                if (cursor.isNotEmpty()) put("cursor", cursor)
            }
            val resp = http.apiPost("/nd.bizcloudcollection.s/v1/list_task", body)
            val rows = GuangyaMappers.extractRows(resp)
            for (row in rows) {
                val task = GuangyaMappers.toOfflineTask(row) ?: continue
                if (seenIds.add(task.id)) {
                    output += task
                }
            }
            val nextCursor = extractCursor(resp)
            if (rows.isEmpty() || nextCursor.isEmpty() || !seenCursors.add(nextCursor)) {
                return output
            }
            cursor = nextCursor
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
        submitTracked(resourceId, targetParentId)
    }

    internal suspend fun submitTracked(resourceId: String, targetParentId: String): MagnetTicket {
        require(resourceId.isNotBlank()) { "离线资源链接无效" }
        val response = http.apiPost(
            "/nd.bizcloudcollection.s/v1/create_task",
            buildJsonObject {
                put("url", resourceId)
                put("parentId", GuangyaMappers.toApiParentId(targetParentId))
            },
        )
        val data = response["data"] ?: response
        val taskId = JsonDeep.findString(data, listOf("taskId", "task_id"))
            ?: ((data as? JsonObject)?.get("id") as? JsonPrimitive)?.content
        val completed = (data as? JsonObject)?.takeIf { it.containsKey("status") }
            ?.let(GuangyaMappers::toOfflineTask)?.takeIf { it.success && it.fileId.isNotBlank() }
        return MagnetTicket(taskId.orEmpty(), task = completed)
    }

    override suspend fun abort(ids: List<String>) {
        val cleanIds = normalizeIds(ids)
        if (cleanIds.isEmpty()) return
        val body = buildJsonObject { put("taskIds", buildJsonArray { cleanIds.forEach { add(JsonPrimitive(it)) } }) }
        try {
            http.apiPost("/cloudcollection/v2/pause_task", body)
        } catch (err: ApiException) {
            // 光鸭云端对部分进行中任务会返回 410 / code 128（路径不允许访问）
            if (err.code == 410 || err.code == 128) {
                throw ApiException("光鸭云盘服务端暂不支持暂停该进行中任务", err.code)
            }
            throw err
        }
    }

    override suspend fun retry(ids: List<String>) {
        val cleanIds = normalizeIds(ids)
        if (cleanIds.isEmpty()) return
        val body = buildJsonObject { put("taskIds", buildJsonArray { cleanIds.forEach { add(JsonPrimitive(it)) } }) }
        postWithFallback("/cloudcollection/v2/retry_task", "/nd.bizcloudcollection.s/v2/retry_task", body)
    }

    /**
     * 仅删除离线任务记录（不传未在所有客户端一致验证的 deleteFile 参数）；
     * 「同时删除云盘文件」统一由上层 OfflineTaskActions 调用 /nd.bizuserres.s/v1/file/delete_file 移入回收站。
     */
    override suspend fun remove(ids: List<String>) {
        val cleanIds = normalizeIds(ids)
        if (cleanIds.isEmpty()) return
        val body = buildJsonObject { put("taskIds", buildJsonArray { cleanIds.forEach { add(JsonPrimitive(it)) } }) }
        postWithFallback("/cloudcollection/v2/delete_task", "/nd.bizcloudcollection.s/v2/delete_task", body)
    }

    override suspend fun removeByStatus(statuses: List<Int>) {
        if (statuses.isEmpty()) return
        val targetSet = statuses.toSet()
        val ids = normalizeIds(listAll().filter { it.status in targetSet }.map { it.id })
        for (chunk in ids.chunked(50)) {
            remove(chunk)
        }
    }

    override fun clearPendingSubmit(resourceId: String): Boolean = false

    private suspend fun postWithFallback(primary: String, fallback: String, body: JsonObject) {
        try {
            http.apiPost(primary, body)
        } catch (err: ApiException) {
            if (err.code == 404 || err.code == 405) {
                http.apiPost(fallback, body)
            } else {
                throw err
            }
        }
    }

    companion object {
        internal val ALL_STATUS_CODES = listOf(0, 1, 2, 3, 4, 5)

        internal fun normalizeIds(ids: List<String>): List<String> =
            ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        internal fun extractCursor(resp: JsonObject): String {
            val keys = listOf("cursor", "nextCursor", "next_cursor")
            val dataObj = resp["data"] as? JsonObject
            val candidate = keys.firstNotNullOfOrNull { key ->
                (dataObj?.get(key) as? JsonPrimitive)?.content?.trim()?.ifEmpty { null }
            } ?: keys.firstNotNullOfOrNull { key ->
                (resp[key] as? JsonPrimitive)?.content?.trim()?.ifEmpty { null }
            }
            return candidate.orEmpty()
        }
    }
}
