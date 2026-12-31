package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.data.FolderStats
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** 115 网盘文件域后端（实现 [CloudFileBackend]）。 */
class Pan115FileBackend(
    private val http: Pan115HttpClient,
) : CloudFileBackend {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val downloadCache = ConcurrentHashMap<String, Pair<Long, String>>()

    override suspend fun livePhotoLink(fileId: String): String = ""

    override suspend fun list(
        parentId: String,
        page: Int,
        sortKey: SortKey,
        ascending: Boolean,
        filter: FileTypeFilter?,
        keyword: String,
    ): FilePage = listForPicker(parentId, page, sortKey, ascending, filter, keyword, foldersFirst = true)

    internal suspend fun listForPicker(
        parentId: String, page: Int, sortKey: SortKey, ascending: Boolean,
        filter: FileTypeFilter?, keyword: String, foldersFirst: Boolean,
    ): FilePage {
        val cid = Pan115Mappers.normalizeParentId(parentId)
        val safePage = page.coerceAtLeast(1)
        val limit = PAGE_SIZE
        val order = when (sortKey) {
            SortKey.MODIFIED -> "user_utime"
            SortKey.CREATED -> "user_ptime"
            SortKey.NAME -> "file_name"
            SortKey.SIZE -> "file_size"
        }
        val query = mutableMapOf(
            "aid" to "1",
            "cid" to cid,
            "limit" to limit.toString(),
            "format" to "json",
            "o" to order,
            "asc" to if (ascending) "1" else "0",
        )
        val trimmedKeyword = keyword.trim()
        val url = if (trimmedKeyword.isNotEmpty()) {
            query["search_value"] = trimmedKeyword
            query["count_folders"] = "1"
            Pan115Config.API_FILES_SEARCH
        } else {
            query["show_dir"] = "1"
            query["snap"] = "0"
            query["natsort"] = "0"
            query["record_open_time"] = if (filter == null) "1" else "0"
            query["fc_mix"] = if (foldersFirst) "0" else "1"
            Pan115Config.API_FILES
        }
        query.putAll(pan115FilterQuery(filter, trimmedKeyword.isNotEmpty()))
        return pan115ListPage(safePage, limit, filter) { offset ->
            http.getJson(url, query + ("offset" to offset.toString()), longPoll = filter == FileTypeFilter.OTHER)
        }
    }

    internal suspend fun hiddenMode(): Boolean {
        val response = http.getJson("https://webapi.115.com/user/setting", mapOf("format" to "json"))
        val settings = response["data"] as? JsonObject ?: response
        return when (Pan115Mappers.directString(settings, "show")) {
            "1", "true" -> true
            "0", "false" -> false
            else -> throw ApiException("无法读取 115 隐藏模式")
        }
    }

    internal suspend fun changeHiddenMode(enabled: Boolean, securityKey: String) {
        val form = buildList {
            add("show" to if (enabled) "1" else "0")
            if (enabled) {
                require(securityKey.matches(Regex("[0-9]{6}"))) { "请输入 6 位 115 安全密钥" }
                add("valid_type" to "1")
                add("safe_pwd" to securityKey)
            }
        }
        val result = http.postForm("https://115.com/?ct=hiddenfiles&ac=switching", form)
        if (!pan115Flag(result, "state", "success")) throw ApiException("115 未确认隐藏模式设置")
    }

    internal suspend fun setMark(ids: List<String>, mark: Pan115Mark, enabled: Boolean) {
        val response = http.postForm(mark.url, mark.form(ids, enabled))
        if (!pan115Flag(response, "state", "success")) throw ApiException("115 未确认操作，请刷新核对")
    }

    internal suspend fun categoryUsage(): Pan115Summary =
        parsePan115Summary(http.postForm(Pan115Config.API_SPACE_SUMMARY))

    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> {
        val cid = Pan115Mappers.normalizeParentId(parentId)
        val all = mutableListOf<PanFile>()
        var offset = 0
        var pages = 0
        while (pages < maxPages && all.size < maxEntries) {
            pages += 1
            val resp = http.getJson(
                url = Pan115Config.API_FILES,
                query = mapOf(
                    "aid" to "1",
                    "cid" to cid,
                    "o" to "user_ptime",
                    "asc" to "0",
                    "offset" to offset.toString(),
                    "show_dir" to "1",
                    "limit" to "1000",
                    "snap" to "0",
                    "natsort" to "0",
                    "record_open_time" to "1",
                    "format" to "json",
                    "fc_mix" to "0",
                ),
            )
            val rows = (resp["data"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val mapped = rows.mapNotNull(Pan115Mappers::toPanFile)
            all += mapped
            val total = Pan115Mappers.directInt(resp, "count") ?: all.size
            offset += rows.size
            if (rows.isEmpty() || offset >= total) break
        }
        return if (all.size > maxEntries) all.take(maxEntries) else all
    }

    override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page {
        val pageData = list(parentId = parentId, page = page, sortKey = SortKey.NAME, ascending = true)
        val folders = pageData.files
            .filter { it.isFolder }
            .map { com.cloud123.app.model.Crumb(it.id, it.name) }
        val firstId = pageData.files.firstOrNull()?.id?.toLongOrNull()
        val lastId = pageData.files.lastOrNull()?.id?.toLongOrNull()
        return FolderBrowser.Page(
            folders = folders,
            hasMore = pageData.hasMore,
            skipped = 0,
            rowCount = pageData.files.size,
            firstId = firstId,
            lastId = lastId,
        )
    }

    override suspend fun mkdir(parentId: String, name: String): String {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "文件夹名称不能为空" }
        val resp = http.postForm(
            url = Pan115Config.API_DIR_ADD,
            form = listOf(
                "pid" to Pan115Mappers.normalizeParentId(parentId),
                "cname" to cleanName,
            ),
        )
        return Pan115Mappers.directString(resp, "cid")
            ?: Pan115Mappers.directString(resp, "file_id")
            ?: ""
    }

    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        if (files.isEmpty()) return
        val form = mutableListOf("pid" to Pan115Mappers.normalizeParentId(targetParentId))
        files.forEachIndexed { idx, file -> form += "fid[$idx]" to file.id }
        http.postForm(url = Pan115Config.API_FILE_COPY, form = form)
    }

    override suspend fun rename(fileId: String, name: String) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "新名称不能为空" }
        http.postForm(
            url = Pan115Config.API_FILE_RENAME,
            form = listOf("files_new_name[$fileId]" to cleanName),
        )
    }

    override suspend fun trash(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val form = mutableListOf("ignore_warn" to "1")
        fileIds.forEachIndexed { idx, id -> form += "fid[$idx]" to id }
        http.postForm(url = Pan115Config.API_FILE_DELETE, form = form)
    }

    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        if (fileIds.isEmpty()) return
        val form = mutableListOf("pid" to Pan115Mappers.normalizeParentId(targetParentId))
        fileIds.forEachIndexed { idx, id -> form += "fid[$idx]" to id }
        http.postForm(url = Pan115Config.API_FILE_MOVE, form = form)
    }

    override suspend fun trashList(page: Int): FilePage {
        val safePage = page.coerceAtLeast(1)
        val limit = PAGE_SIZE
        val offset = (safePage - 1) * limit
        val resp = http.getJson(
            url = Pan115Config.API_RECYCLE_LIST,
            query = mapOf(
                "aid" to "7",
                "cid" to "0",
                "offset" to offset.toString(),
                "limit" to limit.toString(),
            ),
        )
        val rows = (resp["data"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val files = rows.mapNotNull(Pan115Mappers::toTrashFile)
        val total = Pan115Mappers.directInt(resp, "count") ?: files.size
        val hasMore = offset + rows.size < total && rows.isNotEmpty()
        return FilePage(files = files, hasMore = hasMore, nextPage = if (hasMore) safePage + 1 else 1)
    }

    override suspend fun restore(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val form = fileIds.mapIndexed { idx, id -> "rid[$idx]" to id }
        http.postForm(url = Pan115Config.API_RECYCLE_REVERT, form = form)
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        if (fileIds.isEmpty()) return
        val form = mutableListOf<Pair<String, String>>()
        fileIds.forEachIndexed { idx, id -> form += "rid[$idx]" to id }
        if (vCode.isNotBlank()) form += "password" to vCode.trim()
        http.postForm(url = Pan115Config.API_RECYCLE_CLEAN, form = form)
    }

    override suspend fun clearTrash(vCode: String) {
        val form = if (vCode.isNotBlank()) listOf("password" to vCode.trim()) else emptyList()
        http.postForm(url = Pan115Config.API_RECYCLE_CLEAN, form = form)
    }

    override suspend fun info(fileId: String): PanFile? {
        val resp = http.getJson(
            url = Pan115Config.API_FILE_INFO,
            query = mapOf("file_id" to fileId),
        )
        return Pan115Mappers.toFileInfo(resp)
    }

    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> =
        fileIds.distinct().mapNotNull { id ->
            runCatching { info(id) }.getOrNull()
        }

    override suspend fun enableDirectLink(fileId: String) {
        throw ApiException("115网盘不支持永久直链开关")
    }

    override suspend fun disableDirectLink(fileId: String) {
        throw ApiException("115网盘不支持永久直链开关")
    }

    override suspend fun shortDirectLink(fileId: String): String = ""

    override suspend fun folderStats(fileId: String): FolderStats {
        val cid = Pan115Mappers.normalizeParentId(fileId)
        val resp = http.getJson(
            url = Pan115Config.API_CATEGORY_GET,
            query = mapOf("aid" to "1", "cid" to cid, "format" to "json"),
        )
        val rawSizeByte = JsonDeep.findLong(resp, listOf("size_byte", "total_size", "file_size"))
        val rawSizeStr = JsonDeep.findString(resp, listOf("size"))
        val sizeByte = rawSizeByte ?: Pan115Mappers.parseSizeBytes(rawSizeStr)
        val fileCount = JsonDeep.findLong(resp, listOf("count", "file_count"))
        val dirCount = JsonDeep.findLong(resp, listOf("folder_count", "dir_count"))
        if (sizeByte == null && fileCount == null && dirCount == null) {
            throw ApiException("115 未返回目录统计信息")
        }
        return FolderStats(
            size = (sizeByte ?: 0L).coerceAtLeast(0L),
            files = (fileCount ?: 0L).coerceAtLeast(0L),
            dirs = (dirCount ?: 0L).coerceAtLeast(0L),
        )
    }

    override suspend fun directDownloadUrls(file: PanFile): List<String> {
        val pickCode = file.s3KeyFlag.ifBlank { info(file.id)?.s3KeyFlag.orEmpty() }
        if (pickCode.isBlank()) throw ApiException("缺少 115 文件提取码（pickCode），无法获取直链")
        val now = System.currentTimeMillis()
        downloadCache[pickCode]?.let { (ts, cachedUrl) ->
            if (now - ts < CACHE_TTL_MS && cachedUrl.isNotBlank()) return listOf(cachedUrl)
        }
        val key = Pan115Crypto.generateKey()
        val payload = buildJsonObject { put("pickcode", pickCode) }.toString().toByteArray(Charsets.UTF_8)
        val encoded = Pan115Crypto.encode(payload, key)
        val resp = http.postForm(
            url = Pan115Config.API_CHROME_DOWNURL,
            query = mapOf("t" to (now / 1000L).toString()),
            form = listOf("data" to encoded),
        )
        val encodedData = (resp["data"] as? JsonPrimitive)?.contentOrNull
            ?: throw ApiException("115 未返回加密下载数据")
        val decodedBytes = Pan115Crypto.decode(encodedData, key)
        val decodedObj = json.parseToJsonElement(decodedBytes.toString(Charsets.UTF_8)) as? JsonObject
            ?: throw ApiException("115 下载链接解析失败")
        val url = extractDownloadUrl(decodedObj)
            ?: throw ApiException("115 未返回可用直链（可能需会员或风控拦截）")
        downloadCache[pickCode] = now to url
        return listOf(url)
    }

    private fun extractDownloadUrl(root: JsonObject): String? {
        for ((_, value) in root) {
            val item = value as? JsonObject ?: continue
            val urlNode = item["url"]
            if (urlNode is JsonObject) {
                val realUrl = (urlNode["url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (realUrl.startsWith("http://") || realUrl.startsWith("https://")) return realUrl
            } else if (urlNode is JsonPrimitive && urlNode.isString) {
                val realUrl = urlNode.content
                if (realUrl.startsWith("http://") || realUrl.startsWith("https://")) return realUrl
            }
        }
        return null
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val CACHE_TTL_MS = 60_000L
    }
}
