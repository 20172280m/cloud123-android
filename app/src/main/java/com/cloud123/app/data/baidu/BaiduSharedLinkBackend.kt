package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.CloudShareUpdateRecord
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.CloudTransferredItem
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** 百度网盘他人分享解析与转存后端（`share/verify` + `share/list` + `share/transfer`）。 */
class BaiduSharedLinkBackend(
    private val http: BaiduHttpClient,
) : CloudSharedLinkBackend {

    private data class ShareContext(
        val fullKey: String,
        val apiSurl: String,
        val pwd: String,
        val randsk: String,
        val shareId: String,
        val uk: String,
        val title: String,
        val sharerName: String,
        val sharerAvatar: String,
        val hasPwd: Boolean,
        val expired: Boolean,
    )

    private val shareContexts = ConcurrentHashMap<String, ShareContext>()
    private val folderPaths = ConcurrentHashMap<String, String>()
    private val pendingSaves = ConcurrentHashMap<String, Boolean>()
    @Volatile private var transferParentBySec: Map<Long, String> = emptyMap()
    @Volatile private var transferParentByName: Map<String, String> = emptyMap()

    fun clearSession() {
        shareContexts.clear()
        folderPaths.clear()
        pendingSaves.clear()
        transferParentBySec = emptyMap()
        transferParentByName = emptyMap()
    }

    private fun pendingKey(shareKey: String, account: String): String =
        "${account.trim()}|${BaiduConfig.normalizeShareKey(shareKey)}"

    private fun capContexts() {
        if (shareContexts.size >= MAX_SHARE_CONTEXTS) {
            shareContexts.keys.take(shareContexts.size - MAX_SHARE_CONTEXTS + 1).forEach { shareContexts.remove(it) }
        }
    }

    private fun capFolderPaths() {
        if (folderPaths.size >= MAX_FOLDER_PATHS) {
            folderPaths.keys.take(folderPaths.size - MAX_FOLDER_PATHS + 1).forEach { folderPaths.remove(it) }
        }
    }

    override fun isSavePending(shareKey: String, account: String): Boolean =
        pendingSaves[pendingKey(shareKey, account)] == true

    override fun clearSavePending(shareKey: String, account: String): Boolean =
        pendingSaves.remove(pendingKey(shareKey, account)) != null

    override val supportsCloudTransferredHistory: Boolean = true
    override val supportsCloudShareUpdateHistory: Boolean = true

    override suspend fun fetchCloudTransferred(limit: Int): List<CloudTransferredItem> {
        val safeLimit = limit.coerceIn(1, 100)
        val resp = try {
            http.postForm(
                url = BaiduConfig.API_TRANSFER_LIST,
                query = mapOf(
                    "clienttype" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                    "limit" to safeLimit.coerceAtMost(50).toString(),
                    "type" to "0",
                    "page" to "1",
                ),
                userAgent = BaiduConfig.MOBILE_USER_AGENT,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            try {
                http.getJson(
                    url = BaiduConfig.API_TRANSFER_CARD,
                    query = mapOf(
                        "clienttype" to "1",
                        "app_id" to BaiduConfig.APP_ID,
                    ),
                    userAgent = BaiduConfig.MOBILE_USER_AGENT,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                null
            }
        }
        val parsed = resp?.let { parseBaiduTransferList(it) }.orEmpty()
        if (parsed.isNotEmpty()) {
            return parsed.take(safeLimit)
        }
        // 兜底：若当前 Cookie 权限无法访问移动端 transfer/list，退回列举 /我的资源 与根目录近期文件
        val rootRows = listBaiduRecentDir("/", num = 40)
        val hasDefaultSaveDir = rootRows.any { it.isFolder && it.name == "我的资源" }
        val defaultDirRows = if (hasDefaultSaveDir) {
            runCatching { listBaiduRecentDir("/我的资源", num = 40) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val combined = LinkedHashMap<String, CloudTransferredItem>()
        (defaultDirRows + rootRows)
            .sortedByDescending { it.savedAt }
            .forEach { item ->
                if (item.id !in combined) combined[item.id] = item
            }
        return combined.values.take(safeLimit)
    }

    override suspend fun fetchCloudShareUpdates(limit: Int): List<CloudShareUpdateRecord> {
        val safeLimit = limit.coerceIn(1, 100)
        val resp = http.getJson(
            url = BaiduConfig.API_SHARE_SUBSCRIBE,
            query = mapOf(
                "method" to "list",
                "subscribe_type" to "1",
                "start" to "0",
                "limit" to safeLimit.toString(),
                "clienttype" to "1",
                "app_id" to BaiduConfig.APP_ID,
            ),
            userAgent = BaiduConfig.MOBILE_USER_AGENT,
        )
        return parseBaiduSubscribeList(resp, transferParentBySec, transferParentByName).take(safeLimit)
    }

    internal fun parseBaiduTransferList(resp: JsonObject): List<CloudTransferredItem> {
        val data = (resp["data"] as? JsonObject) ?: resp
        val rows = BaiduMappers.extractJsonObjects(data["transfer_list"] ?: data["list"])
        val bySec = LinkedHashMap<Long, String>()
        val byName = LinkedHashMap<String, String>()
        val items = rows.mapNotNull { obj ->
            val rawParent = BaiduMappers.directString(obj, "parent_path").orEmpty().ifBlank { "/" }
            val parentPath = BaiduMappers.normalizeDirPath(rawParent)
            val pan = BaiduMappers.toPanFile(obj, parentPath) ?: return@mapNotNull null
            val transferTimeSec = BaiduMappers.directLong(obj, "transfer_time") ?: 0L
            val savedAt = when {
                transferTimeSec > 9_999_999_999L -> transferTimeSec
                transferTimeSec > 0L -> transferTimeSec * 1000L
                else -> maxOf(pan.modifiedAt, pan.createdAt)
            }
            if (transferTimeSec > 0L) {
                val secKey = if (transferTimeSec > 9_999_999_999L) transferTimeSec / 1000L else transferTimeSec
                bySec.putIfAbsent(secKey, parentPath)
            }
            byName.putIfAbsent(pan.name.trim().lowercase(), parentPath)
            val folderLabel = if (parentPath == "/") "全部文件" else parentPath.trimEnd('/').substringAfterLast('/').ifBlank { "全部文件" }
            CloudTransferredItem(
                id = pan.id,
                provider = CloudProvider.BAIDU,
                name = pan.name,
                isFolder = pan.isFolder,
                size = pan.size,
                savedAt = savedAt,
                targetFolderId = parentPath,
                targetFolderLabel = folderLabel,
                thumbnail = pan.thumbnail,
                etag = pan.etag,
                cloudRecordId = pan.id,
            )
        }
        if (bySec.isNotEmpty()) transferParentBySec = bySec
        if (byName.isNotEmpty()) transferParentByName = byName
        return items
    }

    internal fun parseBaiduSubscribeList(
        resp: JsonObject,
        parentBySec: Map<Long, String> = emptyMap(),
        parentByName: Map<String, String> = emptyMap(),
    ): List<CloudShareUpdateRecord> {
        val data = (resp["data"] as? JsonObject) ?: resp
        val rows = BaiduMappers.extractJsonObjects(data["list"])
        return rows.mapNotNull { row ->
            val linkInfo = row["share_link_info"] as? JsonObject ?: return@mapNotNull null
            val rawShortUrl = BaiduMappers.directString(linkInfo, "short_url").orEmpty()
            val rawShortLink = BaiduMappers.directString(linkInfo, "short_link").orEmpty()
            val command = BaiduMappers.directString(linkInfo, "sharelink_command").orEmpty()
            val shareKey = BaiduConfig.normalizeShareKey(
                rawShortUrl.ifBlank {
                    RE_SHORT_URL_IN_LINK.find(rawShortLink)?.groupValues?.getOrNull(1).orEmpty()
                },
            )
            if (shareKey.isBlank()) return@mapNotNull null
            val shareUrl = rawShortLink.ifBlank { BaiduConfig.sharePageUrl(shareKey) }
            val pwd = extractPwdFromCommand(command)
            val linkStatus = BaiduMappers.directInt(linkInfo, "status") ?: 0
            val statusTips = BaiduMappers.directString(linkInfo, "status_tips").orEmpty()
            val expired = linkStatus != 0 || statusTips.contains("过期") || statusTips.contains("失效") || statusTips.contains("删除")
            val expiredType = BaiduMappers.directInt(linkInfo, "expired_type") ?: 0
            val expiration = when {
                expired -> statusTips.ifBlank { "分享已过期" }
                expiredType == 1 -> "永久有效"
                else -> statusTips
            }
            val typicalPath = BaiduMappers.directString(linkInfo, "typical_path").orEmpty().trim()
            val firstFilePath = (linkInfo["share_file_list"] as? JsonArray)
                ?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.let { BaiduMappers.directString(it, "PathName") }
                .orEmpty()
            val rawTitlePath = typicalPath.takeIf { it.isNotBlank() && it != "分享已过期" } ?: firstFilePath
            val title = rawTitlePath.trimEnd('/').substringAfterLast('/').ifBlank {
                if (expired) "已过期百度分享" else "百度网盘分享"
            }
            val userInfo = row["share_user_info"] as? JsonObject
            val sharerName = userInfo?.let { BaiduMappers.directString(it, "uname", "nick_name") }.orEmpty()
            val ctimeSec = BaiduMappers.directLong(row, "ctime") ?: 0L
            val lastUpdateSec = BaiduMappers.directLong(row, "last_update_time") ?: 0L
            val mtimeSec = BaiduMappers.directLong(row, "mtime") ?: 0L
            val bestSec = maxOf(lastUpdateSec, mtimeSec, ctimeSec)
            val updatedAt = if (bestSec > 9_999_999_999L) bestSec else bestSec * 1000L
            val hasUpdate = JsonDeep.findBoolean(row, listOf("has_update")) == true
            val shareId = BaiduMappers.directString(row, "share_id")
                ?: BaiduMappers.directString(linkInfo, "share_id")
                ?: shareKey
            val matchedParent = (if (ctimeSec > 0L) parentBySec[ctimeSec] else null)
                ?: parentByName[title.trim().lowercase()]
                ?: "/"
            val targetLabel = if (matchedParent == "/") {
                "全部文件"
            } else {
                matchedParent.trimEnd('/').substringAfterLast('/').ifBlank { "全部文件" }
            }
            CloudShareUpdateRecord(
                cloudRecordId = shareId,
                provider = CloudProvider.BAIDU,
                shareKey = shareKey,
                sharePwd = pwd,
                shareUrl = shareUrl,
                title = title,
                sharerName = sharerName,
                expiration = expiration,
                targetFolderId = matchedParent,
                targetFolderLabel = targetLabel,
                updatedAt = updatedAt,
                updateCount = if (hasUpdate) 1 else 0,
                expired = expired,
            )
        }
    }

    private fun extractPwdFromCommand(command: String): String {
        if (command.isBlank()) return ""
        RE_CMD_PWD_QUERY.find(command)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
        RE_CMD_PWD_TEXT.find(command)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    private suspend fun listBaiduRecentDir(dirPath: String, num: Int): List<CloudTransferredItem> {
        val resp = http.getJson(
            url = BaiduConfig.API_LIST,
            query = mapOf(
                "dir" to dirPath,
                "order" to "time",
                "desc" to "1",
                "page" to "1",
                "num" to num.toString(),
                "web" to "1",
                "folder" to "0",
                "showempty" to "1",
                "app_id" to BaiduConfig.APP_ID,
                "clienttype" to "0",
            ),
        )
        val rows = BaiduMappers.extractJsonObjects(resp["list"])
        val folderLabel = if (dirPath == "/") "全部文件" else dirPath.substringAfterLast('/').ifBlank { "全部文件" }
        return rows.mapNotNull { obj ->
            val pan = BaiduMappers.toPanFile(obj, dirPath) ?: return@mapNotNull null
            CloudTransferredItem(
                id = pan.id,
                provider = CloudProvider.BAIDU,
                name = pan.name,
                isFolder = pan.isFolder,
                size = pan.size,
                savedAt = maxOf(pan.modifiedAt, pan.createdAt),
                targetFolderId = dirPath,
                targetFolderLabel = folderLabel,
                thumbnail = pan.thumbnail,
                etag = pan.etag,
                cloudRecordId = pan.id,
            )
        }
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo {
        val ctx = resolveContext(ref, forceRefresh = true)
        return SharedLinkInfo(
            shareName = ctx.title.ifBlank { "百度网盘分享" },
            sharerName = ctx.sharerName,
            sharerAvatar = ctx.sharerAvatar,
            hasPwd = ctx.hasPwd && ctx.randsk.isBlank(),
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
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 200)
        val isRoot = parentFileId.isBlank() || parentFileId == "0" || parentFileId == "/"
        val dirPath = if (isRoot) {
            ""
        } else if (parentFileId.startsWith("/")) {
            BaiduMappers.normalizeDirPath(parentFileId)
        } else {
            folderPaths[folderKey(ctx.fullKey, parentFileId)]
                ?: throw ApiException("未找到该分享子目录路径，请返回上一层重新进入")
        }

        val query = buildMap {
            put("shorturl", ctx.apiSurl)
            put("page", safePage.toString())
            put("num", safeLimit.toString())
            put("order", "name")
            put("desc", "0")
            put("web", "1")
            put("app_id", BaiduConfig.APP_ID)
            put("clienttype", "0")
            if (isRoot) {
                put("root", "1")
            } else {
                put("root", "0")
                put("dir", dirPath)
            }
            if (ctx.shareId.isNotBlank()) put("shareid", ctx.shareId)
            if (ctx.uk.isNotBlank()) put("uk", ctx.uk)
        }
        val extraCookies = if (ctx.randsk.isNotBlank()) mapOf("BDCLND" to ctx.randsk) else emptyMap()
        val resp = http.getJson(
            url = BaiduConfig.API_SHARE_LIST,
            query = query,
            referer = BaiduConfig.sharePageUrl(ctx.fullKey),
            extraCookies = extraCookies,
        )
        // 顺带补全 shareId / uk / title
        val shareId = BaiduMappers.directString(resp, "share_id", "shareid").orEmpty().ifBlank { ctx.shareId }
        val uk = BaiduMappers.directString(resp, "uk").orEmpty().ifBlank { ctx.uk }
        val title = BaiduMappers.directString(resp, "title").orEmpty().ifBlank { ctx.title }
        if (shareId != ctx.shareId || uk != ctx.uk || title != ctx.title) {
            shareContexts.compute(cacheKey(ref)) { _, existing ->
                val base = existing ?: ctx
                base.copy(
                    shareId = shareId.ifBlank { base.shareId },
                    uk = uk.ifBlank { base.uk },
                    title = title.ifBlank { base.title },
                )
            }
        }

        val rows = BaiduMappers.extractJsonObjects(resp["list"])
        val files = rows.mapNotNull { row ->
            val (file, path) = BaiduMappers.toSharedLinkFile(row) ?: return@mapNotNull null
            if (file.isFolder && path.isNotBlank()) {
                capFolderPaths()
                folderPaths[folderKey(ctx.fullKey, file.id)] = path
            }
            file
        }
        val hasMore = rows.size >= safeLimit
        return SharedLinkPage(files = files, nextPage = if (hasMore) safePage + 1 else 0)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val all = mutableListOf<SharedLinkFile>()
        var page = 1
        repeat(50) {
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
        var ctx = resolveContext(ref, forceRefresh = false)
        if (ctx.shareId.isBlank() || ctx.uk.isBlank()) {
            // 通过一次 list(root=1) 补齐 shareid 与 uk
            try {
                list(ref, "0", 1, 20)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
            }
            ctx = shareContexts[cacheKey(ref)] ?: ctx
        }
        if (ctx.shareId.isBlank() || ctx.uk.isBlank()) {
            throw ApiException("未能获取到分享的 shareid 或 uk，请重新打开分享链接后再试")
        }
        val targetPath = BaiduMappers.normalizeDirPath(targetParentId)
        val bdstoken = http.ensureBdsToken()
        val extraCookies = if (ctx.randsk.isNotBlank()) mapOf("BDCLND" to ctx.randsk) else emptyMap()
        val resp = http.postForm(
            url = BaiduConfig.API_SHARE_TRANSFER,
            query = buildMap {
                put("shareid", ctx.shareId)
                put("from", ctx.uk)
                put("ondup", "newcopy")
                put("async", "1")
                put("channel", "chunlei")
                put("web", "1")
                put("app_id", BaiduConfig.APP_ID)
                put("clienttype", "0")
                if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
            },
            referer = BaiduConfig.sharePageUrl(ctx.fullKey),
            extraCookies = extraCookies,
            form = listOf(
                "fsidlist" to BaiduFileBackend.formatIdListJson(items.map { it.id }),
                "path" to targetPath,
            ),
        )
        BaiduFileBackend.checkInfoErrors(resp, "转存")
        val taskId = BaiduMappers.directString(resp, "task_id", "taskid")
            .orEmpty()
            .trim()
            .takeIf { it.isNotEmpty() && it != "0" }
            .orEmpty()
        if (taskId.isNotEmpty()) {
            pendingSaves[pendingKey(ref.shareKey, account)] = true
        }
        return taskId
    }

    override suspend fun awaitSave(taskId: String) {
        if (taskId.isNotBlank()) {
            throw ApiException("百度网盘已提交后台转存任务（ID：$taskId），请稍后在目标目录刷新确认结果")
        }
    }

    private suspend fun resolveContext(ref: SharedLinkRef, forceRefresh: Boolean): ShareContext {
        val key = cacheKey(ref)
        if (!forceRefresh) {
            shareContexts[key]?.let { cached ->
                if (cached.shareId.isNotBlank() && cached.uk.isNotBlank()) return cached
            }
        }
        val fullKey = BaiduConfig.normalizeShareKey(ref.shareKey)
        val apiSurl = BaiduConfig.toApiSurl(fullKey)
        val referer = BaiduConfig.sharePageUrl(fullKey)
        var randsk = shareContexts[key]?.randsk.orEmpty()

        // 1) 若携带提取码则先调用 share/verify 获取 randsk（写入 BDCLND）
        if (ref.sharePwd.isNotBlank() && (forceRefresh || randsk.isBlank())) {
            val bdstoken = try {
                http.ensureBdsToken()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                ""
            }
            val verifyResp = http.postForm(
                url = BaiduConfig.API_SHARE_VERIFY,
                query = buildMap {
                    put("surl", apiSurl)
                    put("t", System.currentTimeMillis().toString())
                    put("channel", "chunlei")
                    put("web", "1")
                    put("app_id", BaiduConfig.APP_ID)
                    put("clienttype", "0")
                    if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
                },
                referer = "https://pan.baidu.com/share/init?surl=$apiSurl",
                form = listOf(
                    "pwd" to ref.sharePwd.trim(),
                    "vcode" to "",
                    "vcode_str" to "",
                ),
            )
            randsk = JsonDeep.findString(verifyResp, listOf("randsk")).orEmpty()
        }

        val extraCookies = if (randsk.isNotBlank()) mapOf("BDCLND" to randsk) else emptyMap()

        // 2) 优先用 share/list(root=1) 获取 share_id / uk / title
        var shareId = ""
        var uk = ""
        var title = ""
        var hasPwd = false
        var expired = false
        val listAttempt = try {
            http.getJson(
                url = BaiduConfig.API_SHARE_LIST,
                query = mapOf(
                    "shorturl" to apiSurl,
                    "root" to "1",
                    "page" to "1",
                    "num" to "20",
                    "web" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                    "clienttype" to "0",
                ),
                referer = referer,
                extraCookies = extraCookies,
                checkErrno = false,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            null
        }

        if (listAttempt != null) {
            val errno = BaiduMappers.directInt(listAttempt, "errno") ?: -1
            when (errno) {
                0 -> {
                    shareId = BaiduMappers.directString(listAttempt, "share_id", "shareid").orEmpty()
                    uk = BaiduMappers.directString(listAttempt, "uk").orEmpty()
                    title = BaiduMappers.directString(listAttempt, "title").orEmpty()
                }
                -9, 105 -> expired = true
                -12, 4 -> hasPwd = true
            }
        }

        // 3) 补充解析分享页 HTML（提取分享人昵称、头像或补齐 shareid/uk）
        var sharerName = ""
        var sharerAvatar = ""
        if (shareId.isBlank() || uk.isBlank() || title.isBlank()) {
            val html = try {
                http.getRaw(
                    url = referer,
                    referer = "https://pan.baidu.com/",
                    extraCookies = extraCookies,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                ""
            }
            if (html.isNotBlank()) {
                val parsed = parseShareHtmlMeta(html)
                if (shareId.isBlank()) shareId = parsed.shareId
                if (uk.isBlank()) uk = parsed.uk
                if (title.isBlank()) title = parsed.title
                sharerName = parsed.sharerName
                sharerAvatar = parsed.sharerAvatar
                if (parsed.expired) expired = true
                if (parsed.needsPwd && randsk.isBlank()) hasPwd = true
            }
        }

        val ctx = ShareContext(
            fullKey = fullKey,
            apiSurl = apiSurl,
            pwd = ref.sharePwd.trim(),
            randsk = randsk,
            shareId = shareId,
            uk = uk,
            title = title,
            sharerName = sharerName,
            sharerAvatar = sharerAvatar,
            hasPwd = hasPwd,
            expired = expired,
        )
        capContexts()
        shareContexts[key] = ctx
        return ctx
    }

    private fun cacheKey(ref: SharedLinkRef): String =
        "${BaiduConfig.normalizeShareKey(ref.shareKey)}|${ref.sharePwd.trim()}"

    private fun folderKey(fullKey: String, fsId: String): String = "$fullKey|$fsId"

    internal data class HtmlShareMeta(
        val shareId: String = "",
        val uk: String = "",
        val title: String = "",
        val sharerName: String = "",
        val sharerAvatar: String = "",
        val needsPwd: Boolean = false,
        val expired: Boolean = false,
    )

    internal companion object {
        private const val MAX_SHARE_CONTEXTS = 64
        private const val MAX_FOLDER_PATHS = 2000
        private val RE_SHARE_ID = Regex("""["']shareid["']\s*:\s*["']?(\d+)["']?""")
        private val RE_UK = Regex("""["'](?:share_uk|uk)["']\s*:\s*["']?(\d+)["']?""")
        private val RE_TITLE = Regex("""["']title["']\s*:\s*["']([^"']+)["']""")
        private val RE_UNAME = Regex("""["'](?:uname|username)["']\s*:\s*["']([^"']+)["']""")
        private val RE_AVATAR = Regex("""["']photo["']\s*:\s*["'](https?:\\?/\\?/[^"']+)["']""")
        private val RE_SHORT_URL_IN_LINK = Regex("""/s/([A-Za-z0-9_-]+)""")
        private val RE_CMD_PWD_QUERY = Regex("""[?&]pwd=([A-Za-z0-9]{4})""", RegexOption.IGNORE_CASE)
        private val RE_CMD_PWD_TEXT = Regex("""提取码[：:\s]*([A-Za-z0-9]{4})""")

        internal fun parseShareHtmlMeta(html: String): HtmlShareMeta {
            val expired = html.contains("链接不存在") ||
                html.contains("分享的文件已经被取消") ||
                html.contains("啊哦，你来晚了") ||
                html.contains("此链接分享内容可能因为涉及侵权")
            val needsPwd = html.contains("请输入提取码") || html.contains("/share/init")
            return HtmlShareMeta(
                shareId = RE_SHARE_ID.find(html)?.groupValues?.getOrNull(1).orEmpty(),
                uk = RE_UK.find(html)?.groupValues?.getOrNull(1).orEmpty(),
                title = RE_TITLE.find(html)?.groupValues?.getOrNull(1).orEmpty(),
                sharerName = RE_UNAME.find(html)?.groupValues?.getOrNull(1).orEmpty(),
                sharerAvatar = RE_AVATAR.find(html)?.groupValues?.getOrNull(1).orEmpty().replace("\\/", "/"),
                needsPwd = needsPwd,
                expired = expired,
            )
        }
    }
}
