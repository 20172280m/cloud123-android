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
        val data = app.post("/offline_download/task/list", body) ?: throw ApiException("离线任务列表未返回数据")
        val list = data["list"] as? JsonArray ?: throw ApiException("离线任务列表格式无效")
        val tasks = list.map { (it as? JsonObject)?.toTask() ?: throw ApiException("离线任务项目格式无效") }
        require(page >= 1 && pageSize in 1..100 && tasks.size <= pageSize) { "离线任务分页参数或长度异常" }
        val total = if (data.containsKey("total")) (data["total"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
            ?: throw ApiException("离线任务总数无效") else 0L
        val hasMore = if (total > 0) page.toLong() * pageSize < total else tasks.size >= pageSize
        require(!hasMore || tasks.size == pageSize) { "离线任务分页未完整返回，请刷新" }
        return tasks to hasMore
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
        // 明确业务拒绝可按策略处理；无响应的IO/服务端错误结果未知。
        val data = try { client.post("/v2/offline_download/task/submit", body) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: com.cloud123.app.core.AuthExpiredException) { throw error }
        catch (error: ApiException) {
            if (error.code == 0 || error.code >= 500 || error.code == 408) throw OfflineSubmitPending(error)
            throw error
        } catch (error: Exception) { throw OfflineSubmitPending(error) }
        val receipt = (data?.get("task_list") as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw OfflineSubmitPending()
        requireReceipt(receipt)
    }

    companion object {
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

    private fun JsonObject.toTask(): OfflineTask {
        val status = intAny("status").takeIf { it in 0..4 } ?: 4
        val finish = parseDateTime(stringAny("finish_time"))
        return OfflineTask(
            id = stringAny("task_id"),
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
}
