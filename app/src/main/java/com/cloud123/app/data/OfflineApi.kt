package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val fileId: String = "",
    val parentFileId: String = "",
    val infoHash: String = "",
) {
    val active: Boolean get() = status == 0 || status == 3 || status == 4
    val success: Boolean get() = status == 2
}

/** 离线下载：列表走 App profile；resolve/submit/abort/delete 默认安卓口径，备份开关开时走网页 profile（与鸿蒙一致）。 */
class OfflineApi(private val app: OpenApiClient, private val web: OpenApiClient) : CloudOfflineBackend {
    private val client get() = web

    internal suspend fun listPageResult(
        page: Int,
        pageSize: Int = 15,
        statuses: List<Int> = emptyList(),
    ): OfflineListPage {
        val body = buildJsonObject {
            put("current_page", page)
            put("page_size", pageSize)
            if (statuses.isNotEmpty()) put("status_arr", JsonArray(statuses.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        val data = app.post("/offline_download/task/list", body)
        return parsePageResult(data, page, pageSize)
    }

    suspend fun listPage(page: Int, pageSize: Int = 15, statuses: List<Int> = emptyList()): Pair<List<OfflineTask>, Boolean> =
        listPageResult(page, pageSize, statuses).let { it.tasks to it.hasMore }

    override suspend fun abort(ids: List<String>) = setAbort(ids, true)

    override suspend fun retry(ids: List<String>) = setAbort(ids, false)

    private suspend fun setAbort(ids: List<String>, abort: Boolean) {
        if (ids.isEmpty()) return
        val body = buildJsonObject {
            put("all", false)
            put("is_abort", abort)
            put("task_ids", buildJsonArray { ids.forEach { add(it) } })
        }
        client.post("/offline_download/task/abort", body)
    }

    override suspend fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        val body = buildJsonObject { put("task_ids", buildJsonArray { ids.forEach { add(it) } }) }
        client.post("/offline_download/task/delete", body)
    }

    override suspend fun removeByStatus(statuses: List<Int>) {
        if (statuses.isEmpty()) return
        val body = buildJsonObject {
            put("status_arr", JsonArray(statuses.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        client.post("/offline_download/task/delete", body)
    }

    data class Resolved(val resourceId: String, val name: String, val size: Long, val fileIds: List<String>)

    override suspend fun listAll(): List<OfflineTask> =
        collectAllPages { page, pageSize -> listPageResult(page, pageSize) }

    override suspend fun resolve(url: String): Resolved {
        require(OfflineBatchRules.validUrl(url)) { "仅支持 magnet: 或 http(s) 链接" }
        val data = client.post("/v2/offline_download/task/resolve", buildJsonObject { put("urls", url) })
            ?: throw ApiException("链接解析未返回结果")
        val item = (data["list"] as? JsonArray)?.firstOrNull() as? JsonObject ?: throw ApiException("链接解析未返回结果")
        return parseResolved(item)
    }

    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray): Resolved =
        throw ApiException("123云盘离线下载暂不支持直接上传 .torrent 种子文件，请改用磁力链接")

    override fun clearPendingSubmit(resourceId: String): Boolean =
        OfflineSubmissionFence.clear(resourceId, com.cloud123.app.core.AccountStorage.namespace)

    override suspend fun submit(resourceId: String, fileIds: List<String>) =
        submitToFolder(resourceId, fileIds, "0")

    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) {
        submitToFolderForAccount(
            resourceId = resourceId,
            fileIds = fileIds,
            targetParentId = targetParentId,
            account = com.cloud123.app.core.AccountStorage.namespace,
        )
    }

    suspend fun submitToFolderForAccount(
        resourceId: String,
        fileIds: List<String>,
        targetParentId: String,
        account: String,
    ) {
        require(resourceId.isNotBlank() && fileIds.isNotEmpty() && fileIds.size <= 20_000 && fileIds.all { it.toLongOrNull()?.let { id -> id > 0 } == true }) { "离线资源或文件 ID 无效" }
        val targetDirId = targetParentId.trim().takeIf { it.isNotEmpty() && it != "0" }?.toLongOrNull()
        val body = buildJsonObject {
            put("resource_list", buildJsonArray {
                add(buildJsonObject {
                    put("resource_id", resourceId)
                    put("select_file_id", buildJsonArray { fileIds.distinct().forEach { add(it.toLong()) } })
                })
            })
            if (targetDirId != null && targetDirId > 0L) {
                put("parent_file_id", targetDirId)
            }
        }
        // Persist before the non-idempotent POST; a lost response/cancel must not be resubmitted after restart.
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
        private const val MAX_TASKS = 20_000

        internal data class OfflineListPage(
            val tasks: List<OfflineTask>,
            val hasMore: Boolean,
            val total: Long? = null,
        )

        internal suspend fun collectAllPages(
            pageSize: Int = 100,
            fetch: suspend (page: Int, pageSize: Int) -> OfflineListPage,
        ): List<OfflineTask> {
            val output = mutableListOf<OfflineTask>()
            val seen = mutableSetOf<String>()
            var knownTotal: Long? = null
            for (page in 1..1000) {
                currentCoroutineContext().ensureActive()
                val batch = fetch(page, pageSize)
                require(batch.tasks.all { it.id.isNotBlank() }) { "离线任务缺少有效 ID，请刷新" }
                if (batch.total != null) knownTotal = batch.total
                var added = 0
                for (task in batch.tasks) {
                    if (seen.add(task.id)) {
                        output += task
                        added++
                        require(output.size <= MAX_TASKS) { "离线任务超过${MAX_TASKS}项，请先清理记录" }
                    }
                }
                if (knownTotal != null && output.size.toLong() >= knownTotal) return output
                if (batch.tasks.isEmpty() || (page > 1 && added == 0)) return output
                val needsMore = batch.hasMore || (knownTotal != null && output.size.toLong() < knownTotal)
                if (!needsMore) return output
            }
            throw ApiException("离线任务分页超过上限")
        }

        internal fun parsePageResult(data: JsonObject?, page: Int, pageSize: Int): OfflineListPage {
            require(page >= 1 && pageSize in 1..1000) { "离线任务分页参数或长度异常" }
            if (data == null) return OfflineListPage(emptyList(), hasMore = false, total = null)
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
                is JsonArray -> {
                    require(listRaw.size <= MAX_TASKS) { "离线任务超过${MAX_TASKS}项，请先清理记录" }
                    listRaw.map { it as? JsonObject ?: throw ApiException("离线任务项目格式无效") }
                }
                is JsonObject -> listOf(listRaw)
                else -> throw ApiException("离线任务列表格式无效")
            }
            val tasks = rows.map { it.toTask() }
            // 服务端在任务较多时可能忽略 page_size 一次返回超过请求长度的列表，或按自身更小页长返回，不能用 tasks.size <= pageSize / == pageSize 直接判错。
            val hasMore = when {
                tasks.isEmpty() -> {
                    if (page == 1 && total != null && total > 0) {
                        throw ApiException("离线任务分页未完整返回，请刷新")
                    }
                    false
                }
                total != null -> when {
                    total == 0L -> false
                    tasks.size.toLong() >= total -> false
                    else -> page.toLong() * tasks.size < total
                }
                else -> tasks.size >= pageSize
            }
            return OfflineListPage(tasks = tasks, hasMore = hasMore, total = total)
        }

        internal fun parseListPage(data: JsonObject?, page: Int, pageSize: Int): Pair<List<OfflineTask>, Boolean> =
            parsePageResult(data, page, pageSize).let { it.tasks to it.hasMore }

        private fun JsonPrimitive.contentOrNullCompat(): String? =
            if (isString) content else null

        private fun JsonObject.toTask(): OfflineTask {
            val status = intAny("status").takeIf { it in 0..4 } ?: 4
            val finish = parseDateTime(stringAny("finish_time"))
            val fileId = stringAny("file_id", "fileId", "target_file_id", "result_file_id")
                .trim()
                .takeIf { it.isNotEmpty() && it != "0" }
                .orEmpty()
            val parentFileId = stringAny(
                "parent_file_id",
                "parentFileId",
                "dir_id",
                "dirId",
                "upload_dir_id",
                "save_dir_id",
                "target_parent_id",
            ).trim()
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
                fileId = fileId,
                parentFileId = parentFileId,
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
