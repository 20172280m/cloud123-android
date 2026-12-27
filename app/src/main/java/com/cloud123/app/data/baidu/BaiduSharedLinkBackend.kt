package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.CancellationException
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

    fun clearSession() {
        shareContexts.clear()
        folderPaths.clear()
        pendingSaves.clear()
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
