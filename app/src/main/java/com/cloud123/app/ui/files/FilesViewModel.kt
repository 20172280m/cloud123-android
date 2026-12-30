package com.cloud123.app.ui.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.core.BrowserPrefs
import com.cloud123.app.ui.userMessage
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.data.FileApi
import com.cloud123.app.data.FolderSizeStore
import com.cloud123.app.data.StorageCleanupScanner
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.model.rootCrumb
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class FileDisplayMode { LIST, TILE }

/** 目录切换方向，用于让进入/返回目录使用相反的过渡动画。 */
enum class FolderNavigationDirection { NONE, FORWARD, BACKWARD }

/** 只根据层级变化推导导航方向，避免 UI 在异步加载时自行猜测方向。 */
internal fun folderNavigationDirection(
    previous: List<Crumb>,
    next: List<Crumb>,
): FolderNavigationDirection = when {
    next.size > previous.size -> FolderNavigationDirection.FORWARD
    next.size < previous.size -> FolderNavigationDirection.BACKWARD
    else -> FolderNavigationDirection.NONE
}

/** 规范化目标面包屑：始终以「根目录(0)」开头，并去掉空白或重复层级。 */
internal fun normalizeTargetCrumbs(crumbs: List<Crumb>): List<Crumb> {
    val result = mutableListOf(rootCrumb())
    val seen = HashSet<String>().apply { add("0") }
    for (c in crumbs) {
        val id = c.id.trim()
        if (id.isEmpty() || id == "0" || !seen.add(id)) continue
        result += Crumb(id, c.name.trim().ifBlank { id })
    }
    return result
}

data class FilesUiState(
    val crumbs: List<Crumb> = listOf(rootCrumb()),
    val files: List<PanFile> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String = "",
    val paginationError: String = "",
    val sortKey: SortKey = SortKey.MODIFIED,
    val ascending: Boolean = false,
    val filter: FileTypeFilter? = null,
    val displayMode: FileDisplayMode = FileDisplayMode.LIST,
    val keyword: String = "",
    val busy: Boolean = false,
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    /** 目录切换期间锁住旧页面，避免快速连点把请求和内容错位。 */
    val navigationPending: Boolean = false,
    val navigationDirection: FolderNavigationDirection = FolderNavigationDirection.NONE,
)

class FilesViewModel(
    private val api: com.cloud123.app.data.CloudFileBackend,
    private val isolatedRoot: Crumb? = null,
) : ViewModel() {
    var state by mutableStateOf(FilesUiState())
        private set

    private val account = com.cloud123.app.core.AccountStorage.namespace
    private var starredParent: String? = null
    private var page = 1
    private var job: Job? = null
    private var moreJob: Job? = null
    private var resolveFolderJob: Job? = null
    private var generation = 0
    private val folderSizeSemaphore = Semaphore(3)
    private val folderSizePending = mutableSetOf<String>()
    private val folderSizeFailed = mutableMapOf<String, Long>()

    init {
        state = if (isolatedRoot != null) {
            require((isolatedRoot.id.toLongOrNull() ?: 0L) > 0L)
            FilesUiState(crumbs = listOf(isolatedRoot))
        } else {
            FilesUiState(
                crumbs = listOf(rootCrumb()),
                displayMode = if (BrowserPrefs.tiled(account)) FileDisplayMode.TILE else FileDisplayMode.LIST,
            )
        }
        restoreFolderSort(currentFolderId())
        load(reset = true, refreshing = false, preferCache = true)
    }

    // 首页会在覆盖页关闭后重新组合。消费记录随目录状态保存在 ViewModel 中。
    private var handledRefresh = 0
    private var handledUploads = 0
    private var handledOrganize = 0
    private var handledTop = 0

    fun consumeUpdates(refresh: Int, uploads: Int, organized: Int) {
        if (organized != handledOrganize) {
            handledOrganize = organized
            if (organized > 0) exitSelection()
        }
        val changed = (refresh > 0 && refresh != handledRefresh) || (uploads > 0 && uploads != handledUploads)
        handledRefresh = refresh
        handledUploads = uploads
        if (changed) silentReload()
    }

    fun consumeTopRequest(request: Int): Boolean {
        if (request == handledTop) return false
        handledTop = request
        return request > 0
    }

    fun reload() {
        FolderListingStore.cache.invalidate(listingKey(state))
        folderSizeFailed.clear()
        load(reset = true, refreshing = false)
    }

    fun refresh() {
        FolderListingStore.cache.invalidate(listingKey(state))
        invalidateVisibleFolderSizes()
        folderSizeFailed.clear()
        load(reset = true, refreshing = true)
    }

    /** 切换目录时暂留上一页直到新目录返回，避免空白闪烁；点击由 UI 导航遮罩拦截。 */
    private fun navigate() = load(reset = true, refreshing = false, preferCache = true)

    fun loadMore(retry: Boolean = false) {
        val current = state
        if (current.loading || current.loadingMore || current.refreshing || !current.hasMore ||
            current.error.isNotBlank() || job?.isActive == true ||
            (current.paginationError.isNotEmpty() && !retry)
        ) return
        state = current.copy(loadingMore = true, paginationError = "")
        val token = generation
        val parentId = currentFolderId()
        val requestedPage = page
        moreJob = viewModelScope.launch {
            runCatching { api.list(parentId, requestedPage, current.sortKey, current.ascending, current.filter, current.keyword) }
                .onSuccess { result ->
                    if (token != generation) return@onSuccess
                    val withSizes = result.files.map { file ->
                        if (!file.isFolder) file else {
                            val cached = FolderSizeStore.get(file.id, account)
                            val counts = FolderSizeStore.counts(file.id, account)
                            if (cached != null) {
                                file.copy(
                                    folderSize = cached,
                                    folderFileCount = counts?.first,
                                    folderDirCount = counts?.second,
                                )
                            } else {
                                file
                            }
                        }
                    }
                    val merged = try {
                        com.cloud123.app.data.FilePagination.append(
                            state.files,
                            result.copy(files = withSizes),
                            requestedPage,
                        )
                    } catch (error: IllegalArgumentException) {
                        state = state.copy(loadingMore = false, hasMore = true, paginationError = messageOf(error))
                        return@onSuccess
                    }
                    page = result.nextPage
                    state = state.copy(
                        files = merged,
                        hasMore = result.hasMore,
                        loadingMore = false,
                        paginationError = "",
                    )
                    FolderListingStore.cache.put(
                        listingKey(current),
                        FolderListingCache.Snapshot(merged, state.hasMore, page),
                    )
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (token != generation) return@onFailure
                    state = state.copy(loadingMore = false, paginationError = messageOf(error))
                }
        }
    }

    fun open(file: PanFile) {
        if (!file.isFolder) return
        resolveFolderJob?.cancel()
        // 目录切换时由 FilesScreen 的透明拦截层吸收点击；这里再做一次保护，
        // 防止同一帧内的连续点击重复推进面包屑。
        if (state.navigationPending || file.id == currentFolderId()) return
        if (isolatedRoot != null && ((file.id.toLongOrNull() ?: 0L) <= 0L ||
                state.files.none { it.id == file.id && it.isFolder } || state.crumbs.any { it.id == file.id })) return
        saveFolderSort()
        val nextCrumbs = state.crumbs + Crumb(file.id, file.name)
        if (state.filter == FileTypeFilter.STARRED) starredParent = currentFolderId()
        state = state.copy(
            crumbs = nextCrumbs,
            filter = state.filter.takeUnless { it == FileTypeFilter.STARRED },
            navigationPending = true,
            navigationDirection = folderNavigationDirection(state.crumbs, nextCrumbs),
        )
        restoreFolderSort(file.id)
        navigate()
    }

    /** 直接按完整面包屑跳转到任意目录（用于查重结果/文件属性页「位置」直达目录）。 */
    fun navigateToCrumbs(targetCrumbs: List<Crumb>) {
        if (isolatedRoot != null) return
        resolveFolderJob?.cancel()
        starredParent = null
        val normalized = normalizeTargetCrumbs(targetCrumbs)
        val targetId = normalized.last().id
        if (targetId == currentFolderId() && normalized == state.crumbs && state.filter == null) return
        saveFolderSort()
        val previousCrumbs = state.crumbs
        state = state.copy(
            crumbs = normalized,
            filter = null,
            navigationPending = true,
            navigationDirection = folderNavigationDirection(previousCrumbs, normalized),
        )
        restoreFolderSort(targetId)
        navigate()
    }

    /** 按目录 ID（及可选预解析面包屑）直接跳入目标目录；缺少祖先链时自动补齐。 */
    fun openFolderById(target: FolderNavigationTarget) {
        if (isolatedRoot != null) return
        val cleanId = target.folderId.trim().ifBlank { "0" }
        if (cleanId == "0") {
            navigateToCrumbs(listOf(rootCrumb()))
            return
        }
        val normalizedPre = normalizeTargetCrumbs(target.crumbs)
        if (normalizedPre.last().id == cleanId) {
            navigateToCrumbs(normalizedPre)
            return
        }
        val existingIdx = state.crumbs.indexOfFirst { it.id == cleanId }
        if (existingIdx >= 0) {
            navigateToCrumbs(state.crumbs.take(existingIdx + 1))
            return
        }
        resolveFolderJob?.cancel()
        resolveFolderJob = viewModelScope.launch {
            val resolved = StorageCleanupScanner.resolveFolderCrumbs(
                backend = api,
                folderId = cleanId,
                fallbackName = target.folderName,
            )
            navigateToCrumbs(resolved)
        }
    }

    fun jumpTo(index: Int) {
        if (state.navigationPending || index < 0 || index >= state.crumbs.size - 1) return
        resolveFolderJob?.cancel()
        saveFolderSort()
        val previousCrumbs = state.crumbs
        val target = state.crumbs[index]
        val nextCrumbs = state.crumbs.take(index + 1)
        state = state.copy(
            crumbs = nextCrumbs,
            filter = if (target.id == starredParent) FileTypeFilter.STARRED else state.filter,
            navigationPending = true,
            navigationDirection = folderNavigationDirection(previousCrumbs, nextCrumbs),
        )
        restoreFolderSort(target.id)
        navigate()
    }

    fun back(): Boolean {
        if (state.navigationPending || state.crumbs.size <= 1) return false
        resolveFolderJob?.cancel()
        saveFolderSort()
        val previousCrumbs = state.crumbs
        val target = state.crumbs[state.crumbs.size - 2]
        val nextCrumbs = state.crumbs.dropLast(1)
        state = state.copy(
            crumbs = nextCrumbs,
            filter = if (target.id == starredParent) FileTypeFilter.STARRED else state.filter,
            navigationPending = true,
            navigationDirection = folderNavigationDirection(previousCrumbs, nextCrumbs),
        )
        restoreFolderSort(target.id)
        navigate()
        return true
    }

    fun setSort(key: SortKey, ascending: Boolean) {
        if (key == state.sortKey && ascending == state.ascending) return
        state = state.copy(sortKey = key, ascending = ascending, files = emptyList(), hasMore = false, paginationError = "")
        saveFolderSort()
        FolderListingStore.cache.invalidate(listingKey(state))
        load(reset = true, refreshing = false)
    }

    private fun saveFolderSort() {
        if (isolatedRoot == null) BrowserPrefs.saveSort(currentFolderId(), state.sortKey, state.ascending, account)
    }

    private fun restoreFolderSort(folderId: String) {
        if (isolatedRoot != null) return
        val saved = BrowserPrefs.sort(folderId, account) ?: (SortKey.MODIFIED to false)
        state = state.copy(sortKey = saved.first, ascending = saved.second)
    }

    fun openFilteredView(filter: FileTypeFilter?) {
        if (isolatedRoot != null) return
        val provider = com.cloud123.app.core.AccountStorage.provider
        if (filter != null && !com.cloud123.app.model.ProviderFileFilters.supports(provider, filter)) return
        if (filter == null && state.filter == null && starredParent == null) return
        resolveFolderJob?.cancel()
        starredParent = null
        saveFolderSort()
        state = state.copy(crumbs = listOf(rootCrumb()), filter = filter, keyword = "", navigationPending = false)
        restoreFolderSort(currentFolderId())
        load(reset = true, refreshing = false, clear = true)
    }

    fun setFilter(filter: FileTypeFilter?) {
        if (filter == state.filter) return
        val provider = com.cloud123.app.core.AccountStorage.provider
        if (filter != null && !com.cloud123.app.model.ProviderFileFilters.supports(provider, filter)) return
        if (state.filter == FileTypeFilter.STARRED) starredParent = null
        state = state.copy(filter = filter)
        FolderListingStore.cache.invalidate(listingKey(state))
        load(reset = true, refreshing = false, clear = true)
    }

    fun toggleDisplayMode() {
        if (isolatedRoot == null) BrowserPrefs.saveTiled(state.displayMode == FileDisplayMode.LIST, account)
        state = state.copy(
            displayMode = if (state.displayMode == FileDisplayMode.LIST) FileDisplayMode.TILE else FileDisplayMode.LIST,
        )
    }

    fun dismissError() {
        state = state.copy(error = "")
    }

    // ---- 多选 ----

    fun enterSelection(file: PanFile) {
        state = state.copy(selectionMode = true, selectedIds = setOf(file.id))
    }

    /** 拖动框选：只加选，不取消已选项。 */
    fun select(file: PanFile) {
        if (file.id in state.selectedIds) return
        state = state.copy(selectionMode = true, selectedIds = state.selectedIds + file.id)
    }

    fun toggleSelection(file: PanFile) {
        val next = if (file.id in state.selectedIds) state.selectedIds - file.id else state.selectedIds + file.id
        state = state.copy(selectionMode = next.isNotEmpty(), selectedIds = next)
    }

    fun selectAll() {
        state = state.copy(selectionMode = true, selectedIds = state.files.map { it.id }.toSet())
    }

    fun toggleSelectAll() {
        if (state.files.isNotEmpty() && state.selectedIds.size == state.files.size) exitSelection()
        else selectAll()
    }

    fun exitSelection() {
        state = state.copy(selectionMode = false, selectedIds = emptySet())
    }

    fun selectedFiles(): List<PanFile> = state.files.filter { it.id in state.selectedIds }

    fun trashSelected(onResult: (Result<Unit>) -> Unit) {
        val ids = state.selectedIds.toList()
        if (ids.isEmpty()) return
        runAction({ api.trash(ids) }) {
            if (it.isSuccess) state = state.copy(selectionMode = false, selectedIds = emptySet())
            onResult(it)
        }
    }

    fun moveSelected(targetParentId: String, onResult: (Result<Unit>) -> Unit) {
        val ids = state.selectedIds.toList()
        if (ids.isEmpty()) return
        runAction({ api.move(ids, targetParentId) }) {
            if (it.isSuccess) state = state.copy(selectionMode = false, selectedIds = emptySet())
            onResult(it)
        }
    }

    /** 新建文件夹；成功后静默刷新当前目录，新目录立即出现。 */
    fun createFolder(name: String, onResult: (Result<String>) -> Unit) {
        runAction({ api.mkdir(currentFolderId(), name) }, onResult)
    }

    fun rename(file: PanFile, name: String, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.rename(file.id, name) }, onResult)
    }

    fun trash(file: PanFile, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.trash(file.id) }, onResult)
    }

    fun move(file: PanFile, targetParentId: String, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.move(listOf(file.id), targetParentId) }, onResult)
    }

    fun copy(file: PanFile, targetParentId: String, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.copyBatch(listOf(file), targetParentId) }, onResult)
    }

    fun moveMany(files: List<PanFile>, targetParentId: String, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.move(files.map { it.id }, targetParentId) }, onResult)
    }

    fun copyMany(files: List<PanFile>, targetParentId: String, onResult: (Result<Unit>) -> Unit) {
        runAction({ api.copyBatch(files, targetParentId) }, onResult)
    }

    private fun <T> runAction(block: suspend () -> T, onResult: (Result<T>) -> Unit) {
        if (state.busy) return
        state = state.copy(busy = true)
        viewModelScope.launch {
            try {
                val result = try { Result.success(block()) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (error: Exception) { Result.failure(error) }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (result.isSuccess) silentReload()
                onResult(result)
            } finally { state = state.copy(busy = false) }
        }
    }

    /** 不显示下拉指示、不清空列表的刷新，用于写操作后的回填。 */
    fun refreshSilently() = silentReload()

    private fun silentReload() {
        FolderListingStore.cache.invalidateAccount(account)
        invalidateVisibleFolderSizes()
        folderSizeFailed.clear()
        load(reset = true, refreshing = false, silent = true)
    }

    private fun invalidateVisibleFolderSizes() {
        val ids = buildSet {
            state.crumbs.forEach { if (it.id != "0") add(it.id) }
            state.files.forEach { if (it.isFolder) add(it.id) }
        }
        FolderSizeStore.removeAll(ids, account)
    }

    private fun currentFolderId(): String = state.crumbs.last().id

    private fun load(
        reset: Boolean,
        refreshing: Boolean,
        silent: Boolean = false,
        clear: Boolean = false,
        preferCache: Boolean = false,
    ) {
        generation++
        moreJob?.cancel()
        job?.cancel()
        if (isolatedRoot == null) BrowserPrefs.saveCrumbs(state.crumbs, account)
        val snapshot = state
        // 必须在启动协程前固定目录。快速进入/返回时 state 可能已经指向新目录，
        // 不能让旧请求读取到新目录 ID。
        val requestedFolderId = snapshot.crumbs.lastOrNull()?.id ?: "0"
        page = 1
        state = snapshot.copy(
            files = if (clear) emptyList() else snapshot.files,
            selectionMode = !clear && !snapshot.navigationPending && snapshot.selectionMode,
            selectedIds = if (clear || snapshot.navigationPending) emptySet() else snapshot.selectedIds,
            hasMore = if (clear || snapshot.navigationPending) false else snapshot.hasMore,
            loading = !refreshing && !silent,
            refreshing = refreshing,
            loadingMore = false,
            paginationError = "",
            error = "",
        )
        val token = generation
        val key = listingKey(snapshot)
        if (preferCache) {
            val cached = FolderListingStore.cache.get(key)
            if (cached != null) {
                page = cached.nextPage
                val ids = cached.files.map { it.id }.toSet()
                val kept = state.selectedIds.intersect(ids)
                state = state.copy(
                    files = applyCachedFolderSizes(cached.files),
                    hasMore = cached.hasMore,
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    navigationPending = false,
                    selectedIds = kept,
                    selectionMode = state.selectionMode && kept.isNotEmpty(),
                )
                return
            }
        }
        job = viewModelScope.launch {
            runCatching {
                api.list(
                    parentId = requestedFolderId,
                    page = 1,
                    sortKey = snapshot.sortKey,
                    ascending = snapshot.ascending,
                    filter = snapshot.filter,
                    keyword = snapshot.keyword,
                )
            }.onSuccess { result: FilePage ->
                if (token != generation) return@onSuccess
                page = result.nextPage
                val ids = result.files.map { it.id }.toSet()
                val kept = state.selectedIds.intersect(ids)
                val withSizes = applyCachedFolderSizes(result.files)
                FolderListingStore.cache.put(
                    key,
                    FolderListingCache.Snapshot(result.files, result.hasMore, result.nextPage),
                )
                state = state.copy(
                    files = withSizes,
                    hasMore = result.hasMore,
                    loading = false,
                    refreshing = false,
                    navigationPending = false,
                    selectedIds = kept,
                    selectionMode = state.selectionMode && kept.isNotEmpty(),
                )
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (token != generation) return@onFailure
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    navigationPending = false,
                    files = if (snapshot.navigationPending) emptyList() else state.files,
                    hasMore = if (snapshot.navigationPending) false else state.hasMore,
                    error = messageOf(error),
                )
            }
        }
    }

    private fun listingKey(value: FilesUiState) = FolderListingCache.Key(
        account = account,
        folderId = value.crumbs.lastOrNull()?.id ?: "0",
        sortKey = value.sortKey,
        ascending = value.ascending,
        filter = value.filter,
        keyword = value.keyword,
    )

    private fun applyCachedFolderSizes(files: List<PanFile>): List<PanFile> = files.map { file ->
        if (!file.isFolder) file else {
            val cached = FolderSizeStore.get(file.id, account)
            val counts = if (cached != null) FolderSizeStore.counts(file.id, account) else null
            if (cached != null) file.copy(
                folderSize = cached,
                folderFileCount = counts?.first ?: file.folderFileCount,
                folderDirCount = counts?.second ?: file.folderDirCount,
            ) else file
        }
    }

    /** 列表行懒统计文件夹递归大小：持久化缓存优先（不主动过期），仅手动刷新或无缓存时再请求接口。 */
    fun requestFolderSize(file: PanFile) {
        if (!file.isFolder) return
        val cached = FolderSizeStore.get(file.id, account)
        if (cached != null) {
            val counts = FolderSizeStore.counts(file.id, account)
            val nextFiles = counts?.first ?: file.folderFileCount
            val nextDirs = counts?.second ?: file.folderDirCount
            if (file.folderSize != cached || file.folderFileCount != nextFiles || file.folderDirCount != nextDirs) {
                applyFolderStats(file.id, cached, nextFiles, nextDirs)
            }
            return
        }
        val failedAt = folderSizeFailed[file.id]
        val failureAge = failedAt?.let { System.currentTimeMillis() - it }
        if (file.id in folderSizePending ||
            failureAge?.let { it >= 0 && it < FolderSizeStore.FAILURE_RETRY_MILLIS } == true
        ) {
            return
        }
        folderSizeFailed.remove(file.id)
        folderSizePending += file.id
        viewModelScope.launch {
            try {
                folderSizeSemaphore.withPermit {
                    runCatching { api.folderStats(file.id) }
                        .onSuccess { stats ->
                            if (account != com.cloud123.app.core.AccountStorage.namespace) return@onSuccess
                            folderSizeFailed.remove(file.id)
                            FolderSizeStore.put(file.id, stats.size, stats.files, stats.dirs, account)
                            applyFolderStats(file.id, stats.size, stats.files, stats.dirs)
                        }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; folderSizeFailed[file.id] = System.currentTimeMillis() }
                }
            } finally { folderSizePending -= file.id }
        }
    }

    private fun applyFolderStats(fileId: String, size: Long, files: Long?, dirs: Long?) {
        state = state.copy(
            files = state.files.map {
                if (it.id == fileId) {
                    it.copy(folderSize = size, folderFileCount = files, folderDirCount = dirs)
                } else {
                    it
                }
            },
        )
    }

    private fun messageOf(error: Throwable): String {
        if (error is AuthExpiredException) return ""
        return error.userMessage("加载失败，请重试")
    }
}
