package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.Http
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import java.util.Locale

/** 他人分享引用：shareKey 原样透传，提取码可空。 */
data class SharedLinkRef(val shareKey: String, val sharePwd: String) {
    override fun toString(): String = "SharedLinkRef(已隐藏)"
}

internal fun sharedSavePendingKey(shareKey: String): String {
    require(shareKey.isNotBlank() && shareKey.length <= 1024) { "分享标识无效" }
    return java.security.MessageDigest.getInstance("SHA-256")
        .digest("cloud123-shared-save:$shareKey".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

/** 分享内的文件行。用于获取直链的字段只在内存中使用。 */
data class SharedLinkFile(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val etag: String,
    val s3KeyFlag: String = "",
    val downloadUrl: String = "",
    val parentId: Long? = null,
    val thumbnail: String = "",
) {
    override fun toString(): String = "SharedLinkFile(id=$id, isFolder=$isFolder, size=$size)"
}

/** 云端接口返回的已转存文件/文件夹条目（如光鸭 get_restore_list、夸克 SAVE_AS_TOP_LAYER、PikPak events）。 */
data class CloudTransferredItem(
    val id: String,
    val provider: com.cloud123.app.core.CloudProvider,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val savedAt: Long,
    val targetFolderId: String,
    val targetFolderLabel: String,
    val thumbnail: String = "",
    val etag: String = "",
    val cloudRecordId: String = "",
)

/** 云端接口返回的已转存分享更新记录（如夸克 share/update_list、光鸭 get_subscription_list）。 */
data class CloudShareUpdateRecord(
    val cloudRecordId: String,
    val provider: com.cloud123.app.core.CloudProvider,
    val shareKey: String,
    val sharePwd: String = "",
    val shareUrl: String = "",
    val title: String,
    val sharerName: String = "",
    val expiration: String = "",
    val targetFolderId: String = "0",
    val targetFolderLabel: String = "全部文件",
    val updatedAt: Long = 0L,
    val updateCount: Int = 0,
    val expired: Boolean = false,
    val updateFiles: List<SharedLinkFile> = emptyList(),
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
internal fun parseSharedLinkPage(data: JsonObject, page: Int, limit: Int = 100, parentId: Long? = null): SharedLinkPage {
    require(page in 1..1000) { "分享分页参数无效" }
    val rows = sharePageRows(data, limit, "分享内容")
    val files = rows.map { element ->
        val item = element as? JsonObject ?: throw ApiException("分享内容包含无效条目，不能认为读取完成")
        val id = item.stringAny("FileId", "FileID", "fileId")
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
            etag = item.stringAny("Etag", "etag", "ETag"),
            s3KeyFlag = item.stringAny("S3KeyFlag", "S3keyFlag", "s3KeyFlag", "s3keyFlag"),
            downloadUrl = item.sharedDownloadUrls().firstOrNull().orEmpty(),
            parentId = parentId,
        )
    }
    val next = data.stringAny("Next", "next")
    val hasMore = sharePageHasMore(next, files.size, limit)
    return SharedLinkPage(files, if (hasMore) page + 1 else 0)
}

/** 分享页 v2 单文件下载使用 FileID、S3keyFlag 等字段，返回 downloadPath 和调度节点。 */
internal suspend fun resolveSharedDownloads(
    ref: SharedLinkRef,
    file: SharedLinkFile,
    refresh: Boolean,
    request: suspend (JsonObject) -> JsonObject?,
): List<SharedAddress> {
    val id = file.id.toLongOrNull()
    require(!file.isFolder && id != null && id > 0 && file.size >= 0 && ref.shareKey.isNotBlank()) { "分享文件无效" }
    if (!refresh) sharedDownloadAddress(file.downloadUrl)?.let { return listOf(it) }
    val result = request(buildJsonObject {
        put("ShareKey", ref.shareKey)
        if (ref.sharePwd.isNotEmpty()) put("SharePwd", ref.sharePwd)
        put("FileID", id)
        put("Etag", file.etag)
        put("S3keyFlag", file.s3KeyFlag)
        put("Size", file.size)
    })
    return result?.sharedAddresses().orEmpty().ifEmpty {
        throw SharedVideoError("分享下载接口未返回有效直链或调度节点")
    }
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

    private fun releaseSaveReservation(shareKey: String, account: String) {
        try { clearSavePending(shareKey, account) }
        catch (error: Exception) { throw SaveResultPending("未知", error) }
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo = sharedQuery {
        val data = client.get("/share/info", mapOf("shareKey" to ref.shareKey))
            ?: throw ApiException("分享不存在或已失效")
        SharedLinkInfo(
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
        return parseSharedLinkPage(data, page, limit = 100, parentId = parentFileId)
    }

    private val videoResolver by lazy { SharedVideoResolver() }

    /** 解析并验证 123 分享内单个视频的直链或在线播放流（免转存）。 */
    internal suspend fun video(ref: SharedLinkRef, file: SharedLinkFile, refresh: Boolean): SharedVideo =
        verifiedSharedVideo(
            ref, file, refresh, videoResolver::resolve,
            playInfo = { query -> client.get("/v2/video/play/info", query) },
            request = { body -> client.post("/v2/share/download/info", body) },
        )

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
        sharedQuery { collectPages { page -> listPage(ref, parentFileId, page) } }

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
        return searchPage(data)
    }

    private fun searchPage(data: JsonObject): Pair<List<SharedLinkFile>, String> {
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
                parentId = item.stringAny("ParentFileId", "parentFileId", "parent_file_id")
                    .toLongOrNull()?.takeIf { it >= 0 },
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
            searchPage(data)
        }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> = sharedQuery {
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
            if (next.isBlank() || next == "-1") return@sharedQuery all
            require(batch.isNotEmpty()) { "分享搜索分页为空但仍有下一页" }
            cursor = next
        }
        throw ApiException("分享搜索分页超过上限，请缩小关键词范围")
    }

    /**
     * 规整用户跨目录/搜索勾选：父目录被选中时，递归发现并剔除其已选子项，
     * 避免父目录和子文件在一次保存请求中重复提交。目录读取不完整时整个操作停止。
     */
    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> = sharedQuery {
        normalizeSharedSelection(items) { folderId ->
            val id = folderId.toLongOrNull() ?: throw ApiException("分享文件夹 ID 无效")
            listAll(ref, id)
        }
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
            withTimeoutOrNull(30_000) {
                client.post("/restful/goapi/v1/file/copy/save", body)
                    ?: throw SaveResultPending("未知", ApiException("转存请求未返回受理结果"))
            } ?: throw SaveResultPending("未知", ShareQueryTimeout())
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (pending: SaveResultPending) {
            throw pending
        } catch (expired: com.cloud123.app.core.AuthExpiredException) {
            releaseSaveReservation(ref.shareKey, account)
            throw expired
        } catch (error: ApiException) {
            if (sharedSaveRequestOutcomeUnknown(error)) throw SaveResultPending("未知", error)
            releaseSaveReservation(ref.shareKey, account)
            throw error
        } catch (error: Exception) {
            // 写请求的网络异常无法证明服务端未受理；调用方必须禁止盲目重发。
            throw SaveResultPending("未知", error)
        }
        val taskId = sharedSaveTaskId(data)
        if (taskId.isEmpty()) releaseSaveReservation(ref.shareKey, account)
        return taskId
    }

    sealed interface SavePollResult {
        data object Completed : SavePollResult
        data object InProgress : SavePollResult
        data class Failed(val reason: String) : SavePollResult
        data class TransientError(val cause: Throwable) : SavePollResult
    }

    /** 单次查询 123 分享转存异步任务状态；网络/限流抖动返回 TransientError，由调用方决定重试或目录核验。 */
    suspend fun pollSaveOnce(taskId: String): SavePollResult {
        if (taskId.isBlank()) return SavePollResult.Completed
        val task = try {
            client.get("/restful/goapi/v1/file/copy/save/get", mapOf("taskID" to taskId))
                ?: return SavePollResult.TransientError(ApiException("转存进度未返回数据"))
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: com.cloud123.app.core.AuthExpiredException) {
            throw SaveResultPending(taskId, error)
        } catch (error: Exception) {
            return SavePollResult.TransientError(error)
        }
        return when (task.longAny("status", "Status")) {
            4L -> SavePollResult.Completed
            6L -> SavePollResult.Failed(task.stringAny("reason", "Reason").ifEmpty { "转存失败" })
            else -> SavePollResult.InProgress
        }
    }

    /** 只在明确完成时返回；已受理但持续网络失败/超时不能伪报转存成功。 */
    override suspend fun awaitSave(taskId: String) = withContext(Dispatchers.IO) {
        if (taskId.isEmpty()) return@withContext
        pollSharedSave(taskId, get = client::get)
    }

    suspend fun awaitSave(
        taskId: String,
        ref: SharedLinkRef,
        account: String = com.cloud123.app.core.AccountStorage.namespace,
    ) = withContext(Dispatchers.IO) {
        if (taskId.isEmpty()) return@withContext
        try {
            pollSharedSave(taskId, get = client::get)
        } catch (failure: ApiException) {
            releaseSaveReservation(ref.shareKey, account)
            throw failure
        }
        releaseSaveReservation(ref.shareKey, account)
    }
}

/** 可在单测中验证的父子勾选规整；children 失败时不会返回不完整选择结果。 */
internal suspend fun normalizeSharedSelection(
    items: List<SharedLinkFile>,
    children: suspend (folderId: String) -> List<SharedLinkFile>,
): List<SharedLinkFile> {
    val selected = items.distinctBy { it.id }
    // 同一目录的兄弟项不可能互相包含，转存整个文件夹不需要提前枚举每一集。
    val parent = selected.firstOrNull()?.parentId
    if (selected.size <= 1 || selected.none { it.isFolder } ||
        (parent != null && selected.all { it.parentId == parent })
    ) return selected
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

// 与 share-parser 仓库一致的分享码/提取码解析：不限域名，只认路径与裸码形态。
private val SHARE_PATH = Regex("(?i)/(?:s|ps|123pan)/([A-Za-z0-9_-]{4,32})")
private val SHARE_BARE = Regex("(?<![A-Za-z0-9_-])([A-Za-z0-9]{4,10}-[A-Za-z0-9]{3,10})(?![A-Za-z0-9_-])")
private val SHARE_URL = Regex("""(?i)\bhttps?://(?:[^\s<>"'()]|\([^\s<>"'()]*\))+""")
private val GUANGYA_SHARE_URL = Regex(
    """https?://(?:www\.)?guangyapan\.com/s/([A-Za-z0-9_-]+)(?:\?[^\s]*)?""",
    RegexOption.IGNORE_CASE,
)

private val PAN115_SHARE_URL = Regex(
    """https?://(?:www\.)?(?:115\.com|115cdn\.com|anxia\.com)/s/([A-Za-z0-9]+)(?:\?([^\s#]*))?""",
    RegexOption.IGNORE_CASE,
)

private val BAIDU_SHARE_URL = Regex(
    """https?://(?:pan|yun)\.baidu\.com/(?:s/([A-Za-z0-9_-]{4,32})|(?:wap|share)/init\?[^\s#]*?\bsurl=([A-Za-z0-9_-]{4,32}))(?:[^\s#]*)?""",
    RegexOption.IGNORE_CASE,
)
private val SHARE_DOMAIN_SUFFIX = Regex("(?i)^\\.[a-z]{2,}(?:\\.[a-z]{2,})*(?=$|[/:?#\\s),，。.;])")
private val SHARE_QUERY_PARAM = Regex("[?&]([^=&#]+)=([^&#\\s]*)")
private val SHARE_PASSWORD_PARAM_NAMES = setOf("pwd", "password", "passcode", "code", "secret", "p", "提取码")
private val SHARE_BARE_PREFIX_CONTEXT = Regex("(?i)(?:分享链接|网盘链接|云盘链接|分享码|分享代码|网盘码|云盘码|share\\s+(?:link|code))\\s*[:：]?\\s*$")
private val SHARE_BARE_SUFFIX_CONTEXT = Regex("(?i)^\\s*[,，:：]?\\s*(?:提取码|提取密码|访问码|密码|pwd|password)\\s*[:：=]")
private val SHARE_NATURAL_TITLE_CODE = Regex("(?:[A-Z][a-z]+-(?:[A-Z][a-z]+|[A-Z]{2,}|\\d{2,4})|(?:19|20)\\d{2}-[A-Z][a-z]+|[a-z]+[A-Z][A-Za-z]*-[a-z]+|[A-Z]{2,}-[A-Z][a-z]+|[a-z]{4,}-[a-z]+[A-Z][A-Za-z]*)")
private val SHARE_PWD_TEXT = Regex(
    "(?i)(?:提取码|提取密码|访问码|密码|pwd|password)\\s*[:：=]\\s*([A-Za-z0-9]{1,8})",
)

private fun isShareCodeInsideUrl(match: MatchResult, text: String): Boolean =
    SHARE_URL.findAll(text).any { url ->
        match.range.first >= url.range.first && match.range.last <= url.range.last
    }

private fun shareKeyInUrl(url: MatchResult): String? = SHARE_PATH.find(url.value)?.groupValues?.get(1)

private fun isPlausibleBareShareCode(match: MatchResult, text: String): Boolean {
    val code = match.groupValues[1]
    val hasNumber = code.any(Char::isDigit)
    val hasMixedCase = code.any(Char::isUpperCase) && code.any(Char::isLowerCase)
    val before = text.substring((match.range.first - 40).coerceAtLeast(0), match.range.first)
    val after = text.substring(match.range.last + 1, (match.range.last + 1 + 40).coerceAtMost(text.length))
    if (SHARE_BARE_PREFIX_CONTEXT.containsMatchIn(before)) return true
    if (SHARE_NATURAL_TITLE_CODE.matches(code)) return false
    if (SHARE_BARE_SUFFIX_CONTEXT.containsMatchIn(after)) return true
    val standalone = text.trim().trim('"', '\'', '`', '(', ')', '[', ']', '{', '}', '，', '。', ';', '；', '、') == code
    return standalone && (hasNumber || hasMixedCase)
}

private fun isBareShareCandidate(match: MatchResult, text: String): Boolean {
    val parts = match.groupValues[1].split('-', limit = 2)
    return parts.size == 2 && !(parts.all { part -> part.all(Char::isDigit) }) &&
        isPlausibleBareShareCode(match, text) &&
        !isShareCodeInsideUrl(match, text) &&
        !SHARE_DOMAIN_SUFFIX.containsMatchIn(text.substring(match.range.last + 1))
}

private data class PositionedSharedLink(val startIndex: Int, val ref: SharedLinkRef)

private fun findGuangyaSharedLink(text: String): PositionedSharedLink? {
    val match = GUANGYA_SHARE_URL.find(text) ?: return null
    val ref = com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(text) ?: return null
    return PositionedSharedLink(match.range.first, ref)
}

private fun findPan115SharedLink(text: String): PositionedSharedLink? {
    val match = PAN115_SHARE_URL.find(text) ?: return null
    val key = match.groupValues[1].trim()
    if (key.isEmpty()) return null
    val query = match.groupValues.getOrNull(2).orEmpty()
    val pwdFromQuery = Regex("""(?:^|&)password=([^&]+)""", RegexOption.IGNORE_CASE)
        .find(query)?.groupValues?.getOrNull(1).orEmpty()
    val pwdFromText = if (pwdFromQuery.isNotBlank()) pwdFromQuery else {
        Regex("""(?:提取码|访问码|密码)[：:\s]*([A-Za-z0-9]{4,8})""").find(text)?.groupValues?.getOrNull(1).orEmpty()
    }
    return PositionedSharedLink(match.range.first, SharedLinkRef(shareKey = key, sharePwd = pwdFromText))
}

private fun findBaiduSharedLink(text: String): PositionedSharedLink? {
    val match = BAIDU_SHARE_URL.find(text) ?: return null
    val rawKey = match.groupValues[1].ifBlank { match.groupValues[2] }.trim()
    if (rawKey.isEmpty()) return null
    val shareKey = com.cloud123.app.core.BaiduConfig.normalizeShareKey(rawKey)
    val fullUrl = match.value.replace("&amp;", "&", ignoreCase = true)
    val pwdFromQuery = Regex("""[?&](?:pwd|password|code)=([A-Za-z0-9]{4})""", RegexOption.IGNORE_CASE)
        .find(fullUrl)?.groupValues?.getOrNull(1).orEmpty()
    val pwdFromText = if (pwdFromQuery.isNotBlank()) pwdFromQuery else {
        Regex("""(?:提取码|提取密码|访问码|密码|pwd)[：:\s=]*([A-Za-z0-9]{4})""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1).orEmpty()
    }
    return PositionedSharedLink(match.range.first, SharedLinkRef(shareKey = shareKey, sharePwd = pwdFromText))
}

private fun findPikPakSharedLink(text: String): PositionedSharedLink? {
    val (idx, shareId, pwd) = com.cloud123.app.core.PikPakConfig.parseShareLinkMatch(text) ?: return null
    return PositionedSharedLink(idx, SharedLinkRef(shareKey = shareId, sharePwd = pwd))
}

private fun findQuarkSharedLink(text: String): PositionedSharedLink? {
    val (idx, pwdId, pwd) = com.cloud123.app.core.QuarkConfig.parseShareLinkMatch(text) ?: return null
    return PositionedSharedLink(idx, SharedLinkRef(shareKey = pwdId, sharePwd = pwd))
}

private fun detectAndParseSharedLink(text: String): Pair<com.cloud123.app.core.CloudProvider, SharedLinkRef>? {
    val candidates = listOfNotNull(
        findGuangyaSharedLink(text)?.let { com.cloud123.app.core.CloudProvider.GUANGYA to it },
        findPan115SharedLink(text)?.let { com.cloud123.app.core.CloudProvider.PAN115 to it },
        findBaiduSharedLink(text)?.let { com.cloud123.app.core.CloudProvider.BAIDU to it },
        findQuarkSharedLink(text)?.let { com.cloud123.app.core.CloudProvider.QUARK to it },
        findPikPakSharedLink(text)?.let { com.cloud123.app.core.CloudProvider.PIKPAK to it },
        parse123SharedLinkMatch(text)?.let { com.cloud123.app.core.CloudProvider.CLOUD123 to it },
    )
    return candidates.minByOrNull { it.second.startIndex }?.let { it.first to it.second.ref }
}

/**
 * 从任意文本解析 123 / 光鸭 / 115 / 百度 / PikPak / 夸克 网盘分享链接；同时出现时按文本中先出现的链接决定归属。
 * 123 逻辑与 share-parser 一致：分享码优先认 /s/<code>、/ps/<code>、/123pan/<code> 路径（不限域名），
 * 其次裸分享码；提取码优先查询参数，其次正文标注。无分享码时返回 null。
 */
fun parseSharedLink(text: String): SharedLinkRef? = detectAndParseSharedLink(text)?.second

fun detectSharedLinkProvider(text: String): com.cloud123.app.core.CloudProvider? =
    detectAndParseSharedLink(text)?.first

fun parseSharedLinkForProvider(text: String, provider: com.cloud123.app.core.CloudProvider): SharedLinkRef? = when (provider) {
    com.cloud123.app.core.CloudProvider.GUANGYA ->
        com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(text)
    com.cloud123.app.core.CloudProvider.PAN115 ->
        findPan115SharedLink(text)?.ref
    com.cloud123.app.core.CloudProvider.BAIDU ->
        findBaiduSharedLink(text)?.ref
    com.cloud123.app.core.CloudProvider.PIKPAK ->
        findPikPakSharedLink(text)?.ref
    com.cloud123.app.core.CloudProvider.QUARK ->
        findQuarkSharedLink(text)?.ref
    com.cloud123.app.core.CloudProvider.CLOUD123 ->
        parse123SharedLinkMatch(text)?.ref
}

private fun parse123SharedLinkMatch(text: String): PositionedSharedLink? {
    val urls = SHARE_URL.findAll(text).toList()
    val keyMatch = SHARE_PATH.findAll(text).firstOrNull { match ->
        val ownerUrl = urls.firstOrNull { url ->
            match.range.first >= url.range.first && match.range.last <= url.range.last
        }
        ownerUrl == null || (
            com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(ownerUrl.value) == null &&
                findPan115SharedLink(ownerUrl.value) == null &&
                findBaiduSharedLink(ownerUrl.value) == null &&
                findQuarkSharedLink(ownerUrl.value) == null &&
                findPikPakSharedLink(ownerUrl.value) == null
            )
    }
        ?: SHARE_BARE.findAll(text).firstOrNull { match -> isBareShareCandidate(match, text) }
        ?: return null
    val key = keyMatch.groupValues[1].trim('/')
    val shareUrlIndex = urls.indexOfFirst { url ->
        keyMatch.range.first >= url.range.first && keyMatch.range.last <= url.range.last
    }
    val shareUrl = urls.getOrNull(shareUrlIndex)
    val shareUrlKey = shareUrl?.let(::shareKeyInUrl)
    val querySource = (shareUrl?.value?.replace("&amp;", "&", ignoreCase = true)
        ?: text.substring(keyMatch.range.last + 1)
            .takeWhile { !it.isWhitespace() && it !in "()<>" }).substringBefore('#')
    val previousUrl = if (shareUrlIndex >= 0) {
        urls.take(shareUrlIndex).lastOrNull { shareKeyInUrl(it) != shareUrlKey }
    } else {
        urls.lastOrNull { it.range.last < keyMatch.range.first }
    }
    val nextUrl = if (shareUrlIndex >= 0) {
        urls.drop(shareUrlIndex + 1).firstOrNull { shareKeyInUrl(it) != shareUrlKey }
    } else {
        urls.firstOrNull { it.range.first > keyMatch.range.last }
    }
    val nextBareCode = SHARE_BARE.findAll(text).firstOrNull { match ->
        match.range.first > keyMatch.range.last && isBareShareCandidate(match, text)
    }
    val previousIsOtherShareUrl = previousUrl != null && (
        shareKeyInUrl(previousUrl) != null ||
            com.cloud123.app.data.guangya.GuangyaMappers.parseShareLink(previousUrl.value) != null
        )
    val contextStart = when {
        shareUrl != null && previousUrl != null -> shareUrl.range.first
        shareUrl == null && previousIsOtherShareUrl -> keyMatch.range.first
        else -> previousUrl?.range?.last?.plus(1) ?: (keyMatch.range.first - 100).coerceAtLeast(0)
    }
    val defaultContextEnd = if (shareUrl != null) {
        (shareUrl.range.last + 1 + 100).coerceAtMost(text.length)
    } else {
        (keyMatch.range.last + 1 + 100).coerceAtMost(text.length)
    }
    val contextEnd = listOfNotNull(defaultContextEnd, nextUrl?.range?.first, nextBareCode?.range?.first).minOrNull()!!
    val passwordContext = text.substring(contextStart, contextEnd).replace(SHARE_URL, " ")
    val pwd = SHARE_QUERY_PARAM.findAll(querySource).firstNotNullOfOrNull { match ->
        val name = runCatching { URLDecoder.decode(match.groupValues[1], Charsets.UTF_8.name()) }
            .getOrDefault(match.groupValues[1])
            .lowercase(Locale.ROOT)
        if (name !in SHARE_PASSWORD_PARAM_NAMES) return@firstNotNullOfOrNull null
        val rawValue = match.groupValues[2].trimEnd('.', ',', ';', ':', '!', '?', ']', '}', '。', '，', '；', '、', '】', '」', '』')
        val value = runCatching { URLDecoder.decode(rawValue, Charsets.UTF_8.name()) }
            .getOrDefault(rawValue)
        value.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
    }
        ?: SHARE_PWD_TEXT.find(passwordContext)?.groupValues?.get(1)
        ?: ""
    return PositionedSharedLink(
        startIndex = shareUrl?.range?.first ?: keyMatch.range.first,
        ref = SharedLinkRef(key, pwd),
    )
}
