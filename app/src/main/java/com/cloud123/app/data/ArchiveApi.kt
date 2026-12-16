package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.coroutines.delay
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

/** 云解压：archive 接口（默认安卓 profile，备份开关开时走网页 profile），列目录与解压都按 task 轮询。 */
class ArchiveApi(private val client: OpenApiClient) {

    suspend fun list(fileId: String, password: String = ""): ArchiveListResult {
        var data = client.get(
            "/restful/goapi/v1/archive/file/list",
            linkedMapOf("fileId" to fileId, "password" to password),
        ) ?: throw ApiException("获取压缩包列表失败")
        val initialError = data.intAny("errCode")
        if (initialError in setOf(6003, 7003)) throw ArchivePasswordRequired(businessMessage(data, "需要压缩包密码"))
        if (initialError != 0) throw ApiException(businessMessage(data, "获取压缩包列表失败"))
        var taskId = data.longAny("taskId")
        var direct = parseNodes(data)
        if (direct.isNotEmpty()) return ArchiveListResult(taskId, direct)
        if (taskId <= 0) return ArchiveListResult(0, emptyList())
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
    ): Long {
        val body = buildJsonObject {
            put("fileId", fileId.toLongOrNull() ?: 0L)
            put("password", password)
            put("targetFileId", targetFileId.toLongOrNull() ?: 0L)
            put("list", buildJsonArray { payloads.forEach { add(it) } })
            put("taskId", taskId)
        }
        val data = client.post("/restful/goapi/v1/archive/file/uncompress", body)
            ?: throw ApiException("解压失败")
        val newTask = data.longAny("taskId")
        if (newTask <= 0) throw ApiException(businessMessage(data, "解压失败"))
        repeat(60) {
            delay(1_000)
            val status = client.get(
                "/restful/goapi/v1/archive/file/status",
                linkedMapOf("fileId" to fileId, "taskId" to newTask.toString(), "taskType" to "2"),
            ) ?: throw ApiException("解压失败")
            val err = status.intAny("errCode")
            if (err == 6003 || err == 7003) throw ArchivePasswordRequired(status.stringAny("errMsg").ifBlank { "需要压缩包密码" })
            if (err == 6004) return newTask
            if (err != 0 && err != 6004) throw ApiException(businessMessage(status, "解压失败"))
            when (status.intAny("state")) {
                2 -> return newTask
                3 -> throw ApiException(businessMessage(status, "解压失败"))
            }
        }
        throw ApiException("解压超时，请稍后在文件列表查看")
    }

    private fun parseNodes(data: JsonObject): List<ArchiveNode> = parseArchiveNodes(data)

    companion object {
        internal fun parseArchiveNodes(data: JsonObject): List<ArchiveNode> {
            val list = data["list"] as? JsonArray ?: return emptyList()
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
