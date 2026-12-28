package com.cloud123.app.ui.trash

import com.cloud123.app.ui.userMessage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.data.FileApi
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal fun removeRestoredTrashItems(items: List<PanFile>, restoredIds: Collection<String>): List<PanFile> {
    if (restoredIds.isEmpty()) return items
    val restored = restoredIds.toSet()
    return items.filterNot { it.id in restored }
}

data class TrashUiState(
    val items: List<PanFile> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String = "",
    val paginationError: String = "",
    val filter: String = "",
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val busy: Boolean = false,
    val actionError: String = "",
) {
    val visibleItems: List<PanFile>
        get() = if (filter.isBlank()) items else items.filter { it.name.contains(filter, ignoreCase = true) }
    val allVisibleSelected: Boolean
        get() = visibleItems.isNotEmpty() && visibleItems.all { it.id in selectedIds }
}

/** 回收站：列表 / 还原 / 彻底删除 / 清空，选择集与文件页同口径。 */
class TrashViewModel(private val api: com.cloud123.app.data.CloudFileBackend) : ViewModel() {
    var state by mutableStateOf(TrashUiState())
        private set

    private var page = 1
    private var job: Job? = null
    private var moreJob: Job? = null
    private var generation = 0

    fun reload() = load(reset = true, refreshing = false)

    fun refresh() = load(reset = true, refreshing = true)

    fun loadMore(retry: Boolean = false) {
        val current = state
        if (current.loading || current.refreshing || current.loadingMore || current.error.isNotBlank() || !current.hasMore) return
        if (!retry && current.paginationError.isNotEmpty()) return
        val token = generation
        val requestedPage = page
        state = state.copy(loadingMore = true, paginationError = "")
        moreJob = viewModelScope.launch {
            try {
                val result = api.trashList(requestedPage)
                if (token != generation) return@launch
                val merged = com.cloud123.app.data.FilePagination.append(state.items, result, requestedPage)
                page = result.nextPage
                state = state.copy(items = merged, hasMore = result.hasMore, loadingMore = false, paginationError = "")
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (token == generation) {
                    state = state.copy(
                        loadingMore = false,
                        paginationError = error.userMessage("回收站分页失败，请重试"),
                    )
                }
            }
        }
    }

    fun setFilter(text: String) {
        state = state.copy(filter = text)
    }

    fun toggleSelection(file: PanFile) {
        val next = if (file.id in state.selectedIds) state.selectedIds - file.id else state.selectedIds + file.id
        state = state.copy(selectionMode = next.isNotEmpty(), selectedIds = next)
    }

    fun enterSelection(file: PanFile) {
        state = state.copy(selectionMode = true, selectedIds = setOf(file.id))
    }

    fun selectAll() {
        val visible = state.visibleItems.map { it.id }.toSet()
        if (visible.isEmpty()) return
        val allSelected = visible.all { it in state.selectedIds }
        val next = if (allSelected) state.selectedIds - visible else state.selectedIds + visible
        state = state.copy(selectionMode = next.isNotEmpty(), selectedIds = next)
    }

    fun clearSelection() {
        state = state.copy(selectionMode = false, selectedIds = emptySet())
    }

    fun restore(ids: List<String> = state.selectedIds.toList(), onResult: (Result<Unit>) -> Unit = {}) {
        if (ids.isEmpty() || state.busy) return
        val restoredIds = ids.toSet()
        mutate({ api.restore(ids) }, onResult) {
            state = state.copy(
                items = removeRestoredTrashItems(state.items, restoredIds),
                selectedIds = state.selectedIds - restoredIds,
                selectionMode = (state.selectedIds - restoredIds).isNotEmpty(),
            )
        }
    }

    fun deleteForever(ids: List<String> = state.selectedIds.toList(), onResult: (Result<Unit>) -> Unit = {}) {
        if (ids.isEmpty() || state.busy) return
        mutate({ api.deleteForever(ids) }, onResult)
    }

    fun clearAll(onResult: (Result<Unit>) -> Unit = {}) {
        if (state.busy) return
        mutate({ api.clearTrash() }, onResult)
    }

    /** 安全验证通过后的带 vCode 重试，由 SafetyVerifySheet 直接 await。 */
    suspend fun deleteForeverVerified(ids: List<String>, vCode: String): Result<Unit> {
        if (state.busy) return Result.failure(IllegalStateException("正在执行其他操作"))
        return perform { api.deleteForever(ids, vCode) }
    }

    suspend fun clearAllVerified(vCode: String): Result<Unit> {
        if (state.busy) return Result.failure(IllegalStateException("正在执行其他操作"))
        return perform { api.clearTrash(vCode) }
    }

    private fun mutate(
        block: suspend () -> Unit,
        onResult: (Result<Unit>) -> Unit,
        onSuccess: () -> Unit = {},
    ) {
        if (state.busy) return
        viewModelScope.launch {
            val result = perform(block)
            if (result.isSuccess) onSuccess()
            onResult(result)
        }
    }

    private suspend fun perform(block: suspend () -> Unit): Result<Unit> {
        state = state.copy(busy = true, actionError = "")
        try {
            val result = try { Result.success(block()) }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { Result.failure(error) }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            state = state.copy(actionError = result.exceptionOrNull()?.userMessage("操作失败，请重试").orEmpty())
            if (result.isSuccess) {
                state = state.copy(selectionMode = false, selectedIds = emptySet())
                reload()
            }
            return result
        } finally { state = state.copy(busy = false) }
    }

    private fun load(reset: Boolean, refreshing: Boolean) {
        val token = ++generation
        moreJob?.cancel(); job?.cancel()
        page = 1
        state = state.copy(loading = !refreshing, refreshing = refreshing, loadingMore = false, error = "", paginationError = "", actionError = "")
        job = viewModelScope.launch {
            runCatching { api.trashList(1) }
                .onSuccess { result ->
                    if (token != generation) return@onSuccess
                    page = result.nextPage
                    val remaining = state.selectedIds.intersect(result.files.map { it.id }.toSet())
                    state = state.copy(
                        items = result.files,
                        hasMore = result.hasMore,
                        loading = false,
                        refreshing = false,
                        selectedIds = remaining,
                        selectionMode = state.selectionMode && remaining.isNotEmpty(),
                    )
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (token != generation) return@onFailure
                    state = state.copy(
                        loading = false,
                        refreshing = false,
                        error = error.userMessage("加载失败，请重试"),
                    )
                }
        }
    }
}
