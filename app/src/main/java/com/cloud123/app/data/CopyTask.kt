package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** 已受理或可能已受理的复制不自动重交；保留任务ID供核对。 */
class CopyResultPending(val taskId: String = "", cause: Throwable? = null) : Exception(
    "复制结果尚未确认${if (taskId.isBlank()) "" else "（任务 $taskId）"}，请先刷新目标目录核对，避免重复复制", cause,
)

internal object CopyTask {
    interface Gateway {
        suspend fun submit(body: JsonObject): JsonObject?
        suspend fun status(id: String): JsonObject?
    }
    private fun integer(row: JsonObject, vararg keys: String): Long? {
        val value = keys.firstNotNullOfOrNull { row[it] } as? JsonPrimitive ?: return null
        return value.longOrNull
    }
    suspend fun run(body: JsonObject, api: Gateway, pause: suspend (Long) -> Unit = { delay(it) }) {
        currentCoroutineContext().ensureActive()
        val data = try { api.submit(body) }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: AuthExpiredException) { throw error }
        catch (error: ApiException) {
            if (error.code == 0 || error.code == 408 || error.code >= 500) throw CopyResultPending(cause = error)
            throw error
        } catch (error: Exception) { throw CopyResultPending(cause = error) }
        currentCoroutineContext().ensureActive()
        if (data == null) throw CopyResultPending()
        if (integer(data, "mode", "Mode") == 2L) return
        val id = (data["taskId"] ?: data["TaskId"] ?: data["taskID"]) as? JsonPrimitive
        val taskId = id?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" && it != "true" && it != "false" && it.length <= 512 }
            ?: throw CopyResultPending()
        repeat(30) {
            pause(500)
            currentCoroutineContext().ensureActive()
            val status = try { api.status(taskId) }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: AuthExpiredException) { throw error }
            catch (error: Exception) { throw CopyResultPending(taskId, error) }
                ?: throw CopyResultPending(taskId)
            when (integer(status, "status", "Status")) {
                2L -> return
                0L, 1L -> Unit
                null -> throw CopyResultPending(taskId)
                else -> throw ApiException(status.stringAny("reason", "Reason").ifBlank { "复制任务失败，请核对是否已有部分文件复制成功" })
            }
        }
        throw CopyResultPending(taskId)
    }
}
