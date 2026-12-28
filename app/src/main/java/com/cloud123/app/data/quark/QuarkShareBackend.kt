package com.cloud123.app.data.quark

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.SharePage
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.data.SharesFetchResult
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.QuarkHttpClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 夸克网盘我的分享后端（`share/mypage/detail`、`share`、`share/password`、`share/delete`）。 */
class QuarkShareBackend(
    private val http: QuarkHttpClient,
) : CloudShareBackend {

    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage {
        val page = cursor.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val safeLimit = limit.coerceIn(1, 100)
        val resp = http.getJson(
            url = QuarkConfig.API_SHARE_MY_LIST,
            query = mapOf(
                "_page" to page.toString(),
                "_size" to safeLimit.toString(),
                "_order_field" to "created_at",
                "_order_type" to "desc",
                "_fetch_total" to "1",
            ),
        )
        val data = resp["data"] as? JsonObject
        val rows = (data?.get("list") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val kw = keyword.trim().lowercase()
        val records = rows.mapNotNull(QuarkMappers::toShareRecord)
            .let { list ->
                if (kw.isEmpty()) list
                else list.filter { it.shareName.lowercase().contains(kw) || it.shareKey.lowercase().contains(kw) }
            }
        val total = ((resp["metadata"] as? JsonObject)?.get("_total") as? JsonPrimitive)?.longOrNull
        val hasMore = if (total != null && total >= 0L) {
            page.toLong() * safeLimit.toLong() < total
        } else {
            rows.size >= safeLimit
        }
        return SharePage(
            records = records,
            nextCursor = if (hasMore) (page + 1).toString() else "",
            hasMore = hasMore,
        )
    }

    override suspend fun cancel(shareId: String) {
        val cleanId = shareId.trim()
        require(cleanId.isNotEmpty()) { "分享 ID 无效" }
        val body = buildJsonObject {
            put("share_ids", buildJsonArray { add(cleanId) })
        }
        http.postJson(QuarkConfig.API_SHARE_DELETE, body)
    }

    override suspend fun create(name: String, fileIds: List<String>, password: String): String =
        createWithExpiry(name, fileIds, password, expirationDays = -1)

    private suspend fun createWithExpiry(
        name: String,
        fileIds: List<String>,
        password: String,
        expirationDays: Int,
    ): String {
        val cleanIds = fileIds.map(String::trim).filter(String::isNotEmpty)
        require(cleanIds.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        val cleanPwd = password.trim().filter(Char::isLetterOrDigit)
        val urlType = if (cleanPwd.isNotEmpty()) 2 else 1
        val expiredType = mapExpirationDays(expirationDays)
        val body = buildJsonObject {
            put("fid_list", buildJsonArray { cleanIds.forEach { add(it) } })
            put("title", name.trim().ifBlank { "夸克分享" })
            put("url_type", urlType)
            put("expired_type", expiredType)
            if (cleanPwd.isNotEmpty()) put("passcode", cleanPwd)
        }
        val resp = http.postJson(QuarkConfig.API_SHARE_CREATE, body)
        val data = resp["data"] as? JsonObject ?: JsonObject(emptyMap())
        val directUrl = JsonDeep.findString(data, listOf("share_url")).orEmpty()
        if (directUrl.startsWith("http://") || directUrl.startsWith("https://")) {
            return appendPwdIfNeeded(directUrl, cleanPwd)
        }
        val taskId = JsonDeep.findString(data, listOf("task_id")).orEmpty()
        val shareId = if (taskId.isNotBlank()) {
            pollShareTaskId(taskId)
        } else {
            JsonDeep.findString(data, listOf("share_id")).orEmpty()
        }
        if (shareId.isBlank()) throw ApiException("夸克网盘创建分享未返回 share_id")
        val pwdResp = http.postJson(
            url = QuarkConfig.API_SHARE_PASSWORD,
            body = buildJsonObject { put("share_id", shareId) },
        )
        val pwdData = pwdResp["data"] as? JsonObject ?: pwdResp
        val shareUrl = JsonDeep.findString(pwdData, listOf("share_url")).orEmpty()
            .ifBlank {
                val pwdId = JsonDeep.findString(pwdData, listOf("pwd_id")).orEmpty()
                if (pwdId.isNotBlank()) QuarkConfig.sharePageUrl(pwdId) else ""
            }
        if (shareUrl.isBlank()) throw ApiException("夸克网盘未返回分享链接")
        val finalPwd = JsonDeep.findString(pwdData, listOf("passcode")).orEmpty().ifBlank { cleanPwd }
        return appendPwdIfNeeded(shareUrl, finalPwd)
    }

    private suspend fun pollShareTaskId(taskId: String): String {
        repeat(MAX_TASK_POLLS) { idx ->
            currentCoroutineContext().ensureActive()
            val resp = http.getJson(
                url = QuarkConfig.API_TASK,
                query = mapOf(
                    "task_id" to taskId,
                    "retry_index" to idx.toString(),
                ),
            )
            val data = resp["data"] as? JsonObject ?: JsonObject(emptyMap())
            val status = (data["status"] as? JsonPrimitive)?.intOrNull ?: 0
            if (status == TASK_STATUS_DONE) {
                val shareId = JsonDeep.findString(data, listOf("share_id")).orEmpty()
                if (shareId.isNotBlank()) return shareId
                throw ApiException("夸克分享任务完成但未返回 share_id")
            }
            if (status == TASK_STATUS_FAILED) {
                val msg = JsonDeep.findString(data, listOf("message")).orEmpty()
                throw ApiException(msg.ifBlank { "夸克创建分享任务失败" })
            }
            delay(TASK_POLL_INTERVAL_MS)
        }
        throw ApiException("夸克创建分享任务超时，请稍后在我的分享中刷新查看")
    }

    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> = createSharesForFilesWithExpiry(files, -1, onProgress, onResult)

    override suspend fun createSharesForFilesWithExpiry(
        files: List<PanFile>,
        expirationDays: Int,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        val results = mutableListOf<ShareResultItem>()
        files.forEachIndexed { idx, file ->
            val url = createWithExpiry(file.name, listOf(file.id), "", expirationDays)
            val pwd = if (url.contains("pwd=")) url.substringAfter("pwd=").substringBefore('&') else ""
            val copyText = if (pwd.isNotBlank()) {
                "${file.name}\n链接：$url\n提取码：$pwd"
            } else {
                "${file.name}\n链接：$url"
            }
            val item = ShareResultItem(
                name = file.name,
                url = url,
                copyText = copyText,
                reused = false,
                fileId = file.id,
            )
            results += item
            onResult?.invoke(item)
            onProgress?.invoke(idx + 1, files.size)
        }
        return results
    }

    override suspend fun listAll(keyword: String): SharesFetchResult {
        val all = mutableListOf<ShareRecord>()
        var cursor = "1"
        var complete = true
        repeat(50) {
            try {
                val page = list(cursor = cursor, keyword = keyword, limit = 100)
                all += page.records
                if (!page.hasMore || page.nextCursor.isBlank()) return SharesFetchResult(all, complete)
                cursor = page.nextCursor
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                complete = false
                return SharesFetchResult(all, complete)
            }
        }
        return SharesFetchResult(all, complete)
    }

    internal companion object {
        private const val MAX_TASK_POLLS = 15
        private const val TASK_POLL_INTERVAL_MS = 500L
        private const val TASK_STATUS_DONE = 2
        private const val TASK_STATUS_FAILED = 3

        internal fun mapExpirationDays(days: Int): Int = when (days) {
            1 -> 2
            7 -> 3
            30 -> 4
            else -> 1 // 永久有效
        }

        internal fun appendPwdIfNeeded(url: String, pwd: String): String =
            if (pwd.isNotBlank() && !url.contains("pwd=", ignoreCase = true)) {
                val sep = if (url.contains('?')) '&' else '?'
                "$url${sep}pwd=$pwd"
            } else {
                url
            }
    }
}
