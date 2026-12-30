package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.data.FolderStats
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 光鸭云盘文件后端，实现 CloudFileBackend。
 * 注意：UI 层根目录统一使用 "0"，请求光鸭接口时转换为 ""；列表与搜索均采用 0 起始页码。
 */
class GuangyaFileBackend(private val http: GuangyaHttpClient) : CloudFileBackend {

    override suspend fun livePhotoLink(fileId: String): String =
        throw ApiException("光鸭云盘不支持实况图分离下载")

    override suspend fun list(
        parentId: String,
        page: Int,
        sortKey: SortKey,
        ascending: Boolean,
        filter: FileTypeFilter?,
        keyword: String,
    ): FilePage {
        val pageIndex = (page - 1).coerceAtLeast(0)
        val pageSize = if (keyword.isNotBlank()) 100 else 50
        val resp = if (keyword.isNotBlank()) {
            http.apiPost(
                "/userres/v1/file/search_files",
                buildJsonObject {
                    put("page", pageIndex)
                    put("pageSize", pageSize)
                    put("name", keyword.trim())
                },
            )
        } else {
            val categoryTypes = apiFileTypesFor(filter)
            val body = buildJsonObject {
                put("parentId", if (categoryTypes != null) "*" else GuangyaMappers.toApiParentId(parentId))
                put("page", pageIndex)
                put("pageSize", pageSize)
                put("orderBy", if (categoryTypes != null) 3 else apiOrderBy(sortKey))
                put("sortType", if (categoryTypes != null) 1 else if (ascending) 0 else 1)
                if (categoryTypes != null) {
                    put("fileTypes", JsonArray(categoryTypes.map { JsonPrimitive(it) }))
                    put("resType", 1)
                    if (3 in categoryTypes) put("needPlayRecord", true)
                }
            }
            http.apiPost("/userres/v1/file/get_file_list", body)
        }

        val rows = GuangyaMappers.extractRows(resp)
        val mapped = rows.mapNotNull { GuangyaMappers.toPanFile(it) }
        val filtered = if (filter != null && (keyword.isNotBlank() || apiFileTypesFor(filter) == null)) {
            mapped.filter { matchesGuangyaFilter(it, filter) }
        } else {
            mapped
        }
        val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
        val hasMore = rows.size >= pageSize && (total == null || (pageIndex + 1L) * pageSize < total)
        return FilePage(
            files = filtered,
            hasMore = hasMore,
            nextPage = if (hasMore) page + 1 else 1,
        )
    }

    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> {
        require(maxPages in 1..1000 && maxEntries in 1..20_000)
        val output = mutableListOf<PanFile>()
        val ids = mutableSetOf<String>()
        var page = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            require(page <= maxPages) { "目录分页达到上限，未完成读取" }
            val batch = list(parentId, page)
            var addedThisPage = 0
            for (file in batch.files) {
                if (ids.add(file.id)) {
                    output += file
                    addedThisPage++
                    require(output.size <= maxEntries) { "目录项目超过支持上限，未完成读取" }
                }
            }
            if (!batch.hasMore || addedThisPage == 0) return output
            page = batch.nextPage
        }
    }

    override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page {
        val batch = list(parentId, page, SortKey.NAME, ascending = true)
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
        val apiParent = GuangyaMappers.toApiParentId(parentId)
        val resp = http.apiPost(
            "/nd.bizuserres.s/v1/file/create_dir",
            buildJsonObject {
                put("dirName", cleanName)
                put("parentId", apiParent)
            },
            allowedCodes = setOf(159),
        )
        val createdId = JsonDeep.findString(resp, listOf("fileId", "id", "dirId"))
        if (!createdId.isNullOrBlank()) return createdId
        return listAll(parentId)
            .firstOrNull { it.isFolder && it.name == cleanName }
            ?.id
            ?: throw ApiException("文件夹已创建但未返回目录 ID")
    }

    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        val ids = files.map { it.id }.distinct()
        if (ids.isEmpty()) return
        http.apiPost(
            "/nd.bizuserres.s/v1/file/copy_file",
            buildJsonObject {
                put("fileIds", JsonArray(ids.map { JsonPrimitive(it) }))
                put("parentId", GuangyaMappers.toApiParentId(targetParentId))
            },
        )
    }

    override suspend fun rename(fileId: String, name: String) {
        val cleanName = name.trim()
        require(fileId.isNotBlank() && cleanName.isNotEmpty()) { "文件或名称无效" }
        http.apiPost(
            "/nd.bizuserres.s/v1/file/rename",
            buildJsonObject {
                put("fileId", fileId)
                put("newName", cleanName)
            },
        )
    }

    /** 光鸭接口 `/nd.bizuserres.s/v1/file/delete_file` 语义为移入回收站。 */
    override suspend fun trash(fileIds: List<String>) {
        val ids = fileIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        http.apiPost(
            "/nd.bizuserres.s/v1/file/delete_file",
            buildJsonObject {
                put("fileIds", JsonArray(ids.map { JsonPrimitive(it) }))
            },
        )
    }

    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        val ids = fileIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        http.apiPost(
            "/nd.bizuserres.s/v1/file/move_file",
            buildJsonObject {
                put("fileIds", JsonArray(ids.map { JsonPrimitive(it) }))
                put("parentId", GuangyaMappers.toApiParentId(targetParentId))
            },
        )
    }

    override suspend fun trashList(page: Int): FilePage {
        val pageIndex = (page - 1).coerceAtLeast(0)
        val pageSize = 100
        val resp = http.apiPost(
            "/userres/v1/file/get_file_list",
            buildJsonObject {
                put("parentId", "")
                put("page", pageIndex)
                put("pageSize", pageSize)
                put("orderBy", 10)
                put("dirType", 4)
            },
        )
        val rows = GuangyaMappers.extractRows(resp)
        val files = rows.mapNotNull { GuangyaMappers.toPanFile(it, forcedTrashed = true) }
        val total = JsonDeep.findLong(resp, listOf("total", "totalCount"))
        val hasMore = rows.size >= pageSize && (total == null || (pageIndex + 1L) * pageSize < total)
        return FilePage(files = files, hasMore = hasMore, nextPage = if (hasMore) page + 1 else 1)
    }

    /** 光鸭接口 `/nd.bizuserres.s/v1/file/recycle_file` 语义为从回收站还原。 */
    override suspend fun restore(fileIds: List<String>) {
        val ids = fileIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        http.apiPost(
            "/nd.bizuserres.s/v1/file/recycle_file",
            buildJsonObject {
                put("fileIds", JsonArray(ids.map { JsonPrimitive(it) }))
            },
        )
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        throw ApiException("光鸭云盘回收站暂不支持单条彻底删除，请使用「清空回收站」或「还原」")
    }

    override suspend fun clearTrash(vCode: String) {
        http.apiPost("/nd.bizuserres.s/v1/file/clear_recycle_bin", buildJsonObject {})
    }

    override suspend fun info(fileId: String): PanFile? {
        if (fileId.isBlank() || fileId == "0") return null
        val resp = http.apiPost(
            "/nd.bizuserres.s/v1/file/get_file_detail",
            buildJsonObject { put("fileId", fileId) },
        )
        val payload = (resp["data"] as? JsonObject) ?: resp
        return GuangyaMappers.toPanFile(payload)
    }

    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = coroutineScope {
        val gate = Semaphore(4)
        fileIds.filter { it.isNotBlank() && it != "0" }.distinct().map { id ->
            async {
                gate.withPermit {
                    try {
                        info(id)
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    override suspend fun enableDirectLink(fileId: String): Unit =
        throw ApiException("光鸭云盘不支持直链开关")

    override suspend fun disableDirectLink(fileId: String): Unit =
        throw ApiException("光鸭云盘不支持直链开关")

    override suspend fun shortDirectLink(fileId: String): String =
        throw ApiException("光鸭云盘不支持短链生成")

    override suspend fun folderStats(fileId: String): FolderStats {
        if (fileId.isNotBlank() && fileId != "0") {
            val detail = info(fileId)
            if (detail != null && ((detail.folderSize ?: 0L) > 0L || detail.folderFileCount != null)) {
                return FolderStats(
                    size = detail.folderSize ?: 0L,
                    files = detail.folderFileCount ?: 0L,
                    dirs = detail.folderDirCount ?: 0L,
                )
            }
        }
        val children = listAll(fileId.ifBlank { "0" }, maxPages = 100, maxEntries = 5_000)
        return FolderStats(
            size = children.sumOf { if (it.isFolder) it.folderSize ?: 0L else it.size },
            files = children.count { !it.isFolder }.toLong(),
            dirs = children.count { it.isFolder }.toLong(),
        )
    }

    override suspend fun directDownloadUrls(file: PanFile): List<String> {
        val urls = linkedSetOf<String>()
        var lastError: Exception? = null
        if (fileCategoryOf(file.name) == FileCategory.VIDEO) {
            val gcid = file.etag.ifBlank {
                try {
                    info(file.id)?.etag.orEmpty()
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    ""
                }
            }
            if (gcid.isNotBlank()) {
                try {
                    val vodResp = http.apiPost(
                        "/userres/v1/file/get_vod_download_url",
                        buildJsonObject {
                            put("fileId", file.id)
                            put("gcid", gcid)
                        },
                    )
                    GuangyaMappers.extractDownloadUrl(vodResp)?.let { urls += normalizeHttps(it) }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    lastError = error
                }
            }
        }
        try {
            val dlResp = http.apiPost(
                "/nd.bizuserres.s/v1/get_res_download_url",
                buildJsonObject { put("fileId", file.id) },
            )
            GuangyaMappers.extractDownloadUrl(dlResp)?.let { urls += normalizeHttps(it) }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            lastError = lastError ?: error
        }
        if (urls.isEmpty()) {
            throw lastError ?: ApiException("无法获取光鸭文件下载地址")
        }
        return urls.toList()
    }

    private fun normalizeHttps(url: String): String {
        if (!url.startsWith("http://", ignoreCase = true)) return url
        val rest = url.substring(7)
        val hostPort = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = if (hostPort.startsWith("[")) {
            hostPort.substringBefore(']') + "]"
        } else {
            hostPort.substringBefore(':')
        }
        val isLoopback = host.equals("127.0.0.1", ignoreCase = true) ||
            host.equals("localhost", ignoreCase = true) ||
            host.equals("[::1]", ignoreCase = true)
        return if (isLoopback) url else "https://$rest"
    }

    private fun apiOrderBy(sortKey: SortKey): Int = when (sortKey) {
        SortKey.NAME -> 0
        SortKey.SIZE -> 1
        SortKey.CREATED -> 2
        SortKey.MODIFIED -> 3
    }

    private fun apiFileTypesFor(filter: FileTypeFilter?): List<Int>? = when (filter) {
        FileTypeFilter.IMAGE -> listOf(1)
        FileTypeFilter.VIDEO -> listOf(2)
        FileTypeFilter.AUDIO -> listOf(3)
        FileTypeFilter.DOCUMENT -> listOf(4)
        else -> null
    }

    internal companion object {
        private val GUANGYA_DOCUMENT_CATEGORIES = setOf(
            FileCategory.DOC,
            FileCategory.PDF,
            FileCategory.SHEET,
            FileCategory.SLIDE,
            FileCategory.TEXT,
            FileCategory.EBOOK,
        )

        internal fun matchesGuangyaFilter(file: PanFile, filter: FileTypeFilter): Boolean = when (filter) {
            FileTypeFilter.FOLDER -> file.isFolder
            FileTypeFilter.IMAGE -> !file.isFolder && fileCategoryOf(file.name) == FileCategory.IMAGE
            FileTypeFilter.VIDEO -> !file.isFolder && fileCategoryOf(file.name) == FileCategory.VIDEO
            FileTypeFilter.AUDIO -> !file.isFolder && fileCategoryOf(file.name) == FileCategory.AUDIO
            FileTypeFilter.DOCUMENT -> !file.isFolder && fileCategoryOf(file.name) in GUANGYA_DOCUMENT_CATEGORIES
            FileTypeFilter.ARCHIVE -> !file.isFolder && fileCategoryOf(file.name) == FileCategory.ARCHIVE
            FileTypeFilter.APPLICATION -> !file.isFolder && file.name.substringAfterLast('.', "").lowercase() in setOf("apk", "exe", "dmg", "pkg", "deb", "msi")
            FileTypeFilter.TORRENT -> !file.isFolder && file.name.substringAfterLast('.', "").lowercase() == "torrent"
            FileTypeFilter.SUBTITLE -> !file.isFolder && fileCategoryOf(file.name) == FileCategory.SUBTITLE
            else -> !file.isFolder
        }
    }
}
