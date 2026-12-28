package com.cloud123.app.data.quark

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.SaveResultPending
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.QuarkHttpClient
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** 夸克网盘他人分享解析与转存后端（`sharepage/token` → `sharepage/detail` → `sharepage/save` → `/task`）。 */
class QuarkSharedLinkBackend(
    private val http: QuarkHttpClient,
) : CloudSharedLinkBackend {

    private data class ShareContext(
        val pwdId: String,
        val pwd: String,
        val stoken: String,
        val title: String,
        val sharerName: String,
        val sharerAvatar: String,
        val hasPwd: Boolean,
        val expired: Boolean,
    )

    private data class FileTokenEntry(
        val shareFidToken: String,
        val pdirFid: String,
    )

    private val shareContexts = ConcurrentHashMap<String, ShareContext>()
    private val fileTokens = ConcurrentHashMap<String, FileTokenEntry>()
    private val pendingSaves = ConcurrentHashMap<String, Boolean>()
    private val taskOwners = ConcurrentHashMap<String, Pair<String, String>>()

    fun clearSession() {
        shareContexts.clear()
        fileTokens.clear()
        pendingSaves.clear()
        taskOwners.clear()
    }

    private fun pendingKey(shareKey: String, account: String): String =
        "${account.trim()}|${shareKey.trim()}"

    private fun cacheKey(ref: SharedLinkRef): String =
        "${ref.shareKey.trim()}|${ref.sharePwd.trim()}"

    private fun fileTokenKey(pwdId: String, fid: String): String = "${pwdId.trim()}|${fid.trim()}"

    private fun capContexts() {
        if (shareContexts.size >= MAX_CONTEXTS) {
            shareContexts.keys.take(shareContexts.size - MAX_CONTEXTS + 1).forEach { shareContexts.remove(it) }
        }
    }

    private fun capFileTokens() {
        if (fileTokens.size >= MAX_FILE_TOKENS) {
            fileTokens.keys.take(fileTokens.size - MAX_FILE_TOKENS + 1).forEach { fileTokens.remove(it) }
        }
    }

    override fun isSavePending(shareKey: String, account: String): Boolean =
        pendingSaves[pendingKey(shareKey, account)] == true

    override fun clearSavePending(shareKey: String, account: String): Boolean =
        pendingSaves.remove(pendingKey(shareKey, account)) != null

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo {
        val ctx = resolveContext(ref, forceRefresh = true)
        return SharedLinkInfo(
            shareName = ctx.title.ifBlank { "夸克网盘分享" },
            sharerName = ctx.sharerName,
            sharerAvatar = ctx.sharerAvatar,
            hasPwd = ctx.hasPwd && ctx.stoken.isBlank(),
            expired = ctx.expired,
            expiration = if (ctx.expired) "已失效" else "",
        )
    }

    override suspend fun list(
        ref: SharedLinkRef,
        parentFileId: String,
        page: Int,
        limit: Int,
    ): SharedLinkPage {
        val ctx = resolveContext(ref, forceRefresh = false)
        if (ctx.expired) throw ApiException("夸克分享已失效或已取消")
        if (ctx.stoken.isBlank()) throw ApiException("需要输入提取码后才能查看夸克分享内容")
        val pdirFid = QuarkMappers.normalizeDirId(parentFileId)
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val resp = http.getJson(
            url = QuarkConfig.API_SHARE_DETAIL,
            query = mapOf(
                "pwd_id" to ctx.pwdId,
                "stoken" to ctx.stoken,
                "pdir_fid" to pdirFid,
                "_page" to safePage.toString(),
                "_size" to safeLimit.toString(),
                "_fetch_banner" to "0",
                "_fetch_share" to "0",
                "_fetch_total" to "1",
                "_sort" to "file_type:asc,file_name:asc",
            ),
            referer = QuarkConfig.sharePageUrl(ctx.pwdId),
        )
        val data = resp["data"] as? JsonObject
        val rows = (data?.get("list") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val files = rows.mapNotNull { row ->
            val (file, shareFidToken) = QuarkMappers.toSharedLinkFile(row) ?: return@mapNotNull null
            if (shareFidToken.isNotBlank()) {
                capFileTokens()
                fileTokens[fileTokenKey(ctx.pwdId, file.id)] = FileTokenEntry(
                    shareFidToken = shareFidToken,
                    pdirFid = pdirFid,
                )
            }
            file
        }
        val total = ((resp["metadata"] as? JsonObject)?.get("_total") as? JsonPrimitive)?.longOrNull
        val hasMore = if (total != null && total >= 0L) {
            safePage.toLong() * safeLimit.toLong() < total
        } else {
            rows.size >= safeLimit
        }
        return SharedLinkPage(files = files, nextPage = if (hasMore) safePage + 1 else 0)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val all = mutableListOf<SharedLinkFile>()
        var page = 1
        repeat(50) {
            currentCoroutineContext().ensureActive()
            val res = list(ref, parentFileId, page, limit = 100)
            all += res.files
            if (res.nextPage <= 0) return all
            page = res.nextPage
        }
        return all
    }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val kw = keyword.trim().lowercase()
        val root = listAll(ref, "0")
        return if (kw.isEmpty()) root else root.filter { it.name.lowercase().contains(kw) }
    }

    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> =
        items.distinctBy { it.id }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        require(items.isNotEmpty()) { "请至少选择一个要转存的项目" }
        val ctx = resolveContext(ref, forceRefresh = false)
        if (ctx.stoken.isBlank()) throw ApiException("未能获取夸克分享 stoken，请重新打开分享或填写提取码")
        val missingTokens = items.any { fileTokens[fileTokenKey(ctx.pwdId, it.id)] == null }
        if (missingTokens) {
            try {
                listAll(ref, "0")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
            }
        }
        val toPdirFid = QuarkMappers.normalizeDirId(targetParentId)
        val fidList = mutableListOf<String>()
        val fidTokenList = mutableListOf<String>()
        val parentIds = linkedSetOf<String>()
        items.distinctBy { it.id }.forEach { item ->
            val entry = fileTokens[fileTokenKey(ctx.pwdId, item.id)]
                ?: throw ApiException("缺少「${item.name}」的转存令牌，请刷新该分享目录后重试")
            fidList += item.id
            fidTokenList += entry.shareFidToken
            parentIds += entry.pdirFid
        }
        val pdirFid = parentIds.singleOrNull() ?: "0"
        val body = buildJsonObject {
            put("fid_list", buildJsonArray { fidList.forEach { add(it) } })
            put("fid_token_list", buildJsonArray { fidTokenList.forEach { add(it) } })
            put("to_pdir_fid", toPdirFid)
            put("pwd_id", ctx.pwdId)
            put("stoken", ctx.stoken)
            put("pdir_fid", pdirFid)
            put("scene", "link")
        }
        val resp = http.postJson(
            url = QuarkConfig.API_SHARE_SAVE,
            body = body,
            referer = QuarkConfig.sharePageUrl(ctx.pwdId),
        )
        val data = resp["data"] as? JsonObject ?: JsonObject(emptyMap())
        val taskId = JsonDeep.findString(data, listOf("task_id")).orEmpty()
        if (taskId.isNotBlank()) {
            pendingSaves[pendingKey(ref.shareKey, account)] = true
            if (taskOwners.size >= MAX_TASK_OWNERS) {
                taskOwners.keys.take(taskOwners.size - MAX_TASK_OWNERS + 1).forEach { taskOwners.remove(it) }
            }
            taskOwners[taskId] = ref.shareKey to account
        }
        return taskId
    }

    override suspend fun awaitSave(taskId: String) {
        if (taskId.isBlank()) return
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
                taskOwners.remove(taskId)?.let { (shareKey, account) ->
                    pendingSaves.remove(pendingKey(shareKey, account))
                }
                return
            }
            if (status == TASK_STATUS_FAILED) {
                taskOwners.remove(taskId)?.let { (shareKey, account) ->
                    pendingSaves.remove(pendingKey(shareKey, account))
                }
                val msg = JsonDeep.findString(data, listOf("message")).orEmpty()
                throw ApiException(msg.ifBlank { "夸克转存任务失败" })
            }
            delay(TASK_POLL_INTERVAL_MS)
        }
        throw SaveResultPending(taskId)
    }

    private suspend fun resolveContext(ref: SharedLinkRef, forceRefresh: Boolean): ShareContext {
        val key = cacheKey(ref)
        if (!forceRefresh) {
            shareContexts[key]?.let { cached ->
                if (cached.stoken.isNotBlank() || cached.expired || cached.hasPwd) return cached
            }
        }
        val pwdId = ref.shareKey.trim()
        val passcode = ref.sharePwd.trim()
        val body = buildJsonObject {
            put("pwd_id", pwdId)
            put("passcode", passcode)
        }
        val usedCookie = http.currentCookieHeader()
        val resp = http.postJson(
            url = QuarkConfig.API_SHARE_TOKEN,
            body = body,
            referer = QuarkConfig.sharePageUrl(pwdId),
            checkCode = false,
        )
        val code = (resp["code"] as? JsonPrimitive)?.intOrNull ?: 0
        val status = (resp["status"] as? JsonPrimitive)?.intOrNull ?: 200
        val message = (resp["message"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (status == 401 || code == 31001 || code == 31002) {
            http.notifySessionExpired(usedCookie)
            throw AuthExpiredException(message.ifBlank { "夸克网盘登录已过期，请重新登录" })
        }
        val expired = code in EXPIRED_CODES ||
            message.contains("失效") ||
            message.contains("取消") ||
            message.contains("不存在")
        val needsPwd = code in PWD_REQUIRED_CODES ||
            (passcode.isBlank() && (message.contains("提取码") || message.contains("密码")))
        if (needsPwd && passcode.isNotBlank()) {
            throw ApiException(message.ifBlank { "提取码错误，请核对后重试" }, if (code != 0) code else status)
        }
        if (!expired && !needsPwd && (status >= 400 || (code != 0 && code != 200))) {
            throw ApiException(message.ifBlank { "解析夸克分享失败（status=$status, code=$code）" }, if (code != 0) code else status)
        }
        val data = resp["data"] as? JsonObject
        val stoken = if (!expired && !needsPwd && data != null) {
            JsonDeep.findString(data, listOf("stoken")).orEmpty()
        } else {
            ""
        }
        if (!expired && !needsPwd && stoken.isBlank()) {
            throw ApiException(message.ifBlank { "未能获取夸克分享令牌，请重试" })
        }
        val title = data?.let { QuarkMappers.str(it, "title") }.orEmpty()
        val author = data?.get("author") as? JsonObject
        val sharerName = author?.let { QuarkMappers.str(it, "nick_name", "nickname", "name") }.orEmpty()
        val sharerAvatar = author?.let { QuarkMappers.str(it, "avatar_url", "avatar") }.orEmpty()
        val ctx = ShareContext(
            pwdId = pwdId,
            pwd = passcode,
            stoken = stoken,
            title = title,
            sharerName = sharerName,
            sharerAvatar = sharerAvatar,
            hasPwd = needsPwd,
            expired = expired,
        )
        capContexts()
        shareContexts[key] = ctx
        return ctx
    }

    internal companion object {
        private const val MAX_CONTEXTS = 64
        private const val MAX_FILE_TOKENS = 2_000
        private const val MAX_TASK_OWNERS = 128
        private const val MAX_TASK_POLLS = 20
        private const val TASK_POLL_INTERVAL_MS = 500L
        private const val TASK_STATUS_DONE = 2
        private const val TASK_STATUS_FAILED = 3
        private val EXPIRED_CODES = setOf(41006, 41007, 41008, 41010, 41011)
        private val PWD_REQUIRED_CODES = setOf(41004, 41005)
    }
}
