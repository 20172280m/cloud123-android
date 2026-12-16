package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ArchiveNode(
    val key: String,
    val name: String,
    val size: Long,
    val isFolder: Boolean,
    val children: List<ArchiveNode>,
    val payload: JsonObject,
)

data class ArchiveListResult(
    val taskId: Long,
    val nodes: List<ArchiveNode>,
)

class ArchivePasswordRequired(message: String) : Exception(message)
class ArchiveSubmitPending(val taskId: Long = 0L, cause: Throwable? = null) : Exception(
    "解压请求已受理或结果不明${if (taskId > 0) "（任务 $taskId）" else ""}；请先核对目标目录，未自动重复提交", cause,
)

/** 云解压：archive 接口（默认安卓 profile，备份开关开时走网页 profile），列目录与解压都按 task 轮询。 */
class ArchiveApi(private val client: OpenApiClient) {
    private fun pendingPrefs() = com.cloud123.app.core.AccountStorage.preferences(
        com.cloud123.app.AppGraph.appContext, "cloud123_archive_uncompress_pending",
    )

    private fun pendingArchiveIds(): MutableSet<String> =
        pendingPrefs().getStringSet("file_ids", emptySet()).orEmpty().toMutableSet()

    private fun persistPending(ids: Set<String>) {
        val editor = pendingPrefs().edit()
        if (ids.isEmpty()) editor.remove("file_ids") else editor.putStringSet("file_ids", ids.toSet())
        check(editor.commit()) { "解压核对状态保存失败，未提交请求" }
    }

    fun isUncompressPending(fileId: String): Boolean = fileId in pendingArchiveIds()

    /** Only the explicit confirmation UI may clear an unknown submission fence. */
    fun clearPendingUncompress(fileId: String): Boolean {
        val id = fileId.toLongOrNull()?.takeIf { it > 0 && fileId == it.toString() } ?: return false
        val pending = pendingArchiveIds()
        if (!pending.remove(id.toString())) return false
        persistPending(pending)
        return true
    }

    private val submitLock = Mutex()

    suspend fun list(fileId: String, password: String = ""): ArchiveListResult {
        var data = client.get(
            "/restful/goapi/v1/archive/file/list",
            linkedMapOf("fileId" to fileId, "password" to password),
        ) ?: throw ApiException("获取压缩包列表失败")
        val initialError = data.intAny("errCode")
        if (initialError in setOf(6003, 7003)) throw ArchivePasswordRequired(businessMessage(data, "需要压缩包密码"))
        if (initialError != 0) throw ApiException(businessMessage(data, "获取压缩包列表失败"))
        var taskId = data.longAny("taskId")
        val hasList = data["list"] is JsonArray
        var direct = if (hasList) parseNodes(data) else emptyList()
        if (direct.isNotEmpty()) return ArchiveListResult(taskId, direct)
        if (taskId <= 0) {
            require(hasList) { "压缩包列表响应缺少目录内容" }
            return ArchiveListResult(0, emptyList())
        }
        repeat(40) {
            delay(900)
            data = client.get(
                "/restful/goapi/v1/archive/file/status",
                linkedMapOf("fileId" to fileId, "taskId" to taskId.toString(), "taskType" to "1"),
            ) ?: throw ApiException("获取压缩包列表失败")
            val err = data.intAny("errCode")
            if (err == 7003 || err == 6003) throw ArchivePasswordRequired(data.stringAny("errMsg").ifBlank { "需要压缩包密码" })
            if (err != 0) throw ApiException(businessMessage(data, "获取压缩包列表失败"))
            when (data.intAny("state")) {
                2 -> return ArchiveListResult(taskId, parseNodes(data))
                3 -> throw ApiException(businessMessage(data, "获取压缩包列表失败"))
            }
        }
        throw ApiException("获取压缩包列表超时")
    }

    suspend fun uncompress(
        fileId: String,
        password: String,
        targetFileId: String,
        payloads: List<JsonObject>,
        taskId: Long,
    ): Long = submitLock.withLock {
        val archiveId = fileId.toLongOrNull()?.takeIf { it > 0 && fileId == it.toString() }
            ?: throw IllegalArgumentException("压缩包 ID 无效")
        val targetId = targetFileId.toLongOrNull()?.takeIf { it >= 0 && targetFileId == it.toString() }
            ?: throw IllegalArgumentException("解压目标目录无效，请重新选择")
        require(taskId >= 0 && payloads.isNotEmpty() && payloads.size <= 20_000) { "解压任务或所选条目无效" }
        val archiveKey = archiveId.toString()
        val pending = pendingArchiveIds()
        require(archiveKey !in pending) { "上次解压结果尚未确认；请先检查目标目录，确认后再解除重复提交保护" }
        persistPending(pending + archiveKey)
        val body = buildJsonObject {
            put("fileId", archiveId)
            put("password", password)
            put("targetFileId", targetId)
            put("list", buildJsonArray { payloads.forEach { add(it) } })
            put("taskId", taskId)
        }
        val data = try {
            client.post("/restful/goapi/v1/archive/file/uncompress", body)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (expired: com.cloud123.app.core.AuthExpiredException) {
            persistPending(pending)
            throw expired
        } catch (error: ApiException) {
            if (error.code == 0 || error.code == 408 || error.code in 500..599) throw ArchiveSubmitPending(cause = error)
            persistPending(pending)
            if (error.code in setOf(6003, 7003)) throw ArchivePasswordRequired(error.message ?: "需要压缩包密码")
            throw error
        } catch (error: Exception) {
            throw ArchiveSubmitPending(cause = error)
        } ?: throw ArchiveSubmitPending()
        val submitError = data.intAny("errCode")
        if (submitError in setOf(6003, 7003)) {
            persistPending(pending)
            throw ArchivePasswordRequired(businessMessage(data, "需要压缩包密码"))
        }
        if (submitError != 0) {
            persistPending(pending)
            throw ApiException(businessMessage(data, "解压失败"))
        }
        val newTask = data.longAny("taskId")
        if (newTask <= 0) throw ArchiveSubmitPending(cause = ApiException("解压响应未返回任务 ID"))
        repeat(60) {
            delay(1_000)
            val status = try {
                client.get(
                    "/restful/goapi/v1/archive/file/status",
                    linkedMapOf("fileId" to archiveId.toString(), "taskId" to newTask.toString(), "taskType" to "2"),
                )
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                throw ArchiveSubmitPending(newTask, error)
            } ?: throw ArchiveSubmitPending(newTask)
            val err = status.intAny("errCode")
            if (err == 6003 || err == 7003) {
                throw ArchiveSubmitPending(newTask, ArchivePasswordRequired(status.stringAny("errMsg").ifBlank { "需要压缩包密码" }))
            }
            if (err == 6004) {
                persistPending(pending)
                return@withLock newTask
            }
            if (err != 0) throw ArchiveSubmitPending(newTask, ApiException(businessMessage(status, "解压任务未成功确认")))
            when (status.intAny("state")) {
                2 -> {
                    persistPending(pending)
                    return@withLock newTask
                }
                3 -> throw ArchiveSubmitPending(newTask, ApiException(businessMessage(status, "解压任务失败，可能已有部分文件写入")))
            }
        }
        throw ArchiveSubmitPending(newTask, ApiException("解压任务查询超时"))
    }

    private fun parseNodes(data: JsonObject): List<ArchiveNode> = parseArchiveNodes(data)

    companion object {
        internal fun parseArchiveNodes(data: JsonObject): List<ArchiveNode> {
            val list = data["list"] as? JsonArray ?: throw ApiException("压缩包目录响应缺少列表")
            var count = 0
            val keys = mutableSetOf<String>()
            fun node(row: JsonObject, parent: String, depth: Int): ArchiveNode {
                require(depth <= 32 && ++count <= 20_000) { "压缩包目录层级或数量超过上限" }
                val name = row.stringAny("fileName")
                require(name.isNotBlank() && name.length <= 1024 && name !in setOf(".", "..") && '/' !in name && '\\' !in name) { "压缩包文件名无效" }
                val key = if (parent.isEmpty()) name else "$parent/$name"
                require(keys.add(key)) { "压缩包目录存在重名项目" }
                val children = (row["childFiles"] as? JsonArray).orEmpty().map { child ->
                    node(child as? JsonObject ?: throw ApiException("压缩包条目格式无效"), key, depth + 1)
                }
                return ArchiveNode(key, name, row.longAny("fileSize").also { require(it >= 0) }, row.intAny("fileType") == 1, children, row)
            }
            return list.map { node(it as? JsonObject ?: throw ApiException("压缩包条目格式无效"), "", 1) }
        }
    }

    private fun businessMessage(data: JsonObject, fallback: String): String =
        data.stringAny("errMsg").ifBlank { fallback }
}
