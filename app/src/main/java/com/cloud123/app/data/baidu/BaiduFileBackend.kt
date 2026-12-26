package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** 百度网盘文件域后端（实现 [CloudFileBackend]）。 */
class BaiduFileBackend(
    private val http: BaiduHttpClient,
) : CloudFileBackend {
    private val downloadCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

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
    }

    override suspend fun trash(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val payload = buildJsonArray {
            fileIds.forEach { id -> add(BaiduMappers.normalizeDirPath(id)) }
        }
        fileManager("delete", payload.toString())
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
        http.postForm(
            url = BaiduConfig.API_RECYCLE_RESTORE,
            query = buildCommonQuery(bdstoken, "async" to "1"),
            form = listOf("fidlist" to formatIdListJson(fileIds)),
        )
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        if (fileIds.isEmpty()) return
        val bdstoken = http.ensureBdsToken()
        http.postForm(
            url = BaiduConfig.API_RECYCLE_DELETE,
            query = buildCommonQuery(bdstoken, "async" to "1"),
            form = listOf("fidlist" to formatIdListJson(fileIds)),
        )
    }

    override suspend fun clearTrash(vCode: String) {
        val bdstoken = http.ensureBdsToken()
        http.postForm(
            url = BaiduConfig.API_RECYCLE_CLEAR,
            query = buildCommonQuery(bdstoken, "async" to "1"),
        )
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
        val siblings = runCatching { listAll(parent, maxPages = 10, maxEntries = 2000) }.getOrDefault(emptyList())
        siblings.firstOrNull { it.id == normalized }?.let { return it }
        val searched = runCatching {
            list(parentId = parent, page = 1, keyword = name).files
        }.getOrDefault(emptyList())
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
                results += runCatching { fetchByFsIds(chunk) }.getOrDefault(emptyList())
            }
        }
        pathIds.forEach { path ->
            runCatching { info(path) }.getOrNull()?.let { results += it }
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
        val entries = listAll(rootPath, maxPages = 20, maxEntries = 5000)
        var totalSize = 0L
        var fileCount = 0L
        var dirCount = 0L
        entries.forEach { item ->
            if (item.isFolder) {
                dirCount++
            } else {
                fileCount++
                totalSize += item.size.coerceAtLeast(0L)
            }
        }
        return FolderStats(size = totalSize, files = fileCount, dirs = dirCount)
    }

    override suspend fun directDownloadUrls(file: PanFile): List<String> {
        val path = BaiduMappers.normalizeDirPath(file.id)
        if (path == "/") throw ApiException("无法下载根目录")
        val now = System.currentTimeMillis()
        downloadCache[path]?.let { (ts, cached) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }
        val candidates = linkedSetOf<String>()

        // 1) 首选 PCS locatedownload（支持多节点与高速直链）
        runCatching {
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
            extractLocateDownloadUrls(resp).forEach { candidates += it }
        }

        // 2) 备用：filemetas dlink
        val fsId = file.s3KeyFlag.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: runCatching { info(path)?.s3KeyFlag }.getOrNull()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        if (!fsId.isNullOrBlank()) {
            runCatching {
                fetchByFsIds(listOf(fsId)).firstOrNull()?.downloadUrl
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?.let { candidates += it }
            }
        }

        // 3) 兜底：PCS 标准下载端点
        val encodedPath = URLEncoder.encode(path, "UTF-8")
        candidates += "${BaiduConfig.API_PCS_DOWNLOAD}?method=download&app_id=${BaiduConfig.APP_ID}&path=$encodedPath"

        val ordered = candidates.toList()
        if (ordered.isEmpty()) throw ApiException("未获取到百度网盘可用下载链接")
        downloadCache[path] = now to ordered
        return ordered
    }

    /** 仅用于视频在线播放兜底：原画直链不可用时回退到百度云端转码 HLS（M3U8）。 */
    fun videoStreamingFallbackUrls(file: PanFile): List<String> {
        if (file.isFolder || fileCategoryOf(file.name) != FileCategory.VIDEO) return emptyList()
        val path = BaiduMappers.normalizeDirPath(file.id)
        if (path == "/") return emptyList()
        val encodedPath = URLEncoder.encode(path, "UTF-8")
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
        http.postForm(
            url = BaiduConfig.API_FILEMANAGER,
            query = buildCommonQuery(
                bdstoken,
                "opera" to opera,
                "async" to "2",
                "onnest" to "fail",
            ),
            form = listOf("filelist" to fileListJson),
        )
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
        private const val PAGE_SIZE = 100
        private const val CACHE_TTL_MS = 120_000L

        internal fun formatIdListJson(ids: List<String>): String =
            ids.joinToString(prefix = "[", postfix = "]") { raw ->
                val trimmed = raw.trim()
                if (trimmed.all(Char::isDigit)) trimmed else "\"$trimmed\""
            }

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
