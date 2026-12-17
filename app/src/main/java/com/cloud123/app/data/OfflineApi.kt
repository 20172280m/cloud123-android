package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun offlineSubmitFenceKey(resourceId: String): String {
    require(resourceId.isNotBlank() && resourceId.length <= 512) { "离线资源 ID 无效" }
    return java.security.MessageDigest.getInstance("SHA-256")
        .digest("cloud123-offline-submit:$resourceId".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

/** Durable account-scoped fence: an unknown submit must survive process death. */
internal object OfflineSubmissionFence {
    private const val KEY = "resource_keys"
    private const val MAX_PENDING = 10_000
    private val lock = Any()
    private val memory = mutableSetOf<Pair<String, String>>()

    private fun prefs(account: String) = com.cloud123.app.core.AccountStorage.preferences(
        com.cloud123.app.AppGraph.appContext, "cloud123_offline_submit_pending", account,
    )

    fun reserve(resourceId: String, account: String) {
        val key = offlineSubmitFenceKey(resourceId)
        synchronized(lock) {
            if (account to key in memory) throw OfflineSubmitPending(ApiException("该离线资源的提交结果尚未核对"))
            try {
                val stored = prefs(account).getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
                if (key in stored) throw OfflineSubmitPending(ApiException("该离线资源的提交结果尚未核对"))
                require(stored.size < MAX_PENDING) { "待核对离线提交过多，请先核对现有任务" }
                stored += key
                check(prefs(account).edit().putStringSet(KEY, stored).commit()) { "离线提交保护保存失败，未提交请求" }
            } catch (pending: OfflineSubmitPending) {
                throw pending
            } catch (error: Exception) {
                memory.add(account to key)
                throw OfflineSubmitPending(error)
            }
            memory.add(account to key)
        }
    }

    fun clear(resourceId: String, account: String): Boolean {
        val key = offlineSubmitFenceKey(resourceId)
        synchronized(lock) {
            val pair = account to key
            val stored = prefs(account).getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
            if (key !in stored && pair !in memory) return false
            stored.remove(key)
            val editor = prefs(account).edit()
            if (stored.isEmpty()) editor.remove(KEY) else editor.putStringSet(KEY, stored)
            check(editor.commit()) { "离线提交保护解除失败" }
            memory.remove(pair)
            return true
        }
    }
}

data class OfflineTask(
    val id: String,
    val name: String,
    val size: Long,
    val downloaded: Long,
    val progress: Int,
    val speed: Long,
    val status: Int,
    val failReason: String,
    val createdAt: Long,
    val finishedAt: Long,
    val type: Int,
) {
    val active: Boolean get() = status == 0 || status == 3 || status == 4
    val success: Boolean get() = status == 2
}

/** 离线下载：列表走 App profile；resolve/submit/abort/delete 默认安卓口径，备份开关开时走网页 profile（与鸿蒙一致）。 */
class OfflineApi(private val app: OpenApiClient, private val web: OpenApiClient) {
    private val client get() = web

    suspend fun listPage(page: Int, pageSize: Int = 15, statuses: List<Int> = emptyList()): Pair<List<OfflineTask>, Boolean> {
        val body = buildJsonObject {
            put("current_page", page)
            put("page_size", pageSize)
            if (statuses.isNotEmpty()) put("status_arr", JsonArray(statuses.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        val data = app.post("/offline_download/task/list", body)
        return parseListPage(data, page, pageSize)
    }

    suspend fun abort(ids: List<String>) = setAbort(ids, true)

    suspend fun retry(ids: List<String>) = setAbort(ids, false)

    private suspend fun setAbort(ids: List<String>, abort: Boolean) {
        if (ids.isEmpty()) return
        val body = buildJsonObject {
            put("all", false)
            put("is_abort", abort)
            put("task_ids", buildJsonArray { ids.forEach { add(it) } })
        }
        client.post("/offline_download/task/abort", body)
    }

    suspend fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        val body = buildJsonObject { put("task_ids", buildJsonArray { ids.forEach { add(it) } }) }
        client.post("/offline_download/task/delete", body)
    }

    suspend fun removeByStatus(statuses: List<Int>) {
        if (statuses.isEmpty()) return
        val body = buildJsonObject {
            put("status_arr", JsonArray(statuses.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        client.post("/offline_download/task/delete", body)
    }

    data class Resolved(val resourceId: String, val name: String, val size: Long, val fileIds: List<String>)

    suspend fun listAll(): List<OfflineTask> {
        val output = mutableListOf<OfflineTask>()
        val seen = mutableSetOf<String>()
        for (page in 1..1000) {
            val (batch, more) = listPage(page, 100)
            require(batch.all { it.id.isNotBlank() && seen.add(it.id) }) { "离线任务分页重复或无效，请刷新" }
            output += batch
            require(output.size <= 10_000) { "离线任务超过10000项，请先清理记录" }
            if (!more) return output
            require(batch.isNotEmpty()) { "离线任务分页为空但仍有后续页" }
        }
        throw ApiException("离线任务分页超过上限")
    }

    suspend fun resolve(url: String): Resolved {
        require(OfflineBatchRules.validUrl(url)) { "仅支持 magnet: 或 http(s) 链接" }
        val data = client.post("/v2/offline_download/task/resolve", buildJsonObject { put("urls", url) })
            ?: throw ApiException("链接解析未返回结果")
        val item = (data["list"] as? JsonArray)?.firstOrNull() as? JsonObject ?: throw ApiException("链接解析未返回结果")
        return parseResolved(item)
    }

    fun clearPendingSubmit(resourceId: String): Boolean =
        OfflineSubmissionFence.clear(resourceId, com.cloud123.app.core.AccountStorage.namespace)

    suspend fun submit(resourceId: String, fileIds: List<String>) {
        require(resourceId.isNotBlank() && fileIds.isNotEmpty() && fileIds.size <= 20_000 && fileIds.all { it.toLongOrNull()?.let { id -> id > 0 } == true }) { "离线资源或文件 ID 无效" }
        val body = buildJsonObject {
            put("resource_list", buildJsonArray {
                add(buildJsonObject {
                    put("resource_id", resourceId)
                    put("select_file_id", buildJsonArray { fileIds.distinct().forEach { add(it.toLong()) } })
                })
            })
        }
        // Persist before the non-idempotent POST; a lost response/cancel must not be resubmitted after restart.
        val account = com.cloud123.app.core.AccountStorage.namespace
        OfflineSubmissionFence.reserve(resourceId, account)
        val data = try { client.post("/v2/offline_download/task/submit", body) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: com.cloud123.app.core.AuthExpiredException) {
            OfflineSubmissionFence.clear(resourceId, account)
            throw error
        }
        catch (error: ApiException) {
            if (error.code == 0 || error.code == 408 || error.code in 500..599) throw OfflineSubmitPending(error)
            OfflineSubmissionFence.clear(resourceId, account)
            throw error
        } catch (error: Exception) { throw OfflineSubmitPending(error) }
        val receipt = (data?.get("task_list") as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw OfflineSubmitPending()
        try { requireReceipt(receipt) }
        catch (pending: OfflineSubmitPending) { throw pending }
        catch (error: ApiException) {
            OfflineSubmissionFence.clear(resourceId, account)
            throw error
        }
        try { OfflineSubmissionFence.clear(resourceId, account) }
        catch (error: Exception) { throw OfflineSubmitPending(error) }
    }

    companion object {
        /**
         * 删光/删任务后服务端可能不返 list（缺失或 null）、data 为空，
         * 旧解析直接报「离线任务列表格式无效」，刷新每轮都失败、旧任务一直留在界面。
         * 空结果按空列表处理；total 兼容数字字符串；list 兼容 task_list/tasks 别名。
         */
        internal fun parseListPage(data: JsonObject?, page: Int, pageSize: Int): Pair<List<OfflineTask>, Boolean> {
            require(page >= 1 && pageSize in 1..100) { "离线任务分页参数或长度异常" }
            if (data == null) return emptyList<OfflineTask>() to false
            val totalRaw = data["total"] ?: data["Total"]
            val total = when (totalRaw) {
                null, kotlinx.serialization.json.JsonNull -> null
                is JsonPrimitive -> totalRaw.longOrNull
                    ?: totalRaw.contentOrNullCompat()?.toLongOrNull()
                    ?: throw ApiException("离线任务总数无效")
                else -> throw ApiException("离线任务总数无效")
            }?.takeIf { it >= 0 } ?: if (totalRaw == null || totalRaw == kotlinx.serialization.json.JsonNull) null
                else throw ApiException("离线任务总数无效")
            val listRaw = listOf("list", "task_list", "tasks", "info_list", "InfoList")
                .firstNotNullOfOrNull { data[it]?.takeIf { v -> v != kotlinx.serialization.json.JsonNull } }
            val rows: List<JsonObject> = when (listRaw) {
                null -> {
                    if (total != null && total > 0) throw ApiException("离线任务列表格式无效")
                    emptyList()
                }
                is JsonArray -> listRaw.map {
                    it as? JsonObject ?: throw ApiException("离线任务项目格式无效")
                }
                is JsonObject -> listOf(listRaw)
                else -> throw ApiException("离线任务列表格式无效")
            }
            val tasks = rows.map { it.toTask() }
            require(tasks.size <= pageSize) { "离线任务分页参数或长度异常" }
            val hasMore = if (total != null && total > 0) page.toLong() * pageSize < total else tasks.size >= pageSize
            require(!hasMore || tasks.size == pageSize) { "离线任务分页未完整返回，请刷新" }
            return tasks to hasMore
        }

        private fun JsonPrimitive.contentOrNullCompat(): String? =
            if (isString) content else null

        private fun JsonObject.toTask(): OfflineTask {
            val status = intAny("status").takeIf { it in 0..4 } ?: 4
            val finish = parseDateTime(stringAny("finish_time"))
            return OfflineTask(
                id = stringAny("task_id", "id"),
                name = stringAny("name").ifBlank { "未命名任务" },
                size = longAny("size"),
                downloaded = longAny("downloaded"),
                progress = intAny("progress").coerceIn(0, 100),
                speed = longAny("speed"),
                status = status,
                failReason = stringAny("fail_reason"),
                createdAt = parseDateTime(stringAny("create_time")),
                finishedAt = if (status == 2) finish else 0L,
                type = intAny("type"),
            )
        }

        internal fun parseResolved(item: JsonObject): Resolved {
            val result = (item["result"] as? JsonPrimitive)?.intOrNull ?: throw ApiException("离线解析缺少有效结果状态")
            if (result != 0) {
                val code = item.intAny("err_code")
                throw ApiException(item.stringAny("err_msg").ifBlank { OfflineBatchRules.errorMessage(code) }, code)
            }
            val resourceId = item.stringAny("id")
            require(resourceId.isNotBlank()) { "链接解析缺少资源 ID" }
            val rows = item["files"] as? JsonArray ?: throw ApiException("解析成功但没有可下载文件")
            require(rows.size <= 20_000) { "离线资源文件过多" }
            val ids = rows.map { element ->
                val row = element as? JsonObject ?: throw ApiException("离线资源文件格式无效")
                row.stringAny("id").also { require(it.toLongOrNull()?.let { id -> id > 0 } == true) { "离线资源文件 ID 无效" } }
            }
            require(ids.distinct().size == ids.size) { "离线资源包含重复文件 ID" }
            require(ids.isNotEmpty() && ids.all { it.toLongOrNull()?.let { id -> id > 0 } == true }) { "解析成功但没有有效的可下载文件" }
            return Resolved(resourceId, item.stringAny("name").ifBlank { "离线任务" }, item.longAny("size").coerceAtLeast(0), ids)
        }
        internal fun requireReceipt(receipt: JsonObject) {
            val result = (receipt["result"] as? JsonPrimitive)?.intOrNull ?: throw OfflineSubmitPending()
            if (result != 0) {
                val code = receipt.intAny("err_code")
                throw ApiException(receipt.stringAny("err_msg").ifBlank { OfflineBatchRules.errorMessage(code) }, code)
            }
        }
    }

}
