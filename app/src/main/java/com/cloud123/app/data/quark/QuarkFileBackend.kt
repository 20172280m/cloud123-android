package com.cloud123.app.data.quark

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.data.FolderStats
import com.cloud123.app.data.remote.QuarkHttpClient
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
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

/** 夸克网盘文件域后端（实现 [CloudFileBackend]，含大文件 `23018` HLS 转码流回退）。 */
class QuarkFileBackend(
    private val http: QuarkHttpClient,
) : CloudFileBackend {
    private val downloadCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    fun clearSession() {
        downloadCache.clear()
    }

    private fun downloadCacheKey(fid: String): String = "${http.activeOwnerKey()}|$fid"

    private fun invalidateDownloadCache(fids: Iterable<String>) {
        val ownerPrefix = "${http.activeOwnerKey()}|"
        fids.forEach { fid ->
            val clean = fid.trim()
            if (clean.isNotEmpty()) downloadCache.remove("$ownerPrefix$clean")
        }
    }

    private fun pruneDownloadCache(now: Long) {
        downloadCache.entries.removeAll { now - it.value.first >= CACHE_TTL_MS }
        if (downloadCache.size >= MAX_DOWNLOAD_CACHE) {
            val overflow = downloadCache.entries
                .sortedBy { it.value.first }
                .take(downloadCache.size - MAX_DOWNLOAD_CACHE + 1)
                .map { it.key }
            overflow.forEach { downloadCache.remove(it) }
        }
    }

    override suspend fun livePhotoLink(fileId: String): String = ""

    override suspend fun list(
        parentId: String,
        page: Int,
        sortKey: SortKey,
        ascending: Boolean,
        filter: FileTypeFilter?,
        keyword: String,
    ): FilePage {
        val dirId = QuarkMappers.normalizeDirId(parentId)
        val safePage = page.coerceAtLeast(1)
        val sort = QuarkMappers.sortExpr(sortKey, ascending)
        val trimmedKeyword = keyword.trim()

        val resp = if (trimmedKeyword.isNotEmpty()) {
            http.getJson(
                url = QuarkConfig.API_FILE_SEARCH,
                query = mapOf(
                    "q" to trimmedKeyword,
                    "_page" to safePage.toString(),
                    "_size" to PAGE_SIZE.toString(),
                    "_fetch_total" to "1",
                    "_sort" to sort,
                    "_is_hl" to "0",
                ),
            )
        } else {
            http.getJson(
                url = QuarkConfig.API_FILE_SORT,
                query = mapOf(
                    "pdir_fid" to dirId,
                    "_page" to safePage.toString(),
                    "_size" to PAGE_SIZE.toString(),
                    "_fetch_total" to "1",
                    "_fetch_sub_dirs" to "0",
                    "_sort" to sort,
                ),
            )
        }
        val data = resp["data"] as? JsonObject
        val rows = (data?.get("list") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val mapped = rows.mapNotNull { QuarkMappers.toPanFile(it, fallbackParent = dirId) }
        val filtered = filter?.let { f -> mapped.filter { matchesFilter(it, f) } } ?: mapped
        val total = ((resp["metadata"] as? JsonObject)?.get("_total") as? JsonPrimitive)?.longOrNull
        val hasMore = if (total != null && total >= 0L) {
            safePage.toLong() * PAGE_SIZE.toLong() < total
        } else {
            rows.size >= PAGE_SIZE
        }
        return FilePage(
            files = filtered,
            hasMore = hasMore,
            nextPage = if (hasMore) safePage + 1 else 1,
        )
    }

    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> {
        require(maxPages in 1..1000 && maxEntries in 1..20_000)
        val all = mutableListOf<PanFile>()
        val seen = mutableSetOf<String>()
        var page = 1
        while (page <= maxPages && all.size < maxEntries) {
            currentCoroutineContext().ensureActive()
            val batch = list(parentId = parentId, page = page, sortKey = SortKey.NAME, ascending = true)
            var added = 0
            for (item in batch.files) {
                if (seen.add(item.id)) {
                    all += item
                    added++
                    if (all.size >= maxEntries) return all
                }
            }
            if (!batch.hasMore || added == 0) break
            page = batch.nextPage
        }
        return all
    }

    override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page {
        val batch = list(parentId = parentId, page = page, sortKey = SortKey.NAME, ascending = true)
        val folders = batch.files.filter { it.isFolder }.map { Crumb(it.id, it.name) }
        val firstHash = batch.files.firstOrNull()?.id?.hashCode()?.toLong()
        val lastHash = batch.files.lastOrNull()?.id?.hashCode()?.toLong()
        return FolderBrowser.Page(
            folders = folders,
            hasMore = batch.hasMore,
            skipped = 0,
            rowCount = batch.files.size,
            firstId = firstHash,
            lastId = lastHash,
        )
    }

    override suspend fun mkdir(parentId: String, name: String): String {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "文件夹名称不能为空" }
        val dirId = QuarkMappers.normalizeDirId(parentId)
        val body = buildJsonObject {
            put("pdir_fid", dirId)
            put("file_name", cleanName)
            put("dir_path", "")
            put("dir_init_lock", false)
        }
        val resp = http.postJson(QuarkConfig.API_FILE_CREATE, body)
        val data = resp["data"] as? JsonObject
        val fid = data?.let { QuarkMappers.str(it, "fid") }
        if (fid.isNullOrBlank()) throw ApiException("夸克网盘创建文件夹未返回 ID")
        return fid
    }

    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        if (files.isEmpty()) return
        val destId = QuarkMappers.normalizeDirId(targetParentId)
        val body = buildJsonObject {
            put("action_type", 1)
            put("exclude_fids", buildJsonArray {})
            put("filelist", buildJsonArray { files.forEach { add(it.id) } })
            put("to_pdir_fid", destId)
        }
        http.postJson(QuarkConfig.API_FILE_COPY, body)
    }

    override suspend fun rename(fileId: String, name: String) {
        val cleanId = fileId.trim()
        val cleanName = name.trim()
        require(cleanId.isNotEmpty()) { "文件 ID 无效" }
        require(cleanName.isNotEmpty()) { "新名称不能为空" }
        val body = buildJsonObject {
            put("fid", cleanId)
            put("file_name", cleanName)
        }
        http.postJson(QuarkConfig.API_FILE_RENAME, body)
        invalidateDownloadCache(listOf(cleanId))
    }

    override suspend fun trash(fileIds: List<String>) {
        val cleanIds = fileIds.map(String::trim).filter(String::isNotEmpty)
        if (cleanIds.isEmpty()) return
        // 夸克删除接口参数名必须为 filelist，传 file_list 会报 14001。
        val body = buildJsonObject {
            put("action_type", 2)
            put("filelist", buildJsonArray { cleanIds.forEach { add(it) } })
            put("exclude_fids", buildJsonArray {})
        }
        http.postJson(QuarkConfig.API_FILE_DELETE, body)
        invalidateDownloadCache(cleanIds)
    }

    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        val cleanIds = fileIds.map(String::trim).filter(String::isNotEmpty)
        if (cleanIds.isEmpty()) return
        val destId = QuarkMappers.normalizeDirId(targetParentId)
        val body = buildJsonObject {
            put("action_type", 1)
            put("to_pdir_fid", destId)
            put("filelist", buildJsonArray { cleanIds.forEach { add(it) } })
            put("exclude_fids", buildJsonArray {})
        }
        http.postJson(QuarkConfig.API_FILE_MOVE, body)
        invalidateDownloadCache(cleanIds)
    }

    override suspend fun trashList(page: Int): FilePage {
        val safePage = page.coerceAtLeast(1)
        val resp = http.getJson(
            url = QuarkConfig.API_RECYCLE_LIST,
            query = mapOf(
                "_page" to safePage.toString(),
                "_size" to PAGE_SIZE.toString(),
                "_fetch_total" to "1",
                "_sort" to "updated_at:desc",
            ),
        )
        val data = resp["data"] as? JsonObject
        val rows = (data?.get("list") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val files = rows.mapNotNull { QuarkMappers.toPanFile(it, trashed = true) }
        val total = ((resp["metadata"] as? JsonObject)?.get("_total") as? JsonPrimitive)?.longOrNull
        val hasMore = if (total != null && total >= 0L) {
            safePage.toLong() * PAGE_SIZE.toLong() < total
        } else {
            rows.size >= PAGE_SIZE
        }
        return FilePage(files = files, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
    }

    override suspend fun restore(fileIds: List<String>) {
        val cleanIds = fileIds.map(String::trim).filter(String::isNotEmpty)
        if (cleanIds.isEmpty()) return
        val body = buildJsonObject {
            put("select_mode", 2)
            put("record_list", buildJsonArray { cleanIds.forEach { add(it) } })
        }
        http.postJson(QuarkConfig.API_RECYCLE_RESTORE, body)
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        val cleanIds = fileIds.map(String::trim).filter(String::isNotEmpty)
        if (cleanIds.isEmpty()) return
        val body = buildJsonObject {
            put("select_mode", 2)
            put("record_list", buildJsonArray { cleanIds.forEach { add(it) } })
        }
        http.postJson(QuarkConfig.API_RECYCLE_REMOVE, body)
        downloadCache.clear()
    }

    override suspend fun clearTrash(vCode: String) {
        val body = buildJsonObject {
            put("select_mode", 1)
            put("record_list", buildJsonArray {})
        }
        http.postJson(QuarkConfig.API_RECYCLE_REMOVE, body)
        downloadCache.clear()
    }

    override suspend fun info(fileId: String): PanFile? {
        val cleanId = fileId.trim()
        if (cleanId.isEmpty() || cleanId == "0" || cleanId == "/") return null
        val resp = http.getJson(
            url = QuarkConfig.API_FILE_INFO,
            query = mapOf("fid" to cleanId),
        )
        val data = resp["data"] as? JsonObject ?: return null
        val fileObj = (data["file"] as? JsonObject) ?: data
        return QuarkMappers.toPanFile(fileObj)
    }

    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> =
        fileIds.map(String::trim).filter(String::isNotEmpty).distinct().mapNotNull { id ->
            try {
                info(id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                null
            }
        }

    override suspend fun enableDirectLink(fileId: String) {
        throw ApiException("夸克网盘不支持永久直链开关")
    }

    override suspend fun disableDirectLink(fileId: String) {
        throw ApiException("夸克网盘不支持永久直链开关")
    }

    override suspend fun shortDirectLink(fileId: String): String = ""

    override suspend fun folderStats(fileId: String): FolderStats {
        val rootId = QuarkMappers.normalizeDirId(fileId)
        val queue = ArrayDeque<String>()
        val visited = HashSet<String>()
        queue.add(rootId)
        visited.add(rootId)
        var totalSize = 0L
        var fileCount = 0L
        var dirCount = 0L
        var scannedEntries = 0L
        var scannedDirs = 0

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (scannedDirs >= MAX_STATS_DIRS) {
                throw ApiException("目录层级或子目录数超过上限（$MAX_STATS_DIRS），暂无法完整统计大小")
            }
            val currentDir = queue.removeFirst()
            scannedDirs++
            var page = 1
            val seenIds = HashSet<String>()
            while (true) {
                currentCoroutineContext().ensureActive()
                if (page > MAX_STATS_PAGES) {
                    throw ApiException("目录分页超过上限，暂无法完整统计大小")
                }
                val batch = list(parentId = currentDir, page = page, sortKey = SortKey.NAME, ascending = true)
                var added = 0
                for (item in batch.files) {
                    if (!seenIds.add(item.id)) continue
                    added++
                    scannedEntries++
                    if (scannedEntries > MAX_STATS_ENTRIES) {
                        throw ApiException("目录文件数量超过上限（$MAX_STATS_ENTRIES），暂无法完整统计大小")
                    }
                    if (item.isFolder) {
                        dirCount++
                        if (visited.add(item.id)) queue.add(item.id)
                    } else {
                        fileCount++
                        totalSize += item.size.coerceAtLeast(0L)
                    }
                }
                if (!batch.hasMore || added == 0) break
                page = batch.nextPage
            }
        }
        return FolderStats(size = totalSize, files = fileCount, dirs = dirCount)
    }

    override suspend fun directDownloadUrls(file: PanFile): List<String> {
        val fid = file.id.trim()
        if (fid.isEmpty() || fid == "0") throw ApiException("无法下载根目录")
        val now = System.currentTimeMillis()
        val cacheKey = downloadCacheKey(fid)
        downloadCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }
        val body = buildJsonObject {
            put("fids", buildJsonArray { add(fid) })
        }
        val resp = http.postJson(
            url = QuarkConfig.API_FILE_DOWNLOAD,
            body = body,
            userAgent = QuarkConfig.DOWNLOAD_USER_AGENT,
        )
        val urls = extractDownloadUrls(resp)
        if (urls.isEmpty()) throw ApiException("未获取到夸克网盘可用下载直链")
        pruneDownloadCache(now)
        downloadCache[cacheKey] = now to urls
        return urls
    }

    /** 视频在线播放兜底：直链受限（如大文件返回 23018）时调用 `/file/v2/play` 获取 HLS `.m3u8` 转码流。 */
    suspend fun videoStreamingFallbackUrls(file: PanFile): List<String> {
        if (file.isFolder || fileCategoryOf(file.name) != FileCategory.VIDEO) return emptyList()
        val fid = file.id.trim()
        if (fid.isEmpty() || fid == "0") return emptyList()
        val body = buildJsonObject {
            put("fid", fid)
            put("resolutions", "normal,low,high,super,2k,4k")
            put("supports", "fmp4,m3u8")
        }
        repeat(PLAY_RETRY_COUNT) { attempt ->
            currentCoroutineContext().ensureActive()
            val usedCookie = http.currentCookieHeader()
            val resp = http.postJson(
                url = QuarkConfig.API_FILE_PLAY,
                body = body,
                checkCode = false,
            )
            val code = (resp["code"] as? JsonPrimitive)?.intOrNull ?: 0
            val status = (resp["status"] as? JsonPrimitive)?.intOrNull ?: 200
            if (status == 401 || code == 31001 || code == 31002) {
                http.notifySessionExpired(usedCookie)
                throw AuthExpiredException("夸克网盘登录已过期，请重新登录")
            }
            if (code == CODE_TRANSCODING) {
                if (attempt < PLAY_RETRY_COUNT - 1) delay(TRANSCODE_RETRY_DELAY_MS)
                return@repeat
            }
            if (status >= 400 || (code != 0 && code != 200)) {
                val msg = (resp["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                throw ApiException(msg.ifBlank { "获取夸克播放流失败（code=$code）" }, if (code != 0) code else status)
            }
            val urls = extractStreamingUrls(resp)
            if (urls.isNotEmpty()) return urls
            if (attempt < PLAY_RETRY_COUNT - 1) delay(TRANSCODE_RETRY_DELAY_MS)
        }
        return emptyList()
    }

    private fun matchesFilter(file: PanFile, filter: FileTypeFilter): Boolean {
        if (filter == FileTypeFilter.FOLDER) return file.isFolder
        if (file.isFolder) return false
        val cat = fileCategoryOf(file.name)
        return when (filter) {
            FileTypeFilter.IMAGE -> cat == FileCategory.IMAGE
            FileTypeFilter.VIDEO -> cat == FileCategory.VIDEO
            FileTypeFilter.AUDIO -> cat == FileCategory.AUDIO
            FileTypeFilter.DOCUMENT -> cat in setOf(FileCategory.DOC, FileCategory.PDF, FileCategory.SHEET, FileCategory.SLIDE, FileCategory.TEXT, FileCategory.EBOOK)
            FileTypeFilter.ARCHIVE -> cat == FileCategory.ARCHIVE
            FileTypeFilter.APPLICATION -> cat == FileCategory.APP
            FileTypeFilter.TORRENT -> file.name.endsWith(".torrent", ignoreCase = true)
            FileTypeFilter.SUBTITLE -> file.name.substringAfterLast('.', "").lowercase() in setOf("srt", "ass", "ssa", "vtt", "sub")
            FileTypeFilter.CODE -> cat == FileCategory.CODE
            else -> true
        }
    }

    internal companion object {
        const val CODE_DOWNLOAD_RESTRICTED = 23018
        const val CODE_TRANSCODING = 21002
        private const val PAGE_SIZE = 100
        private const val CACHE_TTL_MS = 120_000L
        private const val MAX_DOWNLOAD_CACHE = 256
        private const val MAX_STATS_DIRS = 500
        private const val MAX_STATS_PAGES = 200
        private const val MAX_STATS_ENTRIES = 20_000L
        private const val PLAY_RETRY_COUNT = 3
        private const val TRANSCODE_RETRY_DELAY_MS = 1_500L

        private val RESOLUTION_RANK = mapOf(
            "4k" to 6,
            "2k" to 5,
            "super" to 4,
            "high" to 3,
            "low" to 2,
            "normal" to 1,
        )

        internal fun extractDownloadUrls(resp: JsonObject): List<String> {
            val dataArr = resp["data"] as? JsonArray ?: return emptyList()
            return dataArr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                QuarkMappers.str(obj, "download_url")
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }.distinct()
        }

        internal fun extractStreamingUrls(resp: JsonObject): List<String> {
            val data = resp["data"] as? JsonObject ?: return emptyList()
            val list = data["video_list"] as? JsonArray ?: return emptyList()
            return list.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val info = obj["video_info"] as? JsonObject ?: return@mapNotNull null
                val url = QuarkMappers.str(info, "url")
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: return@mapNotNull null
                val res = QuarkMappers.str(obj, "resolution").orEmpty().lowercase()
                val isHls = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                Triple(url, RESOLUTION_RANK[res] ?: 0, if (isHls) 1 else 0)
            }.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.third }.thenByDescending { it.second })
                .map { it.first }
                .distinct()
        }
    }
}
