package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineQuota
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.Pan115HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** 115 网盘离线下载后端（支持磁力 / HTTP / ED2K / 指定保存目录 `wp_path_id`）。 */
class Pan115OfflineBackend(
    private val http: Pan115HttpClient,
    private val userIdProvider: () -> String,
) : CloudOfflineBackend {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun listAll() = listTasks(1000)

    internal suspend fun centerPage(page: Int) = read115CenterPage(page) { params ->
        fetchPage(params, useGet = false)
    }

    private suspend fun fetchPage(params: Map<String, String>, useGet: Boolean, onFallback: () -> Unit = {}): JsonObject {
        suspend fun get() = http.getJson(Pan115Config.API_OFFLINE_WEB_LIST, query = params)
        return if (useGet) get() else load115Page(
            primary = { http.postForm(Pan115Config.API_OFFLINE_LIST, form = params.toList()) },
            alternate = { onFallback(); get() },
        )
    }

    internal suspend fun listTasks(maxPages: Int = 1): List<OfflineTask> {
        var useGet = false
        return read115Tasks(maxPages) { page ->
            if (page > 1) delay(250)
            fetchPage(mapOf("page" to page.toString(), "page_size" to "100"), useGet) { useGet = true }
        }
    }

    internal suspend fun quota(): OfflineQuota? = read115Quota(http.getJson(Pan115Config.API_OFFLINE_QUOTA))

    override suspend fun resolve(url: String): OfflineApi.Resolved {
        val clean = url.trim()
        require(clean.isNotEmpty()) { "请输入下载链接或磁力链接" }
        val lower = clean.lowercase()
        val valid = lower.startsWith("magnet:?") ||
            lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("ed2k://") ||
            lower.startsWith("ftp://")
        require(valid) { "仅支持 magnet、http(s)、ed2k 或 ftp 链接" }
        val display = if (lower.startsWith("magnet:?")) {
            val dn = Regex("[?&]dn=([^&]+)").find(clean)?.groupValues?.getOrNull(1)
            dn?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }.orEmpty()
                .ifBlank { clean.take(64) }
        } else {
            clean.substringAfterLast('/').substringBefore('?').ifBlank { clean.take(64) }
        }
        return OfflineApi.Resolved(
            resourceId = clean,
            name = display,
            size = 0L,
            fileIds = listOf("0"),
        )
    }

    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray): OfflineApi.Resolved {
        throw ApiException("115网盘暂不支持直接上传种子文件，请使用磁力链接")
    }

    override suspend fun submit(resourceId: String, fileIds: List<String>) {
        submitToFolder(resourceId, fileIds, "0")
    }

    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) {
        val uid = resolveUserId()
        val saveDir = Pan115Mappers.normalizeParentId(targetParentId)
        val encryptedResult = runCatching { submitEncrypted(resourceId, saveDir, uid) }
        if (encryptedResult.isSuccess) return
        encryptedResult.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        // 兼容回退：部分账号或风控窗口下 lixianssp 返回异常时走 web/lixian 签名通道。
        val space = http.getJson(
            url = Pan115Config.API_OFFLINE_SPACE,
            query = mapOf("_" to System.currentTimeMillis().toString()),
            checkState = false,
        )
        val sign = JsonDeep.findString(space, listOf("sign")).orEmpty()
        val time = JsonDeep.findString(space, listOf("time")).orEmpty()
        if (sign.isBlank() || time.isBlank()) {
            throw encryptedResult.exceptionOrNull() ?: ApiException("获取 115 离线签名失败")
        }
        http.postForm(
            url = Pan115Config.API_OFFLINE_ADD_WEB,
            form = listOf(
                "url" to resourceId,
                "uid" to uid,
                "sign" to sign,
                "time" to time,
                "wp_path_id" to saveDir,
            ),
        )
    }

    private suspend fun submitEncrypted(uri: String, saveDir: String, uid: String) {
        val key = Pan115Crypto.generateKey()
        val params = buildJsonObject {
            put("ac", "add_task_urls")
            put("wp_path_id", saveDir)
            put("app_ver", Pan115Config.OFFLINE_APP_VER)
            put("uid", uid)
            put("url[0]", uri)
        }.toString().toByteArray(Charsets.UTF_8)
        val encoded = Pan115Crypto.encode(params, key)
        val resp = http.postForm(
            url = Pan115Config.API_OFFLINE_ADD_URLS,
            query = mapOf("t" to (System.currentTimeMillis() / 1000L).toString()),
            form = listOf("data" to encoded),
        )
        val encData = (resp["data"] as? JsonPrimitive)?.contentOrNull ?: return
        val decoded = Pan115Crypto.decode(encData, key)
        val obj = runCatching { json.parseToJsonElement(decoded.toString(Charsets.UTF_8)) as? JsonObject }.getOrNull() ?: return
        val first = (obj["result"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
        val stateOk = (first["state"] as? JsonPrimitive)?.contentOrNull
        if (stateOk == "false" || stateOk == "0") {
            val code = Pan115Mappers.directInt(first, "errcode") ?: 0
            val msg = Pan115Mappers.directString(first, "error_msg").orEmpty()
            throw ApiException(Pan115HttpClient.mapError(code, msg))
        }
    }

    override suspend fun abort(ids: List<String>) {
        remove(ids)
    }

    override suspend fun retry(ids: List<String>) {
        throw ApiException("115网盘暂不支持在此重试离线任务，请重新添加")
    }

    override suspend fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        val result = http.postForm(url = Pan115Config.API_OFFLINE_DEL, form = remove115RecordsForm(ids))
        if (!pan115Flag(result, "state")) throw ApiException("115 未确认删除结果，请刷新云下载记录")
    }

    override suspend fun removeByStatus(statuses: List<Int>) {
        if (statuses.isEmpty()) return
        listAll().filter { it.status in statuses }.map { it.id }.chunked(50).forEach { remove(it) }
    }

    override fun clearPendingSubmit(resourceId: String): Boolean = false

    private suspend fun resolveUserId(): String {
        val cached = userIdProvider().trim()
        if (cached.isNotBlank()) return cached
        val nav = http.getJson(Pan115Config.API_USER_NAV)
        return JsonDeep.findString(nav, listOf("user_id", "uid"))
            ?.takeIf { it.isNotBlank() }
            ?: throw ApiException("未获取到 115 用户 ID，请重新登录")
    }
}
