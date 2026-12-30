package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal class ShareQueryTimeout : SocketTimeoutException("查询超时，请刷新后重试")

/** 一次查询的所有分页、重试共用时限。页面退出或切换账号的取消仍向上传递。 */
internal suspend fun <T : Any> sharedQuery(timeoutMs: Long = 30_000, block: suspend () -> T): T =
    withTimeoutOrNull(timeoutMs) { block() } ?: throw ShareQueryTimeout()

private fun JsonObject.field(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}

private fun JsonObject.taskId(): String? =
    field("taskID", "taskId", "task_id", "TaskID", "TaskId")
        ?.takeUnless { it.length > 512 || it in setOf("0", "-1", "null", "true", "false") }

/** 保留任务号原文，包括超出 JS 整数精度的数字。空串只代表同步完成。 */
internal fun sharedSaveTaskId(data: JsonObject): String {
    if (data.field("mode", "Mode") == "4") return ""
    return data.taskId() ?: throw SaveResultPending("未知", ApiException("未返回转存任务号"))
}

private enum class SaveState { RUNNING, COMPLETE, FAILED, UNKNOWN }

private fun saveState(task: JsonObject, id: String): SaveState {
    if (task.field("taskID", "taskId", "task_id", "TaskID", "TaskId")?.let { it != id } == true) {
        return SaveState.UNKNOWN
    }
    val error = task.field("errorCode", "error_code", "ErrorCode")
    if (error != null) {
        val code = error.toLongOrNull() ?: return SaveState.UNKNOWN
        if (code != 0L) return SaveState.FAILED
    }
    val status = task.field("status", "Status", "taskStatus", "task_status", "state")?.lowercase()
    val reason = task.field("reason", "Reason")
    return when {
        status in setOf("6", "failed", "error", "cancelled") -> SaveState.FAILED
        status in setOf("0", "1", "pending", "running") -> SaveState.RUNNING
        reason != null && status in setOf("2", "3", "4") -> SaveState.FAILED
        task.field("finished", "Finished")?.lowercase() in setOf("0", "false") -> SaveState.RUNNING
        status in setOf("2", "4", "success", "done", "completed") -> SaveState.COMPLETE
        status == null && task.boolAny("finished", "Finished") && reason == null -> SaveState.COMPLETE
        else -> SaveState.UNKNOWN
    }
}

/** 限制整个查询时间（含网络重试），超时只保留待核对状态，绝不重发转存。 */
internal suspend fun pollSharedSave(
    taskId: String,
    timeoutMs: Long = 30_000,
    intervalMs: Long = 1_000,
    get: suspend (String, Map<String, String>) -> JsonObject?,
) {
    if (taskId.isEmpty()) return
    val complete = withTimeoutOrNull(timeoutMs) {
        repeat(30) { attempt ->
            if (attempt > 0) delay(intervalMs)
            val task = try {
                get("/restful/goapi/v1/file/copy/save/get", mapOf("taskID" to taskId))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                throw SaveResultPending(taskId, error)
            } ?: throw SaveResultPending(taskId)
            when (saveState(task, taskId)) {
                SaveState.RUNNING -> Unit
                SaveState.COMPLETE -> return@withTimeoutOrNull true
                SaveState.FAILED -> throw ApiException(task.field("reason", "Reason", "message").orEmpty().ifBlank { "转存失败" })
                SaveState.UNKNOWN -> throw SaveResultPending(taskId)
            }
        }
        false
    }
    if (complete != true) throw SaveResultPending(taskId, ShareQueryTimeout())
}
