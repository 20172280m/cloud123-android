package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.data.FolderStats
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import io.github.nihildigit.pikpak.FileFilter
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.batchCopy
import io.github.nihildigit.pikpak.batchDelete
import io.github.nihildigit.pikpak.batchMove
import io.github.nihildigit.pikpak.batchTrash
import io.github.nihildigit.pikpak.batchUntrash
import io.github.nihildigit.pikpak.createFolder
import io.github.nihildigit.pikpak.emptyTrash
import io.github.nihildigit.pikpak.getCloudSubtitles
import io.github.nihildigit.pikpak.getFile
import io.github.nihildigit.pikpak.listFilesPaged
import io.github.nihildigit.pikpak.rename
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** PikPak 文件域后端（全部复用 pikpak-kotlin 的 list/crud/trash/getFile 接口）。 */
class PikPakFileBackend(
    private val auth: PikPakAuthRepository,
) : CloudFileBackend {
    private val cacheLock = Any()
    @Volatile private var cacheOwnerUuid: String = ""
    private val pageTokens = ConcurrentHashMap<String, String>()
    private val dirGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val downloadCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    fun clearSession() {
        synchronized(cacheLock) {
            cacheOwnerUuid = ""
            pageTokens.clear()
            dirGenerations.clear()
            downloadCache.clear()
        }
    }

    private fun syncOwner(): String {
        val uuid = auth.loginUuid()
        synchronized(cacheLock) {
            if (uuid != cacheOwnerUuid) {
                cacheOwnerUuid = uuid
                pageTokens.clear()
                dirGenerations.clear()
                downloadCache.clear()
            }
            return uuid
        }
    }

    private fun beginPageOne(owner: String, keyPrefix: String): Long {
        val scopedPrefix = "$owner|$keyPrefix"
        val gen = dirGenerations.computeIfAbsent(scopedPrefix) { AtomicLong(0L) }.incrementAndGet()
        pageTokens.keys.removeAll { it.startsWith("$scopedPrefix|") }
        return gen
    }

    private fun currentGen(owner: String, keyPrefix: String): Long =
        dirGenerations["$owner|$keyPrefix"]?.get() ?: 0L

    private fun storeNextToken(owner: String, keyPrefix: String, gen: Long, nextPage: Int, currentToken: String, nextToken: String) {
        if (nextToken.isEmpty() || nextToken == currentToken) return
        if (nextPage > MAX_LIST_PAGES) return
        synchronized(cacheLock) {
            if (cacheOwnerUuid != owner || currentGen(owner, keyPrefix) != gen) return
            if (pageTokens.size >= MAX_PAGE_TOKENS) {
                pageTokens.keys.take(pageTokens.size - MAX_PAGE_TOKENS + 1).forEach { pageTokens.remove(it) }
            }
            pageTokens["$owner|$keyPrefix|$gen|$nextPage"] = nextToken
        }
    }

    private fun readPageToken(owner: String, keyPrefix: String, gen: Long, page: Int): String =
        pageTokens["$owner|$keyPrefix|$gen|$page"].orEmpty()

    private fun invalidateDownloadCache(fileIds: Iterable<String>) {
        val targets = fileIds.toSet()
        if (targets.isEmpty()) return
        downloadCache.keys.removeAll { key -> targets.contains(key.substringAfterLast('|')) }
    }

    private fun pruneDownloadCache(now: Long) {
        downloadCache.entries.removeAll { now - it.value.first >= DOWNLOAD_CACHE_TTL_MS }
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
    ): FilePage = try {
        val cli = auth.client()
        val apiParent = PikPakConfig.toApiParentId(parentId)
        val safePage = page.coerceAtLeast(1)
        val trimmedKeyword = keyword.trim()
        val hasLocalFilter = trimmedKeyword.isNotEmpty() || (filter != null && filter != FileTypeFilter.FOLDER)

        if (hasLocalFilter) {
            // PikPak /drive/v1/files 服务端不支持按 name 过滤（会 404 或忽略），因此使用有界拉取后本地筛选排序。
            val all = listAll(parentId = parentId)
            val filtered = all
                .filter { file ->
                    (trimmedKeyword.isEmpty() || file.name.contains(trimmedKeyword, ignoreCase = true)) &&
                        (filter == null || matchesFilter(file, filter))
                }
            val sorted = sortFiles(filtered, sortKey, ascending)
            return FilePage(files = sorted, hasMore = false, nextPage = 1)
        }

        val extraFilters: Map<String, JsonElement> = if (filter == FileTypeFilter.FOLDER) {
            mapOf(FileFilter.kind(FileKind.FOLDER))
        } else {
            emptyMap()
        }
        val owner = syncOwner()
        val keyPrefix = "${apiParent}|${filter?.name.orEmpty()}"
        val gen = if (safePage == 1) beginPageOne(owner, keyPrefix) else currentGen(owner, keyPrefix)
        val token = if (safePage == 1) "" else readPageToken(owner, keyPrefix, gen, safePage)
        if (safePage > 1 && token.isEmpty()) {
            return FilePage(files = emptyList(), hasMore = false, nextPage = 1)
        }
        val result = cli.listFilesPaged(
            parentId = apiParent,
            pageSize = PAGE_SIZE,
            pageToken = token,
            extraFilters = extraFilters,
        )
        val nextToken = result.nextPageToken
        val hasRealNext = nextToken.isNotEmpty() && nextToken != token && safePage < MAX_LIST_PAGES
        if (hasRealNext) {
            storeNextToken(owner, keyPrefix, gen, safePage + 1, token, nextToken)
        }
        val sorted = sortFiles(result.files.map(PikPakMappers::toPanFile), sortKey, ascending)
        FilePage(
            files = sorted,
            hasMore = hasRealNext,
            nextPage = if (hasRealNext) safePage + 1 else 1,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> = try {
        val cli = auth.client()
        val apiParent = PikPakConfig.toApiParentId(parentId)
        val collected = mutableListOf<PanFile>()
        var pageToken = ""
        var page = 0
        val seen = HashSet<String>()
        do {
            currentCoroutineContext().ensureActive()
            val resp = cli.listFilesPaged(parentId = apiParent, pageSize = PAGE_SIZE, pageToken = pageToken)
            resp.files.forEach { stat ->
                if (collected.size < maxEntries) collected += PikPakMappers.toPanFile(stat)
            }
            page++
            val next = resp.nextPageToken
            pageToken = if (next.isNotEmpty() && seen.add(next) && page < maxPages && collected.size < maxEntries) {
                next
            } else {
                ""
            }
        } while (pageToken.isNotEmpty())
        collected
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page = try {
        val cli = auth.client()
        val apiParent = PikPakConfig.toApiParentId(parentId)
        val safePage = page.coerceAtLeast(1)
        val owner = syncOwner()
        val keyPrefix = "folders|$apiParent"
        val gen = if (safePage == 1) beginPageOne(owner, keyPrefix) else currentGen(owner, keyPrefix)
        val token = if (safePage == 1) "" else readPageToken(owner, keyPrefix, gen, safePage)
        if (safePage > 1 && token.isEmpty()) {
            return FolderBrowser.Page(
                folders = emptyList(),
                hasMore = false,
                skipped = 0,
                rowCount = 0,
                firstId = null,
                lastId = null,
            )
        }
        val result = cli.listFilesPaged(
            parentId = apiParent,
            pageSize = PAGE_SIZE,
            pageToken = token,
            extraFilters = mapOf(FileFilter.kind(FileKind.FOLDER)),
        )
        val hasRealNext = result.nextPageToken.isNotEmpty() && result.nextPageToken != token && safePage < MAX_LIST_PAGES
        if (hasRealNext) {
            storeNextToken(owner, keyPrefix, gen, safePage + 1, token, result.nextPageToken)
        }
        val folders = result.files
            .filter { it.isFolder && !it.trashed }
            .map { Crumb(id = it.id, name = it.name) }
        FolderBrowser.Page(
            folders = folders,
            hasMore = hasRealNext,
            skipped = 0,
            rowCount = result.files.size,
            firstId = result.files.firstOrNull()?.id?.hashCode()?.toLong(),
            lastId = result.files.lastOrNull()?.id?.hashCode()?.toLong(),
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun mkdir(parentId: String, name: String): String = try {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "文件夹名称不能为空" }
        auth.client().createFolder(PikPakConfig.toApiParentId(parentId), cleanName)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) {
        if (files.isEmpty()) return
        try {
            auth.client().batchCopy(
                ids = files.map { it.id },
                toParentId = PikPakConfig.toApiParentId(targetParentId),
                awaitCompletion = true,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun rename(fileId: String, name: String) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "新名称不能为空" }
        try {
            auth.client().rename(fileId, cleanName)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun trash(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        try {
            auth.client().batchTrash(fileIds, awaitCompletion = true)
            invalidateDownloadCache(fileIds)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun move(fileIds: List<String>, targetParentId: String) {
        if (fileIds.isEmpty()) return
        try {
            auth.client().batchMove(
                ids = fileIds,
                toParentId = PikPakConfig.toApiParentId(targetParentId),
                awaitCompletion = true,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun trashList(page: Int): FilePage = try {
        val cli = auth.client()
        val safePage = page.coerceAtLeast(1)
        val owner = syncOwner()
        val keyPrefix = "trash|all"
        val gen = if (safePage == 1) beginPageOne(owner, keyPrefix) else currentGen(owner, keyPrefix)
        val token = if (safePage == 1) "" else readPageToken(owner, keyPrefix, gen, safePage)
        if (safePage > 1 && token.isEmpty()) {
            return FilePage(files = emptyList(), hasMore = false, nextPage = 1)
        }
        val resp = cli.listFilesPaged(
            parentId = "*",
            pageSize = PAGE_SIZE,
            pageToken = token,
            extraFilters = mapOf(FileFilter.trashed(true)),
        )
        val hasRealNext = resp.nextPageToken.isNotEmpty() && resp.nextPageToken != token && safePage < MAX_LIST_PAGES
        if (hasRealNext) {
            storeNextToken(owner, keyPrefix, gen, safePage + 1, token, resp.nextPageToken)
        }
        FilePage(
            files = resp.files.map { PikPakMappers.toPanFile(it.copy(trashed = true)) },
            hasMore = hasRealNext,
            nextPage = if (hasRealNext) safePage + 1 else 1,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun restore(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        try {
            auth.client().batchUntrash(fileIds, awaitCompletion = true)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun deleteForever(fileIds: List<String>, vCode: String) {
        if (fileIds.isEmpty()) return
        try {
            auth.client().batchDelete(fileIds, awaitCompletion = true)
            invalidateDownloadCache(fileIds)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun clearTrash(vCode: String) {
        try {
            auth.client().emptyTrash()
            downloadCache.clear()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun info(fileId: String): PanFile? = try {
        val detail = auth.client().getFile(fileId)
        PikPakMappers.toPanFile(detail)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Throwable) {
        null
    }

    override suspend fun filesByIds(fileIds: List<String>): List<PanFile> {
        val result = mutableListOf<PanFile>()
        for (id in fileIds.distinct()) {
            currentCoroutineContext().ensureActive()
            info(id)?.let { result += it }
        }
        return result
    }

    override suspend fun enableDirectLink(fileId: String) =
        throw ApiException("PikPak 文件采用临时签名直链，无需手动开启永久直链")

    override suspend fun disableDirectLink(fileId: String) =
        throw ApiException("PikPak 文件采用临时签名直链，无需关闭永久直链")

    override suspend fun shortDirectLink(fileId: String): String = try {
        val detail = auth.client().getFile(fileId)
        detail.downloadUrl?.takeIf { it.isNotBlank() }
            ?: throw ApiException("未获取到 PikPak 文件直链")
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun folderStats(fileId: String): FolderStats = try {
        val cli = auth.client()
        val apiRoot = PikPakConfig.toApiParentId(fileId)
        var totalSize = 0L
        var totalFiles = 0L
        var totalDirs = 0L
        val queue = ArrayDeque<String>()
        queue.add(apiRoot)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_STATS_DIRS) {
            currentCoroutineContext().ensureActive()
            val dir = queue.removeFirst()
            visited++
            var pageToken = ""
            val seen = HashSet<String>()
            do {
                val resp = cli.listFilesPaged(parentId = dir, pageSize = PAGE_SIZE, pageToken = pageToken)
                for (item in resp.files) {
                    if (item.isFolder) {
                        totalDirs++
                        queue.add(item.id)
                    } else {
                        totalFiles++
                        totalSize += item.sizeBytes.coerceAtLeast(0L)
                    }
                }
                val next = resp.nextPageToken
                pageToken = if (next.isNotEmpty() && seen.add(next)) next else ""
            } while (pageToken.isNotEmpty())
        }
        FolderStats(size = totalSize, files = totalFiles, dirs = totalDirs)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    /** 查询 PikPak 官方云端字幕库（/oracle/subtitle，按视频 GCID 精确匹配）。 */
    suspend fun cloudSubtitles(fileId: String, knownGcid: String = ""): List<OnlineSubtitleCandidate> {
        val validKnown = normalizeGcid(knownGcid)
        val cleanFileId = fileId.trim()
        if (validKnown == null && cleanFileId.isEmpty()) return emptyList()
        return try {
            val cli = auth.client()
            val gcid = validKnown ?: normalizeGcid(cli.getFile(cleanFileId).hash) ?: return emptyList()
            PikPakMappers.toOnlineSubtitleCandidates(cli.getCloudSubtitles(gcid = gcid))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    /** 按已知 40 位十六进制 GCID 查询 PikPak 官方云端字幕（供光鸭等跨盘复用，绝不回查 PikPak getFile）。 */
    suspend fun cloudSubtitlesByGcid(gcid: String): List<OnlineSubtitleCandidate> {
        val validGcid = normalizeGcid(gcid) ?: return emptyList()
        return try {
            val cli = auth.client()
            PikPakMappers.toOnlineSubtitleCandidates(cli.getCloudSubtitles(gcid = validGcid))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    /** 获取原画直链（排除转码流），供跨网盘秒传 CID 采样等要求字节级一致的场景使用。 */
    suspend fun directOriginalDownloadUrls(file: PanFile): List<String> =
        fetchDownloadUrls(file, includeTranscoded = false)

    override suspend fun directDownloadUrls(file: PanFile): List<String> =
        fetchDownloadUrls(file, includeTranscoded = true)

    private suspend fun fetchDownloadUrls(file: PanFile, includeTranscoded: Boolean): List<String> {
        val owner = syncOwner()
        val variant = if (includeTranscoded) "all" else "orig"
        val cacheKey = "$owner|$variant|${file.id}"
        val now = System.currentTimeMillis()
        downloadCache[cacheKey]?.let { (cachedAt, cachedUrls) ->
            if (now - cachedAt < DOWNLOAD_CACHE_TTL_MS && cachedUrls.isNotEmpty()) {
                return cachedUrls
            }
        }
        return try {
            val detail = auth.client().getFile(file.id)
            val urls = PikPakMappers.extractDownloadUrls(detail, includeTranscoded = includeTranscoded)
            if (urls.isNotEmpty()) {
                synchronized(cacheLock) {
                    if (cacheOwnerUuid == owner) {
                        pruneDownloadCache(now)
                        downloadCache[cacheKey] = now to urls
                    }
                }
            }
            urls
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    private fun sortFiles(files: List<PanFile>, sortKey: SortKey, ascending: Boolean): List<PanFile> {
        val comparator = when (sortKey) {
            SortKey.MODIFIED -> compareBy<PanFile> { it.modifiedAt }.thenBy { it.name.lowercase() }
            SortKey.CREATED -> compareBy<PanFile> { it.createdAt }.thenBy { it.name.lowercase() }
            SortKey.NAME -> compareBy<PanFile> { it.name.lowercase() }
            SortKey.SIZE -> compareBy<PanFile> { it.size }.thenBy { it.name.lowercase() }
        }
        val ordered = if (ascending) files.sortedWith(comparator) else files.sortedWith(comparator.reversed())
        // 文件夹始终排在前面，符合云合文件列表习惯
        return ordered.sortedByDescending { it.isFolder }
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
            FileTypeFilter.CODE -> cat == FileCategory.CODE
            FileTypeFilter.DISC -> cat == FileCategory.DISC
            FileTypeFilter.DESIGN -> cat == FileCategory.DESIGN
            FileTypeFilter.SUBTITLE -> cat == FileCategory.SUBTITLE
            FileTypeFilter.TORRENT -> file.name.substringAfterLast('.', "").lowercase() == "torrent"
            else -> true
        }
    }

    companion object {
        private val GCID_HEX_REGEX = Regex("^[0-9a-fA-F]{40}$")
        private const val PAGE_SIZE = 500
        private const val MAX_STATS_DIRS = 200
        private const val MAX_LIST_PAGES = 200
        private const val MAX_PAGE_TOKENS = 1024
        private const val MAX_DOWNLOAD_CACHE = 256
        private const val DOWNLOAD_CACHE_TTL_MS = 5 * 60_000L

        /** 校验并规范化 40 位十六进制 GCID；空串或 MD5 等非 GCID 哈希返回 null。 */
        fun normalizeGcid(raw: String): String? {
            val clean = raw.trim()
            return if (GCID_HEX_REGEX.matches(clean)) clean.uppercase(Locale.ROOT) else null
        }

        /**
         * 判断当前播放视频是否可查询 PikPak 官方云端字幕（/oracle/subtitle）：
         * - PikPak：始终可用（缺失 GCID 时可回查 PikPak getFile）；
         * - 光鸭：仅在本机已登录 PikPak 且具备 40 位 GCID 或可回查详情的文件 ID 时可用；
         * - 123 / 115 / 百度：接口无 GCID，不启用。
         */
        fun canQueryCloudSubtitles(
            provider: CloudProvider,
            pikpakLoggedIn: Boolean,
            etag: String,
            fileId: String = "",
        ): Boolean = when (provider) {
            CloudProvider.PIKPAK -> true
            CloudProvider.GUANGYA -> pikpakLoggedIn && (normalizeGcid(etag) != null || (fileId.isNotBlank() && fileId != "0"))
            CloudProvider.CLOUD123, CloudProvider.PAN115, CloudProvider.BAIDU, CloudProvider.QUARK -> false
        }
    }
}
