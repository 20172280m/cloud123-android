package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.Http
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder

/** 他人分享引用：shareKey 原样透传，提取码可空。 */
data class SharedLinkRef(val shareKey: String, val sharePwd: String)

internal fun sharedSavePendingKey(shareKey: String): String {
    require(shareKey.isNotBlank() && shareKey.length <= 1024) { "分享标识无效" }
    return java.security.MessageDigest.getInstance("SHA-256")
        .digest("cloud123-shared-save:$shareKey".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

/** 分享内的文件行，只保留浏览/勾选/转存消费的字段。 */
data class SharedLinkFile(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val etag: String,
)

data class SharedLinkPage(val files: List<SharedLinkFile>, val nextPage: Int)

internal const val MAX_SHARED_SAVE_ITEMS = 10_000

internal fun sharedSaveRequestOutcomeUnknown(error: ApiException): Boolean =
    error.code == 0 || error.code == 408 || error.code in 500..599

internal fun sharedSaveSelectionFits(currentCount: Int, additionalCount: Int): Boolean =
    currentCount >= 0 && additionalCount >= 0 &&
        currentCount.toLong() + additionalCount.toLong() <= MAX_SHARED_SAVE_ITEMS

/** 分享信息：分享人、到期状态与是否需要提取码。 */
data class SharedLinkInfo(
    val shareName: String,
    val sharerName: String,
    val sharerAvatar: String,
    val hasPwd: Boolean,
    val expired: Boolean,
    val expiration: String,
)

/** Parse a share page strictly; malformed rows must not disappear as a successful empty page. */
internal fun parseSharedLinkPage(data: JsonObject, page: Int, limit: Int = 100): SharedLinkPage {
    require(page in 1..1000) { "分享分页参数无效" }
    val rows = sharePageRows(data, limit, "分享内容")
    val files = rows.map { element ->
        val item = element as? JsonObject ?: throw ApiException("分享内容包含无效条目，不能认为读取完成")
        val id = item.stringAny("FileId", "fileId")
        require(id.toLongOrNull()?.let { it > 0 } == true) { "分享文件 ID 无效" }
        val name = item.stringAny("FileName", "fileName").orEmpty()
        require(name.isNotBlank()) { "分享文件名称缺失，不能认为读取完成" }
        val type = item.longAny("Type", "type")
        require(type == 0L || type == 1L) { "分享文件类型无效，不能认为读取完成" }
        val size = item.longAny("Size", "size")
        require(size >= 0) { "分享文件大小无效，不能认为读取完成" }
        SharedLinkFile(
            id = id,
            name = name,
            isFolder = type == 1L,
            size = size,
            etag = item.stringAny("Etag", "etag").orEmpty(),
        )
    }
    val next = data.stringAny("Next", "next")
    val hasMore = sharePageHasMore(next, files.size, limit)
    return SharedLinkPage(files, if (hasMore) page + 1 else 0)
}

/**
 * 他人分享域：目录浏览 GET /share/get、转存 POST copy/save 与任务轮询。
 * 参数大小写与鸿蒙 SharedLinkRepository / ShareApi 完全一致。
 */
class SharedLinkApi(private val client: OpenApiClient) : CloudSharedLinkBackend {
    private fun pendingSavePrefs(account: String = com.cloud123.app.core.AccountStorage.namespace) =
        com.cloud123.app.core.AccountStorage.preferences(
            com.cloud123.app.AppGraph.appContext, "cloud123_shared_save_pending", account,
        )

    private fun pendingSaveKeys(account: String = com.cloud123.app.core.AccountStorage.namespace): MutableSet<String> {
        return pendingSavePrefs(account).getStringSet("keys", emptySet()).orEmpty().toMutableSet().apply {
            addAll(memorySavePending.filter { it.first == account }.map { it.second })
        }
    }

    private fun persistPendingSaveKeys(
        keys: Set<String>, account: String = com.cloud123.app.core.AccountStorage.namespace,
    ) {
        require(keys.size <= 10_000) { "待核对分享数量超过上限" }
        val editor = pendingSavePrefs(account).edit()
        if (keys.isEmpty()) editor.remove("keys") else editor.putStringSet("keys", keys.toSet())
        check(editor.commit()) { "转存核对状态保存失败；为避免重复操作，当前分享仍受保护" }
    }

    override fun isSavePending(
        shareKey: String, account: String,
    ): Boolean {
        val key = sharedSavePendingKey(shareKey)
        return synchronized(SAVE_PENDING_LOCK) {
            try { key in pendingSaveKeys(account) }
            catch (_: Exception) {
                memorySavePending.add(account to key)
                true
            }
        }
    }

    /** Only call after the user has checked the destination for an uncertain previous save. */
    override fun clearSavePending(
        shareKey: String, account: String,
    ): Boolean {
        val key = sharedSavePendingKey(shareKey)
        return synchronized(SAVE_PENDING_LOCK) {
            val pending = pendingSaveKeys(account)
            if (key !in pending) return@synchronized false
            persistPendingSaveKeys(pending - key, account)
            memorySavePending.remove(account to key)
            true
        }
    }

    private fun reserveSavePending(shareKey: String, account: String) {
        val key = sharedSavePendingKey(shareKey)
        synchronized(SAVE_PENDING_LOCK) {
            val pending = try { pendingSaveKeys(account) }
            catch (error: Exception) {
                memorySavePending.add(account to key)
                throw SaveResultPending("未知", error)
            }
            if (key in pending) throw SaveResultPending("未知", ApiException("上次转存结果尚未核对"))
            try {
                persistPendingSaveKeys(pending + key, account)
            } catch (error: Exception) {
                memorySavePending.add(account to key)
                throw SaveResultPending("未知", error)
            }
            memorySavePending.add(account to key)
        }
    }

    private fun releaseDefiniteSaveFailure(shareKey: String, account: String) {
        try { clearSavePending(shareKey, account) }
        catch (error: Exception) { throw SaveResultPending("未知", error) }
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo {
        val data = client.get("/share/info", mapOf("shareKey" to ref.shareKey))
            ?: throw ApiException("分享不存在或已失效")
        return SharedLinkInfo(
            shareName = data.stringAny("ShareName", "shareName"),
            sharerName = data.stringAny("UserNickName", "userNickName"),
            sharerAvatar = data.stringAny("HeadImage", "headImage"),
            hasPwd = data.boolAny("HasPwd", "hasPwd"),
            expired = data.boolAny("Expired", "expired"),
            expiration = data.stringAny("Expiration", "expiration"),
        )
    }

    suspend fun listPage(ref: SharedLinkRef, parentFileId: Long, page: Int): SharedLinkPage {
        val query = linkedMapOf(
            "limit" to "100",
            "next" to "0",
            "orderBy" to "file_name",
            "orderDirection" to "asc",
            "ParentFileId" to parentFileId.toString(),
            "Page" to page.toString(),
            "event" to "homeListFile",
            "operateType" to if (parentFileId > 0 && page == 1) "4" else "1",
            "shareKey" to ref.shareKey,
        )
        if (ref.sharePwd.isNotEmpty()) query["SharePwd"] = ref.sharePwd
        val data = client.get("/share/get", query) ?: throw ApiException("分享内容未返回数据")
        return parseSharedLinkPage(data, page, limit = 100)
    }

    override suspend fun list(
        ref: SharedLinkRef,
        parentFileId: String,
        page: Int,
        limit: Int,
    ): SharedLinkPage = listPage(ref, parentFileId.toLongOrNull() ?: 0L, page)

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> =
        listAll(ref, parentFileId.toLongOrNull() ?: 0L)

    /** 目录完整读取后再显示，分页循环/重复 ID 不伪装成完整目录。 */
    suspend fun listAll(ref: SharedLinkRef, parentFileId: Long): List<SharedLinkFile> =
        collectPages { page -> listPage(ref, parentFileId, page) }

    companion object {
        private val SAVE_PENDING_LOCK = Any()
        private val memorySavePending = mutableSetOf<Pair<String, String>>()

        internal suspend fun collectPages(fetch: suspend (Int) -> SharedLinkPage): List<SharedLinkFile> {
            val output = mutableListOf<SharedLinkFile>()
            val pages = mutableSetOf<Int>()
            val ids = mutableSetOf<String>()
            var page = 1
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                require(pages.size < 1000 && pages.add(page)) { "分享分页异常或超过上限" }
                val batch = fetch(page)
                for (file in batch.files) {
                    require(file.id.toLongOrNull()?.let { it > 0 } == true && ids.add(file.id)) { "分享目录含无效或重复文件，请刷新后重试" }
                    output += file
                    require(output.size <= 20_000) { "分享目录超过20000项，请缩小范围" }
                }
                if (batch.nextPage == 0) return output
                require(batch.files.isNotEmpty() && batch.nextPage > 0) { "分享目录分页结果异常" }
                page = batch.nextPage
            }
        }
    }

    /** 分享内搜索：默认 GET search/link（Android 业务 profile），备份开关开时走网页口径；游标分页（Next=-1 结束）。 */
    suspend fun search(ref: SharedLinkRef, keyword: String, next: String): Pair<List<SharedLinkFile>, String> {
        if (AppConfig.USE_WEB_API_BACKUP) return searchWebBackup(ref, keyword, next)
        val params = linkedMapOf(
            "share_key" to ref.shareKey,
            "query" to keyword,
            "limit" to "100",
            "next" to next,
        )
        if (ref.sharePwd.isNotEmpty()) params["share_pwd"] = ref.sharePwd
        val data = client.get("/search/link", params) ?: throw ApiException("搜索失败，请稍后重试")
        val batch = data["InfoList"] as? JsonArray ?: JsonArray(emptyList())
        val files = batch.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.stringAny("FileId", "fileId")
            require(id.toLongOrNull()?.let { it > 0 } == true) { "分享文件 ID 无效" }
            val name = item.stringAny("FileName", "fileName").orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            SharedLinkFile(
                id = id,
                name = name,
                isFolder = item.longAny("Type", "type") == 1L,
                size = item.longAny("Size", "size"),
                etag = item.stringAny("Etag", "etag").orEmpty(),
            )
        }
        return files to data.stringAny("Next", "next").ifEmpty { "-1" }
    }

    /** 分享内搜索网页口径备份：GET app.share.123pan.cn/api/search/link，裸请求无 token/签名。 */
    private suspend fun searchWebBackup(ref: SharedLinkRef, keyword: String, next: String): Pair<List<SharedLinkFile>, String> =
        withContext(Dispatchers.IO) {
            val params = mutableListOf(
                "share_key=${URLEncoder.encode(ref.shareKey, "UTF-8")}",
                "query=${URLEncoder.encode(keyword, "UTF-8")}",
                "limit=100",
                "next=${URLEncoder.encode(next, "UTF-8")}",
            )
            if (ref.sharePwd.isNotEmpty()) params.add("share_pwd=${URLEncoder.encode(ref.sharePwd, "UTF-8")}")
            val request = Request.Builder()
                .url("https://app.share.123pan.cn/api/search/link?" + params.joinToString("&"))
                .header("platform", "web")
                .header("App-Version", "3")
                .build()
            val body = com.cloud123.app.core.CancellableHttp.use(Http.client.newCall(request)) { response, job ->
                if (!response.isSuccessful) throw ApiException("搜索失败，请稍后重试")
                response.body?.byteStream()?.use { input -> BoundedInput.read(input, 16L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8) }.orEmpty()
            }
            val payload = runCatching { Json.parseToJsonElement(body) as JsonObject }
                .getOrElse { throw ApiException("搜索失败，请稍后重试") }
            if (payload.stringAny("code").ifEmpty { "0" } != "0") {
                throw ApiException(payload.stringAny("message").ifEmpty { "搜索失败，请稍后重试" })
            }
            val data = payload["data"] as? JsonObject ?: throw ApiException("搜索失败，请稍后重试")
            val batch = data["InfoList"] as? JsonArray ?: JsonArray(emptyList())
            val files = batch.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val id = item.stringAny("FileId", "fileId")
                require(id.toLongOrNull()?.let { it > 0 } == true) { "分享文件 ID 无效" }
                val name = item.stringAny("FileName", "fileName").orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                SharedLinkFile(
                    id = id,
                    name = name,
                    isFolder = item.longAny("Type", "type") == 1L,
                    size = item.longAny("Size", "size"),
                    etag = item.stringAny("Etag", "etag").orEmpty(),
                )
            }
            files to data.stringAny("Next", "next").ifEmpty { "-1" }
        }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val all = mutableListOf<SharedLinkFile>()
        val cursors = mutableSetOf<String>()
        val ids = mutableSetOf<String>()
        var cursor = "-1"
        repeat(1000) {
            require(cursors.add(cursor)) { "分享搜索分页循环，请重试" }
            val (batch, next) = search(ref, keyword, cursor)
            for (file in batch) {
                require(ids.add(file.id)) { "分享搜索返回重复项目，请重试" }
                all += file
                require(all.size <= 20_000) { "搜索结果超过20000项，请缩小关键词范围" }
            }
            if (next.isBlank() || next == "-1") return all
            require(batch.isNotEmpty()) { "分享搜索分页为空但仍有下一页" }
            cursor = next
        }
        throw ApiException("分享搜索分页超过上限，请缩小关键词范围")
    }

    /**
     * 规整用户跨目录/搜索勾选：父目录被选中时，递归发现并剔除其已选子项，
     * 避免父目录和子文件在一次保存请求中重复提交。目录读取不完整时整个操作停止。
     */
    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> =
        normalizeSharedSelection(items) { folderId ->
            val id = folderId.toLongOrNull() ?: throw ApiException("分享文件夹 ID 无效")
            listAll(ref, id)
        }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        val targetId = targetParentId.toLongOrNull()
            ?: throw ApiException("目标目录 ID 无效")
        return save(ref, items, targetId, account)
    }

    /** 转存到我的云盘目录：返回 taskID，mode=4 表示同步完成无需轮询。 */
    suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetFolderId: Long,
        account: String = com.cloud123.app.core.AccountStorage.namespace,
    ): String {
        require(items.isNotEmpty()) { "请先选择要转存的内容" }
        require(items.size <= MAX_SHARED_SAVE_ITEMS) { "单次最多转存 $MAX_SHARED_SAVE_ITEMS 项，请分批选择" }
        require(targetFolderId >= 0 && items.all { it.id.toLongOrNull()?.let { id -> id > 0 } == true && it.size >= 0 }) { "转存文件或目标目录信息无效" }
        val body = buildJsonObject {
            put("share_key", ref.shareKey)
            put("share_pwd", ref.sharePwd)
            put("file_list", buildJsonArray {
                items.forEach { file ->
                    add(buildJsonObject {
                        put("drive_id", 0)
                        put("etag", file.etag)
                        put("file_id", file.id.toLongOrNull() ?: 0L)
                        put("file_name", file.name)
                        put("parent_file_id", targetFolderId)
                        put("size", file.size)
                        put("type", if (file.isFolder) 1 else 0)
                    })
                }
            })
            put("current_level", 0)
            put("event", "transfer")
        }
        reserveSavePending(ref.shareKey, account)
        val data = try {
            client.post("/restful/goapi/v1/file/copy/save", body)
                ?: throw SaveResultPending("未知", ApiException("转存请求未返回受理结果"))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (pending: SaveResultPending) {
            throw pending
        } catch (expired: com.cloud123.app.core.AuthExpiredException) {
            releaseDefiniteSaveFailure(ref.shareKey, account)
            throw expired
        } catch (error: ApiException) {
            if (sharedSaveRequestOutcomeUnknown(error)) throw SaveResultPending("未知", error)
            releaseDefiniteSaveFailure(ref.shareKey, account)
            throw error
        } catch (error: Exception) {
            // 写请求的网络异常无法证明服务端未受理；调用方必须禁止盲目重发。
            throw SaveResultPending("未知", error)
        }
        if (data.longAny("mode") == 4L) {
            releaseDefiniteSaveFailure(ref.shareKey, account)
            return ""
        }
        val taskId = data.stringAny("taskID", "taskId").orEmpty()
        if (taskId.isEmpty()) throw SaveResultPending("未知", ApiException("转存请求已返回但缺少 taskID"))
        return taskId
    }

    /** 只在明确完成时返回；已受理但网络失败/超时不能伪报转存成功。 */
    override suspend fun awaitSave(taskId: String) {
        if (taskId.isEmpty()) return
        repeat(30) {
            delay(500)
            val task = try {
                client.get("/restful/goapi/v1/file/copy/save/get", mapOf("taskID" to taskId))
                    ?: throw ApiException("转存进度未返回数据")
            } catch (error: kotlinx.coroutines.CancellationException) { throw error }
            catch (error: com.cloud123.app.core.AuthExpiredException) { throw SaveResultPending(taskId, error) }
            catch (error: Exception) { throw SaveResultPending(taskId, error) }
            when (task.longAny("status")) {
                4L -> return
                6L -> throw ApiException(task.stringAny("reason").ifEmpty { "转存失败" })
            }
        }
        throw SaveResultPending(taskId)
    }
}

/** 可在单测中验证的父子勾选规整；children 失败时不会返回不完整选择结果。 */
internal suspend fun normalizeSharedSelection(
    items: List<SharedLinkFile>,
    children: suspend (folderId: String) -> List<SharedLinkFile>,
): List<SharedLinkFile> {
    val selected = items.distinctBy { it.id }
    val visitedFolders = mutableSetOf<String>()
    val coveredIds = mutableSetOf<String>()
    val queue = java.util.ArrayDeque<Pair<String, Int>>()
    selected.filter { it.isFolder }.forEach { folder ->
        require(folder.id.toLongOrNull()?.let { it > 0 } == true) { "分享文件夹 ID 无效" }
        queue.addLast(folder.id to 0)
        visitedFolders += folder.id
    }
    var scanned = 0
    while (queue.isNotEmpty()) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val (folderId, depth) = queue.removeFirst()
        require(depth < 32) { "分享目录超过32层，无法安全去重" }
        val rows = children(folderId)
        scanned += rows.size
        require(scanned <= 20_000) { "父子勾选去重扫描超过20000项，操作已停止" }
        for (child in rows) {
            require(child.id.toLongOrNull()?.let { it > 0 } == true) { "分享目录返回无效文件 ID" }
            coveredIds += child.id
            if (child.isFolder && visitedFolders.add(child.id)) queue.addLast(child.id to depth + 1)
        }
    }
    return selected.filterNot { it.id in coveredIds }
}

/** 已受理任务可能仍在服务端执行；UI 应提示检查目标目录，避免建议盲目重复转存。 */
class SaveResultPending(val taskId: String, cause: Throwable? = null) : Exception("转存已受理，但结果尚未确认，请检查目标目录后再决定是否重试（任务 $taskId）", cause)

internal fun isDefinitiveShareLinkFailure(error: Throwable): Boolean =
    error is ApiException && error.code != 408 && error.code != 429 && (
        error.code != 0 && error.code !in 500..599 || error.message == "分享不存在或已失效"
    )

private val SHARE_HOST = Regex(
    "https?://(?:[A-Za-z0-9-]+\\.)*(?:123pan\\.(?:com|cn)|123912\\.com|123635\\.com|123865\\.com|123684\\.com)/(?:s|ps|123pan)/([0-9a-zA-Z]+(?:-[0-9a-zA-Z]+)*)(?:\\.html)?([^\\s]*)",
    RegexOption.IGNORE_CASE,
)

/**
 * 从任意文本解析 123 或光鸭分享链接；提取码优先级：?pwd/p/code= > ?提取码= > 文案「提取码：」。
 */
fun parseSharedLink(text: String): SharedLinkRef? {
    com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(text)?.let { return it }
    return parse123SharedLink(text)
}

fun detectSharedLinkProvider(text: String): com.cloud123.app.core.CloudProvider? = when {
    com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(text) != null ->
        com.cloud123.app.core.CloudProvider.GUANGYA
    parse123SharedLink(text) != null ->
        com.cloud123.app.core.CloudProvider.CLOUD123
    else -> null
}

fun parseSharedLinkForProvider(text: String, provider: com.cloud123.app.core.CloudProvider): SharedLinkRef? = when (provider) {
    com.cloud123.app.core.CloudProvider.GUANGYA ->
        com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(text)
    com.cloud123.app.core.CloudProvider.CLOUD123 ->
        parse123SharedLink(text)
}

private fun parse123SharedLink(text: String): SharedLinkRef? {
    val match = SHARE_HOST.find(text) ?: return null
    val key = match.groupValues[1]
    val tail = match.groupValues[2]
    val decodedTail = runCatching { URLDecoder.decode(tail, Charsets.UTF_8.name()) }.getOrDefault(tail)
    val pwdPatterns = listOf(
        Regex("[?&](?:pwd|p)=([0-9a-zA-Z]{1,16})", RegexOption.IGNORE_CASE),
        Regex("提取码\\s*[:：=]\\s*([0-9a-zA-Z]{1,16})"),
        Regex("提取码\\s*[:：=]?\\s*([0-9a-zA-Z]{4,8})"),
    )
    val pwd = pwdPatterns.firstNotNullOfOrNull { pattern ->
        pattern.find(tail)?.groupValues?.get(1)
            ?: pattern.find(decodedTail)?.groupValues?.get(1)
            ?: pattern.find(text)?.groupValues?.get(1)
    }.orEmpty()
    return SharedLinkRef(key, pwd)
}
