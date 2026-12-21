package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class KeepStrategy(val label: String) {
    OLDEST_CREATED("保留最早创建"),
    NEWEST_MODIFIED("保留最新修改"),
    SHORTEST_PATH("保留路径最短"),
}

data class IndexedCloudFile(
    val file: PanFile,
    val path: String,
)

data class DuplicateGroup(
    val key: String,
    val exactHashMatch: Boolean,
    val sizeBytes: Long,
    val items: List<IndexedCloudFile>,
) {
    val reclaimableBytes: Long
        get() = sizeBytes * (items.size - 1).coerceAtLeast(0)
}

data class EmptyFolderEntry(
    val file: PanFile,
    val path: String,
    val depth: Int,
    val hasEmptySubfolders: Boolean,
)

data class StorageCleanupProgress(
    val scannedFolders: Int,
    val scannedFiles: Int,
    val incompleteFolders: Int,
    val currentPath: String,
)

data class StorageCleanupResult(
    val providerLabel: String,
    val fingerprintLabel: String,
    val rootId: String,
    val rootName: String,
    val scannedFolders: Int,
    val scannedFiles: Int,
    val incompleteFolders: List<String>,
    val skippedSystemFolders: Int,
    val exactDuplicates: List<DuplicateGroup>,
    val suspectedDuplicates: List<DuplicateGroup>,
    val emptyFolders: List<EmptyFolderEntry>,
)

data class BatchTrashResult(
    val trashedCount: Int,
    val failedCount: Int,
    val errorMessage: String = "",
    val trashedIds: Set<String> = emptySet(),
)

data class SingleFileDuplicateResult(
    val providerLabel: String,
    val fingerprintLabel: String,
    val exactMatches: List<IndexedCloudFile>,
    val suspectedMatches: List<IndexedCloudFile>,
    val scannedCandidates: Int,
    val truncated: Boolean = false,
    val errorNote: String = "",
) {
    val totalMatches: Int get() = exactMatches.size + suspectedMatches.size
}

/**
 * 双网盘共用「存储清理（盘内查重 + 空文件夹清理）」扫描引擎。
 * 安全约束：
 * 1. 一次遍历同时生成重复文件与空文件夹两份结果，减少接口调用。
 * 2. 跳过根目录（"0"）、当前扫描根目录以及所有 `isSystem == true` 的系统目录。
 * 3. 任何未完整读取（异常/分页超限）的目录及其所有祖先目录均绝不被判定为空文件夹。
 * 4. 清理动作默认且仅调用 `trash(fileIds)`（移入回收站，可还原）。
 */
object StorageCleanupScanner {
    const val MAX_SCAN_FOLDERS = 3_000
    const val DEFAULT_CONCURRENCY = 4

    suspend fun scan(
        backend: CloudFileBackend,
        rootId: String,
        rootName: String,
        providerLabel: String,
        fingerprintLabel: String,
        concurrency: Int = DEFAULT_CONCURRENCY,
        onProgress: (StorageCleanupProgress) -> Unit = {},
    ): StorageCleanupResult = withContext(Dispatchers.IO) {
        val childrenByParent = ConcurrentHashMap<String, List<PanFile>>()
        val folderMeta = ConcurrentHashMap<String, PanFile>()
        val folderPaths = ConcurrentHashMap<String, String>()
        val incompleteFolderIds = ConcurrentHashMap.newKeySet<String>()
        val incompletePaths = ConcurrentHashMap.newKeySet<String>()
        val visited = ConcurrentHashMap.newKeySet<String>()
        val scannedFolders = AtomicInteger(0)
        val scannedFiles = AtomicInteger(0)
        val skippedSystem = AtomicInteger(0)
        val sem = Semaphore(concurrency.coerceIn(1, 6))

        val cleanRootId = rootId.ifBlank { "0" }
        val cleanRootLabel = rootName.ifBlank { if (cleanRootId == "0") "根目录" else cleanRootId }
        folderPaths[cleanRootId] = if (cleanRootId == "0") "" else cleanRootLabel
        visited.add(cleanRootId)

        var frontier = listOf(cleanRootId)
        while (frontier.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val nextFrontier = ConcurrentHashMap.newKeySet<String>()
            coroutineScope {
                frontier.map { folderId ->
                    async {
                        sem.withPermit {
                            currentCoroutineContext().ensureActive()
                            val currentPath = folderPaths[folderId].orEmpty().ifBlank { cleanRootLabel }
                            onProgress(
                                StorageCleanupProgress(
                                    scannedFolders = scannedFolders.get(),
                                    scannedFiles = scannedFiles.get(),
                                    incompleteFolders = incompleteFolderIds.size,
                                    currentPath = currentPath,
                                ),
                            )
                            val entries = try {
                                backend.listAll(folderId)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                incompleteFolderIds.add(folderId)
                                incompletePaths.add(currentPath)
                                return@withPermit
                            }
                            childrenByParent[folderId] = entries
                            scannedFolders.incrementAndGet()
                            val fileCount = entries.count { !it.isFolder }
                            if (fileCount > 0) scannedFiles.addAndGet(fileCount)

                            for (item in entries) {
                                if (!item.isFolder) continue
                                if (item.id.isBlank() || !visited.add(item.id)) continue
                                val childPath = joinPath(folderPaths[folderId].orEmpty(), item.name)
                                folderMeta[item.id] = item
                                folderPaths[item.id] = childPath
                                if (item.isSystem) {
                                    skippedSystem.incrementAndGet()
                                    // 系统目录不进入空文件夹判定，同时防止父目录被误判为空
                                    incompleteFolderIds.add(item.id)
                                    continue
                                }
                                if (visited.size > MAX_SCAN_FOLDERS) {
                                    incompleteFolderIds.add(item.id)
                                    incompletePaths.add(childPath)
                                } else {
                                    nextFrontier.add(item.id)
                                }
                            }
                            onProgress(
                                StorageCleanupProgress(
                                    scannedFolders = scannedFolders.get(),
                                    scannedFiles = scannedFiles.get(),
                                    incompleteFolders = incompleteFolderIds.size,
                                    currentPath = currentPath,
                                ),
                            )
                        }
                    }
                }.awaitAll()
            }
            frontier = nextFrontier.toList()
        }

        analyzeTree(
            rootId = cleanRootId,
            rootName = cleanRootLabel,
            childrenByParent = childrenByParent,
            folderMeta = folderMeta,
            incompleteFolderIds = incompleteFolderIds,
            incompleteDisplayPaths = incompletePaths.sorted(),
            skippedSystemFolders = skippedSystem.get(),
            providerLabel = providerLabel,
            fingerprintLabel = fingerprintLabel,
        )
    }

    /**
     * 纯函数分析目录树：可独立做单元测试覆盖所有边界条件。
     */
    fun analyzeTree(
        rootId: String,
        rootName: String,
        childrenByParent: Map<String, List<PanFile>>,
        folderMeta: Map<String, PanFile>,
        incompleteFolderIds: Set<String>,
        incompleteDisplayPaths: List<String> = emptyList(),
        skippedSystemFolders: Int = 0,
        providerLabel: String = "",
        fingerprintLabel: String = "哈希",
    ): StorageCleanupResult {
        val cleanRootId = rootId.ifBlank { "0" }
        val basePath = if (cleanRootId == "0") "" else rootName.ifBlank { cleanRootId }

        val indexedFiles = mutableListOf<IndexedCloudFile>()
        val seenFileIds = HashSet<String>()
        val traversedFolders = HashSet<String>()
        var totalFoldersScanned = 0

        fun collectFiles(folderId: String, path: String) {
            if (!traversedFolders.add(folderId)) return
            val children = childrenByParent[folderId] ?: return
            totalFoldersScanned += 1
            for (child in children) {
                val childPath = joinPath(path, child.name)
                if (child.isFolder) {
                    if (!child.isSystem) collectFiles(child.id, childPath)
                } else {
                    if (seenFileIds.add(child.id)) {
                        indexedFiles += IndexedCloudFile(file = child, path = childPath)
                    }
                }
            }
        }
        collectFiles(cleanRootId, basePath)

        // 1. 盘内查重分组（忽略 0 字节文件）
        val exactBuckets = LinkedHashMap<String, MutableList<IndexedCloudFile>>()
        val suspectedBuckets = LinkedHashMap<String, MutableList<IndexedCloudFile>>()
        for (item in indexedFiles) {
            val size = item.file.size
            if (size <= 0L) continue
            val hash = item.file.etag.trim().lowercase(Locale.ROOT)
            if (hash.isNotEmpty()) {
                val key = "hash:$size:$hash"
                exactBuckets.getOrPut(key) { mutableListOf() }.add(item)
            } else {
                val normName = item.file.name.trim().lowercase(Locale.ROOT)
                if (normName.isNotEmpty()) {
                    val key = "name:$size:$normName"
                    suspectedBuckets.getOrPut(key) { mutableListOf() }.add(item)
                }
            }
        }

        val exactGroups = exactBuckets.entries
            .filter { it.value.size >= 2 }
            .map { (key, list) ->
                val sorted = list.sortedWith(compareBy<IndexedCloudFile> { it.path }.thenBy { it.file.id })
                DuplicateGroup(key = key, exactHashMatch = true, sizeBytes = sorted.first().file.size, items = sorted)
            }
            .sortedWith(compareByDescending<DuplicateGroup> { it.reclaimableBytes }.thenByDescending { it.sizeBytes })

        val suspectedGroups = suspectedBuckets.entries
            .filter { it.value.size >= 2 }
            .map { (key, list) ->
                val sorted = list.sortedWith(compareBy<IndexedCloudFile> { it.path }.thenBy { it.file.id })
                DuplicateGroup(key = key, exactHashMatch = false, sizeBytes = sorted.first().file.size, items = sorted)
            }
            .sortedWith(compareByDescending<DuplicateGroup> { it.reclaimableBytes }.thenByDescending { it.sizeBytes })

        // 2. 自底向上判定空文件夹（含只包含空子目录的嵌套空目录），memoize 避免 DAG 重复发射
        val emptyList = mutableListOf<EmptyFolderEntry>()
        val emptyCache = HashMap<String, Boolean>()
        val evalStack = HashSet<String>()

        fun evaluateEmpty(folderId: String, path: String, depth: Int): Boolean {
            emptyCache[folderId]?.let { return it }
            if (folderId in incompleteFolderIds) return false
            val meta = folderMeta[folderId]
            if (meta?.isSystem == true) return false
            if (!evalStack.add(folderId)) return false
            return try {
                val children = childrenByParent[folderId] ?: return false
                var allSubfoldersEmpty = true
                var hasSubfolder = false
                for (child in children) {
                    if (!child.isFolder) {
                        allSubfoldersEmpty = false
                    } else {
                        hasSubfolder = true
                        val childPath = joinPath(path, child.name)
                        val childEmpty = if (child.isSystem) false else evaluateEmpty(child.id, childPath, depth + 1)
                        if (!childEmpty) allSubfoldersEmpty = false
                    }
                }
                val isEmpty = allSubfoldersEmpty
                if (isEmpty && folderId != cleanRootId && folderId != "0" && meta != null) {
                    emptyList += EmptyFolderEntry(
                        file = meta,
                        path = path,
                        depth = depth,
                        hasEmptySubfolders = hasSubfolder,
                    )
                }
                emptyCache[folderId] = isEmpty
                isEmpty
            } finally {
                evalStack.remove(folderId)
            }
        }
        evaluateEmpty(cleanRootId, basePath, 0)

        val sortedEmpty = emptyList.sortedWith(
            compareByDescending<EmptyFolderEntry> { it.depth }.thenBy { it.path },
        )

        return StorageCleanupResult(
            providerLabel = providerLabel,
            fingerprintLabel = fingerprintLabel,
            rootId = cleanRootId,
            rootName = rootName.ifBlank { if (cleanRootId == "0") "根目录" else cleanRootId },
            scannedFolders = totalFoldersScanned,
            scannedFiles = indexedFiles.size,
            incompleteFolders = incompleteDisplayPaths,
            skippedSystemFolders = skippedSystemFolders,
            exactDuplicates = exactGroups,
            suspectedDuplicates = suspectedGroups,
            emptyFolders = sortedEmpty,
        )
    }

    /** 按最小文件大小过滤重复组。 */
    fun filterDuplicateGroups(groups: List<DuplicateGroup>, minSizeBytes: Long): List<DuplicateGroup> =
        if (minSizeBytes <= 0L) groups else groups.filter { it.sizeBytes >= minSizeBytes }

    /** 智能勾选重复文件：严格保证每组至少保留 1 份不被选中。 */
    fun smartSelectDuplicates(groups: List<DuplicateGroup>, strategy: KeepStrategy): Set<String> {
        val selected = LinkedHashSet<String>()
        for (group in groups) {
            if (group.items.size < 2) continue
            val keeper = pickKeeper(group.items, strategy)
            for (item in group.items) {
                if (item.file.id != keeper.file.id) selected.add(item.file.id)
            }
        }
        return selected
    }

    internal fun pickKeeper(items: List<IndexedCloudFile>, strategy: KeepStrategy): IndexedCloudFile {
        require(items.isNotEmpty())
        val comparator = when (strategy) {
            KeepStrategy.OLDEST_CREATED -> compareBy<IndexedCloudFile>(
                { if (it.file.createdAt > 0L) it.file.createdAt else Long.MAX_VALUE },
                { if (it.file.modifiedAt > 0L) it.file.modifiedAt else Long.MAX_VALUE },
                { it.path },
                { it.file.id },
            )
            KeepStrategy.NEWEST_MODIFIED -> compareByDescending<IndexedCloudFile> { it.file.modifiedAt }
                .thenByDescending { it.file.createdAt }
                .thenBy { it.path }
                .thenBy { it.file.id }
            KeepStrategy.SHORTEST_PATH -> compareBy<IndexedCloudFile>(
                { it.path.length },
                { it.path },
                { it.file.id },
            )
        }
        return items.minWith(comparator)
    }

    /**
     * 计算待移入回收站的空文件夹集合：
     * 若某空文件夹的祖先文件夹也已被勾选，只提交最顶层的那个，避免在回收站拆散目录树或触发子项先删冲突；
     * 返回列表按深度降序排列。
     */
    fun effectiveFoldersToTrash(
        allEmptyFolders: List<EmptyFolderEntry>,
        selectedIds: Set<String>,
    ): List<EmptyFolderEntry> {
        if (selectedIds.isEmpty()) return emptyList()
        val byId = allEmptyFolders.associateBy { it.file.id }
        return allEmptyFolders
            .filter { entry ->
                if (entry.file.id !in selectedIds) return@filter false
                var parentId = entry.file.parentId
                val seen = HashSet<String>()
                var hasSelectedAncestor = false
                while (parentId.isNotBlank() && parentId != "0" && seen.add(parentId)) {
                    if (parentId in selectedIds) {
                        hasSelectedAncestor = true
                        break
                    }
                    parentId = byId[parentId]?.file?.parentId.orEmpty()
                }
                !hasSelectedAncestor
            }
            .sortedByDescending { it.depth }
    }

    /** 分批移入回收站（可还原）。 */
    suspend fun trashInBatches(
        backend: CloudFileBackend,
        ids: List<String>,
        batchSize: Int = 50,
    ): BatchTrashResult = withContext(Dispatchers.IO) {
        val unique = ids.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return@withContext BatchTrashResult(0, 0)
        var trashed = 0
        var failed = 0
        var lastError = ""
        val trashedIds = LinkedHashSet<String>()
        for (chunk in unique.chunked(batchSize.coerceIn(1, 100))) {
            currentCoroutineContext().ensureActive()
            try {
                backend.trash(chunk)
                trashed += chunk.size
                trashedIds.addAll(chunk)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                failed += chunk.size
                lastError = err.message ?: "移入回收站失败"
            }
        }
        BatchTrashResult(trashedCount = trashed, failedCount = failed, errorMessage = lastError, trashedIds = trashedIds)
    }

    /** 为单文件快速查重构造全局检索关键词（完整去后缀名 + 精简核心词，兼顾改名副本）。 */
    fun buildDuplicateSearchKeywords(fileName: String): List<String> {
        val trimmed = fileName.trim()
        if (trimmed.isEmpty()) return emptyList()
        val dot = trimmed.lastIndexOf('.')
        val stem = if (dot > 0 && trimmed.length - dot in 2..11) {
            trimmed.substring(0, dot).trim()
        } else {
            trimmed
        }
        if (stem.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        result += if (stem.length > 60) stem.substring(0, 60).trim() else stem
        val tokens = stem.split('.', '_', '-', ' ', '[', ']', '(', ')', '【', '】', '（', '）')
            .map { it.trim() }
            .filter { it.length >= 2 }
        if (tokens.size >= 2) {
            val shortKey = tokens.take(2).joinToString(" ").trim()
            if (shortKey.length >= 4 && shortKey != result.first()) {
                result += shortKey
            }
            val firstDot = if (stem.contains('.')) tokens.take(2).joinToString(".") else ""
            if (firstDot.length >= 4 && firstDot != result.first()) {
                result += firstDot
            }
        } else if (stem.length > 16) {
            result += stem.substring(0, 16).trim()
        }
        return result.take(3).toList()
    }

    /** 纯函数判定与目标文件重复的候选项，便于单测覆盖。 */
    fun matchDuplicatesForFile(
        target: PanFile,
        candidates: List<PanFile>,
        locationByParentId: Map<String, String>,
        providerLabel: String = "",
        fingerprintLabel: String = "哈希",
        scannedCandidates: Int = candidates.size,
        truncated: Boolean = false,
        errorNote: String = "",
    ): SingleFileDuplicateResult {
        if (target.isFolder || target.size <= 0L) {
            return SingleFileDuplicateResult(
                providerLabel = providerLabel,
                fingerprintLabel = fingerprintLabel,
                exactMatches = emptyList(),
                suspectedMatches = emptyList(),
                scannedCandidates = 0,
                truncated = false,
                errorNote = if (target.size <= 0L) "0 字节文件不参与查重" else "",
            )
        }
        val targetHash = target.etag.trim().lowercase(Locale.ROOT)
        val targetName = target.name.trim().lowercase(Locale.ROOT)
        val exact = mutableListOf<IndexedCloudFile>()
        val suspected = mutableListOf<IndexedCloudFile>()
        val seen = HashSet<String>()

        for (cand in candidates) {
            if (cand.isFolder || cand.trashed || cand.id == target.id || !seen.add(cand.id)) continue
            if (cand.size != target.size) continue
            val candHash = cand.etag.trim().lowercase(Locale.ROOT)
            val parentPath = locationByParentId[cand.parentId]
                ?: if (cand.parentId.isBlank() || cand.parentId == "0") "根目录" else "目录 ${cand.parentId}"
            val entry = IndexedCloudFile(file = cand, path = joinPath(parentPath, cand.name))
            when {
                targetHash.isNotEmpty() && candHash.isNotEmpty() && targetHash == candHash -> {
                    exact += entry
                }
                (targetHash.isEmpty() || candHash.isEmpty()) &&
                    cand.name.trim().lowercase(Locale.ROOT) == targetName -> {
                    suspected += entry
                }
            }
        }
        return SingleFileDuplicateResult(
            providerLabel = providerLabel,
            fingerprintLabel = fingerprintLabel,
            exactMatches = exact.sortedWith(compareBy<IndexedCloudFile> { it.path }.thenBy { it.file.id }),
            suspectedMatches = suspected.sortedWith(compareBy<IndexedCloudFile> { it.path }.thenBy { it.file.id }),
            scannedCandidates = scannedCandidates,
            truncated = truncated,
            errorNote = errorNote,
        )
    }

    /** 对单个文件发起快速全盘查重（同目录 + 全局关键词检索，不递归全盘）。 */
    suspend fun findDuplicatesForFile(
        backend: CloudFileBackend,
        target: PanFile,
        currentLocation: String,
        providerLabel: String,
        fingerprintLabel: String,
    ): SingleFileDuplicateResult = withContext(Dispatchers.IO) {
        if (target.isFolder || target.size <= 0L) {
            return@withContext matchDuplicatesForFile(
                target = target,
                candidates = emptyList(),
                locationByParentId = emptyMap(),
                providerLabel = providerLabel,
                fingerprintLabel = fingerprintLabel,
            )
        }
        val candidates = LinkedHashMap<String, PanFile>()
        val notes = mutableListOf<String>()
        var truncated = false

        // 1. 先检查同目录兄弟文件，避免搜索索引延迟漏报
        try {
            val siblings = backend.listAll(target.parentId.ifBlank { "0" }, maxPages = 5, maxEntries = 1000)
            siblings.forEach { if (!it.isFolder && it.id != target.id) candidates[it.id] = it }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            notes += "同目录读取未完成：${err.message ?: "请重试"}"
        }

        // 2. 通过云盘全局关键词搜索查找跨目录副本
        val keywords = buildDuplicateSearchKeywords(target.name)
        var searchSucceeded = false
        for (kw in keywords) {
            currentCoroutineContext().ensureActive()
            var page = 1
            while (page <= 3) {
                currentCoroutineContext().ensureActive()
                try {
                    val resp = backend.list(
                        parentId = "0",
                        page = page,
                        keyword = kw,
                    )
                    searchSucceeded = true
                    resp.files.forEach { if (!it.isFolder && it.id != target.id) candidates[it.id] = it }
                    if (!resp.hasMore) break
                    if (page == 3) truncated = true
                    page += 1
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    notes += "关键词「$kw」检索失败：${err.message ?: "网络异常"}"
                    break
                }
            }
        }
        if (!searchSucceeded && notes.isNotEmpty() && candidates.isEmpty()) {
            return@withContext SingleFileDuplicateResult(
                providerLabel = providerLabel,
                fingerprintLabel = fingerprintLabel,
                exactMatches = emptyList(),
                suspectedMatches = emptyList(),
                scannedCandidates = 0,
                truncated = true,
                errorNote = notes.joinToString("；"),
            )
        }

        // 3. 仅对实际命中的候选文件补查父目录名称，避免多余请求
        val targetHash = target.etag.trim().lowercase(Locale.ROOT)
        val targetName = target.name.trim().lowercase(Locale.ROOT)
        val matchedParentIds = candidates.values
            .filter {
                !it.trashed && it.size == target.size && (
                    (targetHash.isNotEmpty() && it.etag.trim().lowercase(Locale.ROOT) == targetHash) ||
                        ((targetHash.isEmpty() || it.etag.isBlank()) && it.name.trim().lowercase(Locale.ROOT) == targetName)
                    )
            }
            .map { it.parentId.ifBlank { "0" } }
            .distinct()
            .take(20)

        val locationMap = HashMap<String, String>()
        locationMap["0"] = "根目录"
        val cleanCurrentLoc = currentLocation.trim().ifBlank { "当前目录" }
        if (target.parentId.isNotBlank()) locationMap[target.parentId] = cleanCurrentLoc
        for (pid in matchedParentIds) {
            if (pid in locationMap) continue
            currentCoroutineContext().ensureActive()
            runCatching { backend.info(pid) }.getOrNull()?.name?.takeIf { it.isNotBlank() }?.let {
                locationMap[pid] = it
            }
        }

        matchDuplicatesForFile(
            target = target,
            candidates = candidates.values.toList(),
            locationByParentId = locationMap,
            providerLabel = providerLabel,
            fingerprintLabel = fingerprintLabel,
            scannedCandidates = candidates.size,
            truncated = truncated,
            errorNote = notes.distinct().joinToString("；"),
        )
    }

    private fun joinPath(parent: String, childName: String): String =
        if (parent.isEmpty()) childName else "$parent/$childName"
}
