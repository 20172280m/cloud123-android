package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.data.FolderStats
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** 百度网盘文件域后端（实现 [CloudFileBackend]）。 */
class BaiduFileBackend(
    private val http: BaiduHttpClient,
) : CloudFileBackend {
    private val downloadCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    fun clearSession() {
        downloadCache.clear()
    }

    private fun downloadCacheKey(path: String): String = "${http.activeOwnerKey()}|$path"

    private fun invalidateDownloadCache(paths: Iterable<String>) {
        val ownerPrefix = "${http.activeOwnerKey()}|"
        val normalized = paths.map { BaiduMappers.normalizeDirPath(it) }.filter { it != "/" }
        if (normalized.isEmpty()) return
        downloadCache.keys.removeAll { key ->
            if (!key.startsWith(ownerPrefix)) return@removeAll false
            val cachedPath = key.removePrefix(ownerPrefix)
            normalized.any { p -> cachedPath == p || cachedPath.startsWith("$p/") }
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
        val dir = BaiduMappers.normalizeDirPath(parentId)
        val safePage = page.coerceAtLeast(1)
        val order = mapSortKey(sortKey)
        val desc = if (ascending) "0" else "1"
        val trimmedKeyword = keyword.trim()

        if (trimmedKeyword.isNotEmpty()) {
            val resp = http.getJson(
                url = BaiduConfig.API_SEARCH,
                query = mapOf(
                    "key" to trimmedKeyword,
                    "dir" to dir,
                    "recursion" to "1",
                    "page" to safePage.toString(),
                    "num" to PAGE_SIZE.toString(),
                    "web" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                    "clienttype" to "0",
                ),
            )
            val rows = BaiduMappers.extractJsonObjects(resp["list"])
            val mapped = rows.mapNotNull { BaiduMappers.toPanFile(it, parentId) }
            val filtered = filter?.let { f -> mapped.filter { matchesFilter(it, f) } } ?: mapped
            val hasMore = (BaiduMappers.directInt(resp, "has_more") ?: 0) == 1 || rows.size >= PAGE_SIZE
            return FilePage(files = filtered, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
        }

        val baiduCategory = mapFilterToBaiduCategory(filter)
        if (baiduCategory != null) {
            val resp = http.getJson(
                url = BaiduConfig.API_CATEGORY_LIST,
                query = mapOf(
                    "category" to baiduCategory.toString(),
                    "parent_path" to dir,
                    "recursion" to "1",
                    "page" to safePage.toString(),
                    "num" to PAGE_SIZE.toString(),
                    "order" to order,
                    "desc" to desc,
                    "web" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                    "clienttype" to "0",
                ),
            )
            val rows = BaiduMappers.extractJsonObjects(resp["info"] ?: resp["list"])
            val mapped = rows.mapNotNull { BaiduMappers.toPanFile(it, parentId) }
            val hasMore = (BaiduMappers.directInt(resp, "has_more") ?: 0) == 1 || rows.size >= PAGE_SIZE
            return FilePage(files = mapped, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
        }

        val resp = http.getJson(
            url = BaiduConfig.API_LIST,
            query = mapOf(
                "dir" to dir,
                "order" to order,
                "desc" to desc,
                "page" to safePage.toString(),
                "num" to PAGE_SIZE.toString(),
                "web" to "1",
                "folder" to "0",
                "showempty" to "1",
                "app_id" to BaiduConfig.APP_ID,
                "clienttype" to "0",
            ),
        )
        val rows = BaiduMappers.extractJsonObjects(resp["list"])
        val mapped = rows.mapNotNull { BaiduMappers.toPanFile(it, parentId) }
        val filtered = filter?.let { f -> mapped.filter { matchesFilter(it, f) } } ?: mapped
        val hasMore = rows.size >= PAGE_SIZE
        return FilePage(files = filtered, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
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
        val targetPath = BaiduMappers.joinPath(parentId, cleanName)
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_CREATE,
            query = buildCommonQuery(bdstoken, "a" to "commit"),
            form = listOf(
                "path" to targetPath,
                "isdir" to "1",
                "rtype" to "0",
                "block_list" to "[]",
            ),
        )
        return BaiduMappers.directString(resp, "path")?.let(BaiduMappers::normalizeDirPath) ?: targetPath
    }

    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        if (files.isEmpty()) return
        val destDir = BaiduMappers.normalizeDirPath(targetParentId)
        val payload = buildJsonArray {
            files.forEach { file ->
                val path = BaiduMappers.normalizeDirPath(file.id)
                add(
                    buildJsonObject {
                        put("path", path)
                        put("dest", destDir)
                        put("newname", file.name.ifBlank { BaiduMappers.fileNameOf(path) })
                        put("ondup", "newcopy")
                    },
                )
            }
        }
        fileManager("copy", payload.toString())
    }

    override suspend fun rename(fileId: String, name: String) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "新名称不能为空" }
        val path = BaiduMappers.normalizeDirPath(fileId)
        val payload = buildJsonArray {
            add(
                buildJsonObject {
                    put("path", path)
                    put("newname", cleanName)
                },
            )
        }
        fileManager("rename", payload.toString())
        invalidateDownloadCache(listOf(path))
    }

    override suspend fun trash(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val payload = buildJsonArray {
            fileIds.forEach { id -> add(BaiduMappers.normalizeDirPath(id)) }
        }
        fileManager("delete", payload.toString())
        invalidateDownloadCache(fileIds)
    }

    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        if (fileIds.isEmpty()) return
        val destDir = BaiduMappers.normalizeDirPath(targetParentId)
        val payload = buildJsonArray {
            fileIds.forEach { id ->
                val path = BaiduMappers.normalizeDirPath(id)
                add(
                    buildJsonObject {
                        put("path", path)
                        put("dest", destDir)
                        put("newname", BaiduMappers.fileNameOf(path))
                        put("ondup", "newcopy")
                    },
                )
            }
        }
        fileManager("move", payload.toString())
        invalidateDownloadCache(fileIds)
    }

    override suspend fun trashList(page: Int): FilePage {
        val safePage = page.coerceAtLeast(1)
        val resp = http.getJson(
            url = BaiduConfig.API_RECYCLE_LIST,
            query = mapOf(
                "dir" to "/",
                "page" to safePage.toString(),
                "num" to PAGE_SIZE.toString(),
                "web" to "1",
                "app_id" to BaiduConfig.APP_ID,
                "clienttype" to "0",
            ),
        )
        val rows = BaiduMappers.extractJsonObjects(resp["list"])
        val files = rows.mapNotNull(BaiduMappers::toTrashFile)
        val hasMore = rows.size >= PAGE_SIZE
        return FilePage(files = files, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
    }

    override suspend fun restore(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_RECYCLE_RESTORE,
            query = buildCommonQuery(bdstoken, "async" to "1"),
            form = listOf("fidlist" to formatIdListJson(fileIds)),
        )
        checkInfoErrors(resp, "还原")
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        if (fileIds.isEmpty()) return
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_RECYCLE_DELETE,
            query = buildCommonQuery(bdstoken, "async" to "1"),
            form = listOf("fidlist" to formatIdListJson(fileIds)),
        )
        checkInfoErrors(resp, "彻底删除")
        downloadCache.clear()
    }

    override suspend fun clearTrash(vCode: String) {
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_RECYCLE_CLEAR,
            query = buildCommonQuery(bdstoken, "async" to "1"),
        )
        checkInfoErrors(resp, "清空回收站")
        downloadCache.clear()
    }

    override suspend fun info(fileId: String): PanFile? {
        val trimmed = fileId.trim()
        if (trimmed.isEmpty() || trimmed == "0" || trimmed == "/") return null
        if (trimmed.all(Char::isDigit)) {
            return fetchByFsIds(listOf(trimmed)).firstOrNull()
        }
        val normalized = BaiduMappers.normalizeDirPath(trimmed)
        val parent = BaiduMappers.parentDirOf(normalized)
        val name = BaiduMappers.fileNameOf(normalized)
        val siblings = try {
            listAll(parent, maxPages = 10, maxEntries = 2000)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            emptyList()
        }
        siblings.firstOrNull { it.id == normalized }?.let { return it }
        val searched = try {
            list(parentId = parent, page = 1, keyword = name).files
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            emptyList()
        }
        return searched.firstOrNull { it.id == normalized }
    }

    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> {
        val distinct = fileIds.map(String::trim).filter(String::isNotEmpty).distinct()
        if (distinct.isEmpty()) return emptyList()
        val numericIds = distinct.filter { it.all(Char::isDigit) }
        val pathIds = distinct.filterNot { it.all(Char::isDigit) }
        val results = mutableListOf<PanFile>()
        if (numericIds.isNotEmpty()) {
            numericIds.chunked(80).forEach { chunk ->
                try {
                    results += fetchByFsIds(chunk)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (_: Exception) {
                }
            }
        }
        pathIds.forEach { path ->
            try {
                info(path)?.let { results += it }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
            }
        }
        return results
    }

    override suspend fun enableDirectLink(fileId: String) {
        throw ApiException("百度网盘不支持永久直链开关")
    }

    override suspend fun disableDirectLink(fileId: String) {
        throw ApiException("百度网盘不支持永久直链开关")
    }

    override suspend fun shortDirectLink(fileId: String): String = ""

    override suspend fun folderStats(fileId: String): FolderStats {
        val rootPath = BaiduMappers.normalizeDirPath(fileId)
        val queue = ArrayDeque<String>()
        val visited = HashSet<String>()
        queue.add(rootPath)
        visited.add(rootPath)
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
        val path = BaiduMappers.normalizeDirPath(file.id)
        if (path == "/") throw ApiException("无法下载根目录")
        val now = System.currentTimeMillis()
        val cacheKey = downloadCacheKey(path)
        downloadCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }
        val candidates = linkedSetOf<String>()

        // 1) 首选网页 /api/filemetas?dlink=1（服务端直签 8 小时 dlink，无需客户端 netdisksign）
        try {
            val targetJson = buildJsonArray { add(path) }.toString()
            val resp = http.getJson(
                url = BaiduConfig.API_WEB_FILEMETAS,
                query = mapOf(
                    "target" to targetJson,
                    "dlink" to "1",
                    "text" to "1",
                    "web" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                ),
                referer = BaiduConfig.DLINK_REFERER,
                checkErrno = true,
            )
            BaiduMappers.extractJsonObjects(resp["info"]).firstOrNull()?.let { obj ->
                BaiduMappers.directString(obj, "dlink")
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?.let { candidates += it }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
        }

        // 2) 备用：xpan filemetas dlink
        val fsId = file.s3KeyFlag.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: try {
                info(path)?.s3KeyFlag?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                null
            }
        if (!fsId.isNullOrBlank()) {
            try {
                fetchByFsIds(listOf(fsId)).firstOrNull()?.downloadUrl
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?.let { candidates += it }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
            }
        }

        // 3) 备用：PCS locatedownload（按 host+path 去重并限制最多 2 个不同节点，避免重复节点连续重建播放器）
        try {
            val resp = http.getJson(
                url = BaiduConfig.API_PCS_FILE,
                query = mapOf(
                    "method" to "locatedownload",
                    "app_id" to BaiduConfig.APP_ID,
                    "path" to path,
                    "ver" to "4.0",
                    "dtype" to "1",
                ),
                userAgent = BaiduConfig.DOWNLOAD_USER_AGENT,
                checkErrno = false,
            )
            val locateErrno = (resp["errno"] as? JsonPrimitive)?.intOrNull
                ?: (resp["error_code"] as? JsonPrimitive)?.intOrNull
            if (locateErrno == -6) {
                http.clearCachedBdsToken()
                throw AuthExpiredException("百度网盘登录已失效，请重新登录")
            }
            val seenHosts = HashSet<String>()
            for (url in extractLocateDownloadUrls(resp)) {
                val hostKey = runCatching {
                    val u = java.net.URI(url)
                    "${u.host?.lowercase()}${u.path}"
                }.getOrDefault(url)
                if (seenHosts.add(hostKey)) {
                    candidates += url
                    if (seenHosts.size >= 2) break
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
        }

        // 仅在真实解析到直链时写入缓存，避免将单独的兜底端点缓存 2 分钟掩盖后续恢复。
        val hasResolvedUrl = candidates.isNotEmpty()

        // 4) 兜底：PCS 标准下载端点
        if (!hasResolvedUrl) {
            val encodedPath = encodeQueryPath(path)
            candidates += "${BaiduConfig.API_PCS_DOWNLOAD}?method=download&app_id=${BaiduConfig.APP_ID}&path=$encodedPath"
        }

        val ordered = candidates.toList()
        if (ordered.isEmpty()) throw ApiException("未获取到百度网盘可用下载链接")
        if (hasResolvedUrl) {
            pruneDownloadCache(now)
            downloadCache[cacheKey] = now to ordered
        }
        return ordered
    }

    /** 仅用于视频在线播放兜底：原画直链不可用时回退到百度云端转码 HLS（M3U8）。 */
    fun videoStreamingFallbackUrls(file: PanFile): List<String> {
        if (file.isFolder || fileCategoryOf(file.name) != FileCategory.VIDEO) return emptyList()
        val path = BaiduMappers.normalizeDirPath(file.id)
        if (path == "/") return emptyList()
        val encodedPath = encodeQueryPath(path)
        return listOf("M3U8_AUTO_1080", "M3U8_AUTO_720", "M3U8_AUTO_480").map { type ->
            "${BaiduConfig.API_STREAMING}?path=$encodedPath&app_id=${BaiduConfig.APP_ID}&type=$type&clienttype=0"
        }
    }

    private suspend fun fetchByFsIds(fsIds: List<String>): List<PanFile> {
        val resp = http.getJson(
            url = BaiduConfig.API_FILEMETAS,
            query = mapOf(
                "method" to "filemetas",
                "fsids" to formatIdListJson(fsIds),
                "dlink" to "1",
                "thumb" to "1",
                "extra" to "1",
                "needmedia" to "1",
                "web" to "1",
                "app_id" to BaiduConfig.APP_ID,
            ),
        )
        return BaiduMappers.extractJsonObjects(resp["list"]).mapNotNull { BaiduMappers.toPanFile(it) }
    }

    private suspend fun fileManager(opera: String, fileListJson: String) {
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_FILEMANAGER,
            query = buildCommonQuery(
                bdstoken,
                "opera" to opera,
                "async" to "2",
                "onnest" to "fail",
            ),
            form = listOf("filelist" to fileListJson),
        )
        val actionLabel = when (opera) {
            "copy" -> "复制"
            "move" -> "移动"
            "rename" -> "重命名"
            "delete" -> "删除"
            else -> opera
        }
        checkInfoErrors(resp, actionLabel)
    }

    private fun buildCommonQuery(bdstoken: String, vararg extra: Pair<String, String>): Map<String, String> =
        buildMap {
            extra.forEach { (k, v) -> put(k, v) }
            put("web", "1")
            put("app_id", BaiduConfig.APP_ID)
            put("clienttype", "0")
            if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
        }

    private fun mapSortKey(sortKey: SortKey): String = when (sortKey) {
        SortKey.NAME -> "name"
        SortKey.SIZE -> "size"
        SortKey.MODIFIED, SortKey.CREATED -> "time"
    }

    private fun mapFilterToBaiduCategory(filter: FileTypeFilter?): Int? = when (filter) {
        FileTypeFilter.VIDEO -> 1
        FileTypeFilter.AUDIO -> 2
        FileTypeFilter.IMAGE -> 3
        FileTypeFilter.DOCUMENT -> 4
        FileTypeFilter.APPLICATION -> 5
        FileTypeFilter.OTHER -> 6
        FileTypeFilter.TORRENT -> 7
        else -> null
    }

    private fun matchesFilter(file: PanFile, filter: FileTypeFilter): Boolean =
        matchesBaiduFilter(file, filter)

    internal companion object {
        private const val PAGE_SIZE = 100
        private const val CACHE_TTL_MS = 120_000L
        private const val MAX_DOWNLOAD_CACHE = 256
        private const val MAX_STATS_DIRS = 500
        private const val MAX_STATS_PAGES = 200
        private const val MAX_STATS_ENTRIES = 20_000L

        private val BAIDU_DOCUMENT_CATEGORIES = setOf(
            FileCategory.DOC,
            FileCategory.PDF,
            FileCategory.SHEET,
            FileCategory.SLIDE,
            FileCategory.TEXT,
            FileCategory.EBOOK,
        )

        internal fun matchesBaiduFilter(file: PanFile, filter: FileTypeFilter): Boolean {
            if (filter == FileTypeFilter.FOLDER) return file.isFolder
            if (file.isFolder) return false
            val cat = fileCategoryOf(file.name)
            return when (filter) {
                FileTypeFilter.IMAGE -> cat == FileCategory.IMAGE
                FileTypeFilter.VIDEO -> cat == FileCategory.VIDEO
                FileTypeFilter.AUDIO -> cat == FileCategory.AUDIO
                FileTypeFilter.DOCUMENT -> cat in BAIDU_DOCUMENT_CATEGORIES
                FileTypeFilter.ARCHIVE -> cat == FileCategory.ARCHIVE
                FileTypeFilter.APPLICATION -> cat == FileCategory.APP
                FileTypeFilter.TORRENT -> file.name.endsWith(".torrent", ignoreCase = true)
                FileTypeFilter.SUBTITLE -> file.name.substringAfterLast('.', "").lowercase() in setOf("srt", "ass", "ssa", "vtt", "sub")
                FileTypeFilter.CODE -> cat == FileCategory.CODE
                FileTypeFilter.OTHER -> cat !in BAIDU_DOCUMENT_CATEGORIES &&
                    cat !in setOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.APP) &&
                    !file.name.endsWith(".torrent", ignoreCase = true)
                else -> true
            }
        }

        internal fun encodeQueryPath(path: String): String =
            URLEncoder.encode(path, "UTF-8").replace("+", "%20")

        internal fun checkInfoErrors(resp: JsonObject, actionLabel: String) {
            val infoArr = resp["info"] as? JsonArray ?: return
            val failures = mutableListOf<String>()
            infoArr.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val itemErrno = (obj["errno"] as? JsonPrimitive)?.intOrNull ?: 0
                if (itemErrno != 0) {
                    val path = (obj["path"] as? JsonPrimitive)?.contentOrNull
                        ?: (obj["fs_id"] as? JsonPrimitive)?.contentOrNull
                        ?: "项目"
                    failures += "$path（错误码 $itemErrno）"
                }
            }
            if (failures.isNotEmpty()) {
                val summary = failures.take(3).joinToString("；")
                val suffix = if (failures.size > 3) " 等 ${failures.size} 项" else ""
                throw ApiException("百度网盘${actionLabel}失败：$summary$suffix")
            }
        }

        internal fun formatIdListJson(ids: List<String>): String = buildJsonArray {
            ids.forEach { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) return@forEach
                val numeric = trimmed.toLongOrNull()?.takeIf { it.toString() == trimmed }
                if (numeric != null) add(JsonPrimitive(numeric)) else add(JsonPrimitive(trimmed))
            }
        }.toString()

        internal fun extractLocateDownloadUrls(resp: JsonObject): List<String> {
            val urlsArray = resp["urls"] as? JsonArray ?: return emptyList()
            val urls = urlsArray.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }.distinct()
            val https = urls.filter { it.startsWith("https://") }
            val httpUpgraded = urls.filter { it.startsWith("http://") }
                .map { "https://" + it.removePrefix("http://") }
            return (https + httpUpgraded + urls).distinct()
        }
    }
}
