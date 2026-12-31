package com.cloud123.app.data

import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class IncrementalShareExpiredException(message: String) : Exception(message)

/** 同一分享父目录 -> 同一目标网盘目录的一批新增待转存项。 */
data class IncrementalDiffBatch(
    val shareParentDirId: String,
    val targetParentDirId: String,
    val relativeDirPath: String,
    val items: List<SharedLinkFile>,
)

data class IncrementalSharePlan(
    val link: SavedShareLink,
    val info: SharedLinkInfo,
    val batches: List<IncrementalDiffBatch>,
    val skippedCount: Int,
    val scannedDirs: Int,
    val truncated: Boolean = false,
) {
    val missingCount: Int get() = batches.sumOf { it.items.size }
    val missingFolderCount: Int get() = batches.sumOf { b -> b.items.count { it.isFolder } }
    val missingFileCount: Int get() = batches.sumOf { b -> b.items.count { !it.isFolder } }

    fun previewEntries(limit: Int = 50): List<Pair<String, SharedLinkFile>> {
        val result = ArrayList<Pair<String, SharedLinkFile>>(minOf(missingCount, limit))
        for (batch in batches) {
            for (item in batch.items) {
                if (result.size >= limit) return result
                val path = if (batch.relativeDirPath.isBlank()) item.name else "${batch.relativeDirPath}/${item.name}"
                result += path to item
            }
        }
        return result
    }
}

data class IncrementalSyncProgress(
    val stage: String,
    val scannedDirs: Int = 0,
    val savedCount: Int = 0,
    val totalToSave: Int = 0,
    val currentName: String = "",
)

data class IncrementalSyncResult(
    val plan: IncrementalSharePlan,
    val savedCount: Int,
    val asyncSubmittedCount: Int,
    val skippedCount: Int,
    val failedBatches: List<String> = emptyList(),
) {
    val totalAcceptedCount: Int get() = savedCount + asyncSubmittedCount
    val hasFailure: Boolean get() = failedBatches.isNotEmpty()

    fun summaryMessage(): String {
        val suffix = if (plan.truncated) "（目录较深已截断部分层级）" else ""
        return when {
            plan.missingCount == 0 ->
                "已是最新，无新增内容（已有 $skippedCount 项）$suffix"
            hasFailure && totalAcceptedCount == 0 ->
                "增量转存失败：${failedBatches.first()}$suffix"
            hasFailure ->
                "已转存 $totalAcceptedCount 项，${failedBatches.size} 批失败（${failedBatches.first()}）$suffix"
            asyncSubmittedCount > 0 && savedCount > 0 ->
                "已转存 $savedCount 项，另有 $asyncSubmittedCount 项已提交后台转存$suffix"
            asyncSubmittedCount > 0 ->
                "已提交 $asyncSubmittedCount 项后台转存，请稍后刷新目标目录确认$suffix"
            else ->
                "已增量转存 $savedCount 项（跳过已有 $skippedCount 项）$suffix"
        }
    }
}

/**
 * 夸克 / 光鸭 / PikPak / 百度 通用已存链接增量比对与转存引擎：
 * - 按目标网盘实际文件树逐层递归比对，不依赖本地历史快照，避免漏存或重复建副本；
 * - 目标端尚不存在的新子目录整目录转存（单次 API 省配额），目标端已存在的同名目录自动下钻仅转存缺失子项；
 * - 冷启动后自动沿 sourcePathIds 预热百度路径表与 PikPak 祖先链；
 * - 按单目录分组并按 50 项切片提交，兼容夸克/百度单次转存上限与父目录令牌约束。
 */
/** 单项增量转存条目（供「转存 → 有更新」逐条展示与单项云端转存）。 */
data class IncrementalPendingItem(
    val linkId: String,
    val batch: IncrementalDiffBatch,
    val file: SharedLinkFile,
    val relativePath: String,
) {
    val key: String get() = "$linkId|${batch.targetParentDirId}|${file.id}"
}

/** 单个已存链接的最近一次增量检测快照。 */
data class SavedLinkUpdateSnapshot(
    val linkId: String,
    val checkedAt: Long,
    val plan: IncrementalSharePlan? = null,
    val savedItemKeys: Set<String> = emptySet(),
    val error: String = "",
    val expired: Boolean = false,
) {
    val pendingItems: List<IncrementalPendingItem>
        get() = plan?.batches?.flatMap { batch ->
            batch.items.map { item ->
                val rel = if (batch.relativeDirPath.isBlank()) item.name else "${batch.relativeDirPath}/${item.name}"
                IncrementalPendingItem(linkId = linkId, batch = batch, file = item, relativePath = rel)
            }
        }.orEmpty()

    val remainingCount: Int
        get() = pendingItems.count { it.key !in savedItemKeys }
}

/** 会话级增量检测与云端历史缓存：让首页「转存」卡片与独立「转存」页共享最新云端数据与更新状态。 */
class SavedShareUpdateCache {
    private val lock = Any()
    private val _snapshots = MutableStateFlow<Map<String, SavedLinkUpdateSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<String, SavedLinkUpdateSnapshot>> = _snapshots.asStateFlow()

    private val _cloudTransferred = MutableStateFlow<Map<CloudProvider, List<SavedTransferItem>>>(emptyMap())
    val cloudTransferred: StateFlow<Map<CloudProvider, List<SavedTransferItem>>> = _cloudTransferred.asStateFlow()

    private val _cloudSyncing = MutableStateFlow<Set<CloudProvider>>(emptySet())
    val cloudSyncing: StateFlow<Set<CloudProvider>> = _cloudSyncing.asStateFlow()

    private val cloudFetchedAt = ConcurrentHashMap<String, Long>()

    fun get(linkId: String): SavedLinkUpdateSnapshot? = _snapshots.value[linkId]

    fun cloudTransferredFor(provider: CloudProvider): List<SavedTransferItem> =
        _cloudTransferred.value[provider].orEmpty()

    fun isCloudCacheFresh(account: String, provider: CloudProvider, ttlMs: Long = CLOUD_CACHE_TTL_MS): Boolean {
        val ts = cloudFetchedAt["$account|${provider.id}"] ?: return false
        return System.currentTimeMillis() - ts < ttlMs
    }

    fun markCloudFetched(account: String, provider: CloudProvider, now: Long = System.currentTimeMillis()) {
        cloudFetchedAt["$account|${provider.id}"] = now
    }

    fun setCloudSyncing(provider: CloudProvider, syncing: Boolean) = synchronized(lock) {
        val cur = _cloudSyncing.value
        _cloudSyncing.value = if (syncing) cur + provider else cur - provider
    }

    fun putCloudTransferred(provider: CloudProvider, items: List<SavedTransferItem>) = synchronized(lock) {
        val next = _cloudTransferred.value.toMutableMap()
        next[provider] = items
        _cloudTransferred.value = next
    }

    fun putPlan(plan: IncrementalSharePlan, checkedAt: Long = System.currentTimeMillis()) = synchronized(lock) {
        val next = _snapshots.value.toMutableMap()
        next[plan.link.id] = SavedLinkUpdateSnapshot(
            linkId = plan.link.id,
            checkedAt = checkedAt,
            plan = plan,
            savedItemKeys = emptySet(),
        )
        _snapshots.value = next
    }

    /** 用云端直出的更新文件列表预填充快照（不覆盖刚跑过本地递归比对的结果，除非 force=true）。 */
    fun seedFromCloudUpdate(
        link: SavedShareLink,
        cloud: CloudShareUpdateRecord,
        force: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val existing = _snapshots.value[link.id]
        if (!force && existing != null && (existing.plan != null && existing.plan.scannedDirs > 0)) {
            return@synchronized
        }
        val next = _snapshots.value.toMutableMap()
        if (cloud.expired) {
            next[link.id] = SavedLinkUpdateSnapshot(
                linkId = link.id,
                checkedAt = now,
                plan = null,
                error = cloud.expiration.ifBlank { "分享链接已失效" },
                expired = true,
            )
        } else if (cloud.updateFiles.isNotEmpty()) {
            val info = SharedLinkInfo(
                shareName = cloud.title.ifBlank { link.title },
                sharerName = cloud.sharerName.ifBlank { link.sharerName },
                sharerAvatar = "",
                hasPwd = false,
                expired = false,
                expiration = cloud.expiration.ifBlank { link.expiration },
            )
            val batch = IncrementalDiffBatch(
                shareParentDirId = link.sourceDirId,
                targetParentDirId = link.targetFolderId,
                relativeDirPath = "",
                items = cloud.updateFiles,
            )
            next[link.id] = SavedLinkUpdateSnapshot(
                linkId = link.id,
                checkedAt = now,
                plan = IncrementalSharePlan(
                    link = link,
                    info = info,
                    batches = listOf(batch),
                    skippedCount = 0,
                    scannedDirs = 0,
                ),
                savedItemKeys = emptySet(),
            )
        }
        _snapshots.value = next
    }

    fun putError(linkId: String, message: String, expired: Boolean, checkedAt: Long = System.currentTimeMillis()) = synchronized(lock) {
        val next = _snapshots.value.toMutableMap()
        next[linkId] = SavedLinkUpdateSnapshot(
            linkId = linkId,
            checkedAt = checkedAt,
            plan = null,
            error = message,
            expired = expired,
        )
        _snapshots.value = next
    }

    fun markItemSaved(linkId: String, itemKey: String) = synchronized(lock) {
        val existing = _snapshots.value[linkId] ?: return@synchronized
        val next = _snapshots.value.toMutableMap()
        next[linkId] = existing.copy(savedItemKeys = existing.savedItemKeys + itemKey)
        _snapshots.value = next
    }

    fun markAllSaved(linkId: String) = synchronized(lock) {
        val existing = _snapshots.value[linkId] ?: return@synchronized
        val allKeys = existing.pendingItems.mapTo(HashSet()) { it.key }
        val next = _snapshots.value.toMutableMap()
        next[linkId] = existing.copy(savedItemKeys = existing.savedItemKeys + allKeys)
        _snapshots.value = next
    }

    fun remove(linkId: String) = synchronized(lock) {
        if (linkId !in _snapshots.value) return@synchronized
        val next = _snapshots.value.toMutableMap()
        next.remove(linkId)
        _snapshots.value = next
    }

    fun clear() = synchronized(lock) {
        _snapshots.value = emptyMap()
        _cloudTransferred.value = emptyMap()
        _cloudSyncing.value = emptySet()
        cloudFetchedAt.clear()
    }

    companion object {
        const val CLOUD_CACHE_TTL_MS = 3 * 60_000L
    }
}

data class CloudHistoryRefreshResult(
    val transferredCount: Int = 0,
    val shareUpdatesCount: Int = 0,
    val error: String = "",
)

data class IncrementalSingleSaveResult(
    val asyncSubmitted: Boolean,
)

class IncrementalShareSync(
    private val sharedLinksFor: (CloudProvider) -> CloudSharedLinkBackend,
    private val filesFor: (CloudProvider) -> CloudFileBackend,
) {
    val updateCache = SavedShareUpdateCache()
    private data class DirPair(
        val shareDirId: String,
        val targetDirId: String,
        val relPath: String,
        val depth: Int,
        val filterNames: Set<String>?,
    )

    suspend fun plan(
        link: SavedShareLink,
        onProgress: (IncrementalSyncProgress) -> Unit = {},
    ): IncrementalSharePlan {
        require(link.provider.supportsIncrementalShareSave()) {
            "${link.provider.displayName}暂不支持已存链接增量转存"
        }
        val sharedLinks = sharedLinksFor(link.provider)
        val files = filesFor(link.provider)

        onProgress(IncrementalSyncProgress(stage = "正在检查分享状态…"))
        val info = sharedLinks.info(link.ref)
        if (info.expired) {
            throw IncrementalShareExpiredException("分享链接已失效或已取消")
        }
        if (info.hasPwd && link.sharePwd.isBlank()) {
            throw ApiException("该分享需要提取码，请打开链接输入提取码后再试")
        }

        // 预热冷启动后的分享子目录上下文（百度 folderPaths / PikPak ancestorByFolderId / 夸克 fileTokens）。
        if (link.sourceDirId != "0" && link.sourcePathIds.isNotEmpty()) {
            onProgress(IncrementalSyncProgress(stage = "正在定位分享来源目录…"))
            val chainParents = buildList {
                add("0")
                link.sourcePathIds.dropLast(1).forEach { id ->
                    if (id.isNotBlank() && id != "0") add(id)
                }
            }
            for (ancestorId in chainParents) {
                currentCoroutineContext().ensureActive()
                sharedLinks.listAll(link.ref, ancestorId)
            }
        }

        onProgress(IncrementalSyncProgress(stage = "正在读取目标目录…"))
        val rootTargetEntries = try {
            files.listAll(link.targetFolderId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (error: Exception) {
            throw ApiException("无法读取目标目录「${link.targetFolderLabel}」：${error.message ?: "目录可能已被删除"}")
        }

        val initialFilter = link.trackedItemNames
            .map(::normalizeEntryName)
            .filter(String::isNotEmpty)
            .toSet()
            .takeIf { it.isNotEmpty() }

        val queue = ArrayDeque<DirPair>()
        val visitedShareDirs = HashSet<String>()
        val batches = mutableListOf<IncrementalDiffBatch>()
        queue.addLast(
            DirPair(
                shareDirId = link.sourceDirId,
                targetDirId = link.targetFolderId,
                relPath = "",
                depth = 0,
                filterNames = initialFilter,
            ),
        )
        visitedShareDirs.add(link.sourceDirId)

        var scannedDirs = 0
        var skippedCount = 0
        var truncated = false

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (scannedDirs >= MAX_DIFF_DIRS) {
                truncated = true
                break
            }
            val pair = queue.removeFirst()
            scannedDirs++
            onProgress(
                IncrementalSyncProgress(
                    stage = "正在比对目录 ($scannedDirs)：${pair.relPath.ifBlank { "根目录" }}",
                    scannedDirs = scannedDirs,
                    currentName = pair.relPath.ifBlank { link.title },
                ),
            )

            val rawShareEntries = sharedLinks.listAll(link.ref, pair.shareDirId)
            val shareEntries = if (pair.filterNames != null) {
                rawShareEntries.filter { normalizeEntryName(it.name) in pair.filterNames }
            } else {
                rawShareEntries
            }

            val targetEntries = if (pair.depth == 0) {
                rootTargetEntries
            } else {
                files.listAll(pair.targetDirId)
            }

            val targetFoldersByName = LinkedHashMap<String, PanFile>()
            val targetFilesByName = HashSet<String>()
            val targetFileHashes = HashSet<Pair<String, Long>>()
            for (existing in targetEntries) {
                val key = normalizeEntryName(existing.name)
                if (existing.isFolder) {
                    targetFoldersByName.putIfAbsent(key, existing)
                } else {
                    targetFilesByName.add(key)
                    val hash = existing.etag.trim().lowercase(Locale.ROOT)
                    if (hash.length >= MIN_HASH_LEN && existing.size > 0L) {
                        targetFileHashes.add(hash to existing.size)
                    }
                }
            }

            val missingInDir = mutableListOf<SharedLinkFile>()
            for (shareItem in shareEntries) {
                val key = normalizeEntryName(shareItem.name)
                if (!shareItem.isFolder) {
                    val shareHash = shareItem.etag.trim().lowercase(Locale.ROOT)
                    val matchedByHash = shareHash.length >= MIN_HASH_LEN &&
                        shareItem.size > 0L &&
                        (shareHash to shareItem.size) in targetFileHashes
                    if (key in targetFilesByName || matchedByHash) {
                        skippedCount++
                    } else {
                        missingInDir += shareItem
                    }
                } else {
                    val existingTargetFolder = targetFoldersByName[key]
                    if (existingTargetFolder == null) {
                        // 目标端尚无该子目录，整目录转存即可，无需继续下钻枚举。
                        missingInDir += shareItem
                    } else if (pair.depth + 1 > MAX_DIFF_DEPTH) {
                        truncated = true
                    } else if (visitedShareDirs.add(shareItem.id)) {
                        val nextRel = if (pair.relPath.isBlank()) shareItem.name else "${pair.relPath}/${shareItem.name}"
                        queue.addLast(
                            DirPair(
                                shareDirId = shareItem.id,
                                targetDirId = existingTargetFolder.id,
                                relPath = nextRel,
                                depth = pair.depth + 1,
                                filterNames = null,
                            ),
                        )
                    }
                }
            }

            if (missingInDir.isNotEmpty()) {
                batches += IncrementalDiffBatch(
                    shareParentDirId = pair.shareDirId,
                    targetParentDirId = pair.targetDirId,
                    relativeDirPath = pair.relPath,
                    items = missingInDir,
                )
            }
        }

        return IncrementalSharePlan(
            link = link,
            info = info,
            batches = batches,
            skippedCount = skippedCount,
            scannedDirs = scannedDirs,
            truncated = truncated,
        )
    }

    suspend fun execute(
        plan: IncrementalSharePlan,
        account: String = AccountStorage.namespace,
        onProgress: (IncrementalSyncProgress) -> Unit = {},
    ): IncrementalSyncResult {
        if (plan.missingCount == 0) {
            return IncrementalSyncResult(
                plan = plan,
                savedCount = 0,
                asyncSubmittedCount = 0,
                skippedCount = plan.skippedCount,
            )
        }
        val sharedLinks = sharedLinksFor(plan.link.provider)
        val totalToSave = plan.missingCount
        var savedCount = 0
        var asyncSubmittedCount = 0
        val failedBatches = mutableListOf<String>()

        for (batch in plan.batches) {
            val chunks = batch.items.chunked(SAVE_CHUNK_SIZE)
            for (chunk in chunks) {
                currentCoroutineContext().ensureActive()
                val doneSoFar = savedCount + asyncSubmittedCount
                val label = chunk.firstOrNull()?.name.orEmpty()
                onProgress(
                    IncrementalSyncProgress(
                        stage = "正在增量转存 ${doneSoFar + 1}/$totalToSave：$label",
                        scannedDirs = plan.scannedDirs,
                        savedCount = doneSoFar,
                        totalToSave = totalToSave,
                        currentName = label,
                    ),
                )
                try {
                    val taskId = saveChunkWithTokenRecovery(
                        sharedLinks = sharedLinks,
                        link = plan.link,
                        batch = batch,
                        chunk = chunk,
                        account = account,
                    )
                    if (plan.link.provider == CloudProvider.BAIDU && taskId.isNotBlank()) {
                        // 百度大批量转存返回 task_id 表示已由服务端受理进入后台队列。
                        asyncSubmittedCount += chunk.size
                        sharedLinks.clearSavePending(plan.link.shareKey, account)
                    } else {
                        sharedLinks.awaitSave(taskId)
                        sharedLinks.clearSavePending(plan.link.shareKey, account)
                        savedCount += chunk.size
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (error: Exception) {
                    val location = batch.relativeDirPath.ifBlank { "根目录" }
                    failedBatches += "$location：${error.message ?: "转存失败"}"
                }
            }
        }

        return IncrementalSyncResult(
            plan = plan,
            savedCount = savedCount,
            asyncSubmittedCount = asyncSubmittedCount,
            skippedCount = plan.skippedCount,
            failedBatches = failedBatches,
        )
    }

    suspend fun sync(
        link: SavedShareLink,
        account: String = AccountStorage.namespace,
        onProgress: (IncrementalSyncProgress) -> Unit = {},
    ): IncrementalSyncResult {
        val diffPlan = plan(link, onProgress)
        return execute(diffPlan, account, onProgress)
    }

    /**
     * 统一从当前网盘云端同步历史「转存的内容」与「有更新分享链接」：
     * - 夸克：file/category(SAVE_AS_TOP_LAYER) + share/update_list
     * - 光鸭：get_restore_list + get_subscription_list
     * - PikPak：/drive/v1/events + /share_updates/v1/list_follow + /share_updates/v1/review
     * - 百度：/transfer/list + /share/subscribe(method=list&subscribe_type=1)
     */
    suspend fun refreshCloudHistory(
        provider: CloudProvider,
        store: SavedShareLinkStore,
        account: String = AccountStorage.namespace,
        force: Boolean = false,
    ): CloudHistoryRefreshResult {
        if (!provider.supportsIncrementalShareSave()) return CloudHistoryRefreshResult()
        if (!force && updateCache.isCloudCacheFresh(account, provider)) {
            return CloudHistoryRefreshResult(
                transferredCount = updateCache.cloudTransferredFor(provider).size,
            )
        }
        val backend = sharedLinksFor(provider)
        updateCache.setCloudSyncing(provider, true)
        try {
            var firstError = ""
            suspend fun loadTransferred(): List<CloudTransferredItem> {
                if (!backend.supportsCloudTransferredHistory) return emptyList()
                return try {
                    backend.fetchCloudTransferred(limit = 100)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (err: Exception) {
                    if (firstError.isBlank()) firstError = err.message.orEmpty()
                    emptyList()
                }
            }
            suspend fun loadUpdates(): List<CloudShareUpdateRecord> {
                return try {
                    backend.fetchCloudShareUpdates(limit = 100)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (err: Exception) {
                    if (firstError.isBlank()) firstError = err.message.orEmpty()
                    emptyList()
                }
            }
            // 百度与 PikPak 的「有更新」需借助转存历史关联目标目录/原分享链接，先拉转存再拉更新；夸克与光鸭直接并发。
            val (cloudTransferred, cloudUpdates) = if (provider == CloudProvider.BAIDU || provider == CloudProvider.PIKPAK) {
                val transferred = loadTransferred()
                val updates = loadUpdates()
                transferred to updates
            } else {
                coroutineScope {
                    val transferredDeferred = async { loadTransferred() }
                    val updatesDeferred = async { loadUpdates() }
                    transferredDeferred.await() to updatesDeferred.await()
                }
            }

            // 批量反查缺失目录名的父文件夹名称（最多 20 个唯一目录，避免把「网盘目录」占位文本展示给用户）。
            val unknownFolderIds = buildSet {
                cloudTransferred.forEach { item ->
                    if (item.targetFolderId.isNotBlank() && item.targetFolderId != "0" && item.targetFolderLabel == "网盘目录") {
                        add(item.targetFolderId)
                    }
                }
                cloudUpdates.forEach { rec ->
                    if (rec.targetFolderId.isNotBlank() && rec.targetFolderId != "0" && rec.targetFolderLabel == "网盘目录") {
                        add(rec.targetFolderId)
                    }
                }
            }.take(20)
            val resolvedFolderNames = if (unknownFolderIds.isNotEmpty()) {
                try {
                    filesFor(provider).filesByIds(unknownFolderIds)
                        .associate { it.id to it.name.trim() }
                        .filterValues { it.isNotEmpty() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (_: Exception) {
                    emptyMap()
                }
            } else {
                emptyMap()
            }

            val enrichedUpdates = if (resolvedFolderNames.isEmpty()) {
                cloudUpdates
            } else {
                cloudUpdates.map { rec ->
                    val realName = resolvedFolderNames[rec.targetFolderId]
                    if (realName != null && rec.targetFolderLabel == "网盘目录") {
                        rec.copy(targetFolderLabel = realName)
                    } else {
                        rec
                    }
                }
            }

            if (backend.supportsCloudTransferredHistory && (cloudTransferred.isNotEmpty() || firstError.isBlank())) {
                val mappedTransferred = cloudTransferred.map { item ->
                    val realLabel = if (item.targetFolderLabel == "网盘目录") {
                        resolvedFolderNames[item.targetFolderId] ?: item.targetFolderLabel
                    } else {
                        item.targetFolderLabel
                    }
                    SavedTransferItem(
                        id = "cloud_${provider.id}_${item.id}",
                        provider = provider,
                        name = item.name,
                        isFolder = item.isFolder,
                        size = item.size,
                        savedAt = item.savedAt,
                        targetFolderId = item.targetFolderId,
                        targetFolderLabel = realLabel,
                        etag = item.etag,
                        thumbnail = item.thumbnail,
                        fromCloud = true,
                    )
                }
                updateCache.putCloudTransferred(provider, mappedTransferred)
            }

            val mergedUpdates = if (enrichedUpdates.isNotEmpty()) {
                store.upsertCloudShareUpdates(provider, enrichedUpdates)
            } else {
                emptyList()
            }
            for ((savedLink, cloudRecord) in mergedUpdates) {
                updateCache.seedFromCloudUpdate(savedLink, cloudRecord, force = force)
            }
            updateCache.markCloudFetched(account, provider)
            return CloudHistoryRefreshResult(
                transferredCount = cloudTransferred.size,
                shareUpdatesCount = mergedUpdates.size,
                error = firstError,
            )
        } finally {
            updateCache.setCloudSyncing(provider, false)
        }
    }

    suspend fun deleteCloudShareUpdate(provider: CloudProvider, cloudRecordId: String) {
        if (cloudRecordId.isBlank() || !provider.supportsIncrementalShareSave()) return
        try {
            sharedLinksFor(provider).deleteCloudShareUpdate(cloudRecordId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 云端移除失败不阻塞本地移除
        }
    }

    /** 转存单个新增文件/文件夹到其精确目标子目录（供「转存 → 有更新」单行云按钮使用）。 */
    suspend fun saveSingleItem(
        link: SavedShareLink,
        batch: IncrementalDiffBatch,
        item: SharedLinkFile,
        account: String = AccountStorage.namespace,
    ): IncrementalSingleSaveResult {
        val sharedLinks = sharedLinksFor(link.provider)
        val taskId = saveChunkWithTokenRecovery(
            sharedLinks = sharedLinks,
            link = link,
            batch = batch,
            chunk = listOf(item),
            account = account,
        )
        return if (link.provider == CloudProvider.BAIDU && taskId.isNotBlank()) {
            sharedLinks.clearSavePending(link.shareKey, account)
            IncrementalSingleSaveResult(asyncSubmitted = true)
        } else {
            sharedLinks.awaitSave(taskId)
            sharedLinks.clearSavePending(link.shareKey, account)
            IncrementalSingleSaveResult(asyncSubmitted = false)
        }
    }

    private suspend fun saveChunkWithTokenRecovery(
        sharedLinks: CloudSharedLinkBackend,
        link: SavedShareLink,
        batch: IncrementalDiffBatch,
        chunk: List<SharedLinkFile>,
        account: String,
    ): String {
        return try {
            sharedLinks.save(link.ref, chunk, batch.targetParentDirId, account)
        } catch (error: ApiException) {
            // 夸克大规模扫描或先预览后执行时，若 fileToken 缓存被淘汰，重拉当前分享子目录一次后再重试。
            if (link.provider == CloudProvider.QUARK && error.message.orEmpty().contains("转存令牌")) {
                sharedLinks.listAll(link.ref, batch.shareParentDirId)
                sharedLinks.save(link.ref, chunk, batch.targetParentDirId, account)
            } else {
                throw error
            }
        }
    }

    companion object {
        const val MAX_DIFF_DEPTH = 16
        const val MAX_DIFF_DIRS = 200
        const val SAVE_CHUNK_SIZE = 50
        private const val MIN_HASH_LEN = 16

        internal fun normalizeEntryName(name: String): String =
            name.trim().lowercase(Locale.ROOT)
    }
}
