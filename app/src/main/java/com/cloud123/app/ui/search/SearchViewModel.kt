package com.cloud123.app.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.core.SearchHistoryStore
import com.cloud123.app.data.FileApi
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: List<PanFile> = emptyList(),
    val loading: Boolean = false,
    val searched: Boolean = false,
    val hasMore: Boolean = false,
    val error: String = "",
    val paginationError: String = "",
    val busy: Boolean = false,
    val actionError: String = "",
    val fileTypeFilter: FileTypeFilter? = null,
    /** `#标签` 本地搜索的提示：标签不存在 / 没有同时命中的文件。 */
    val tagHint: String = "",
)

/** Keep results associated with the query that produced them; never show stale rows as new matches. */
internal fun SearchUiState.forQuery(text: String): SearchUiState = copy(
    query = text,
    results = emptyList(),
    loading = false,
    searched = false,
    hasMore = false,
    error = "",
    paginationError = "",
    actionError = "",
    tagHint = "",
)

/** A failed page stays retryable and retains already loaded rows and the next-page cursor. */
internal fun SearchUiState.withPaginationError(message: String): SearchUiState = copy(
    loading = false,
    paginationError = message,
)

/** 搜索页：去抖查询、历史词本机保存、结果上的重命名/删除/移动。 */
class SearchViewModel(
    private val api: com.cloud123.app.data.CloudFileBackend,
    private val historyStore: SearchHistoryStore,
) : ViewModel() {
    var state by mutableStateOf(SearchUiState())
        private set
    var history by mutableStateOf(historyStore.terms())
        private set
    var historyError by mutableStateOf(historyStore.storageError)
        private set
    val historyRecoveryAvailable: Boolean get() = historyStore.recoveryRaw() != null
    fun historyRecoveryRaw(): String? = historyStore.recoveryRaw()

    private var page = 1
    private var job: Job? = null
    private var moreJob: Job? = null
    private var generation = 0
    private fun invalidateQuery(): Int {
        generation++
        job?.cancel(); moreJob?.cancel()
        return generation
    }

    fun setQuery(text: String) {
        if (text != state.query) {
            invalidateQuery()
            page = 1
            state = state.forQuery(text)
        } else {
            state = state.copy(actionError = "")
        }
        if (text.isBlank()) {
            invalidateQuery()
            page = 1
            state = state.copy(
                results = emptyList(), loading = false, searched = false, hasMore = false,
                error = "", paginationError = "", tagHint = "",
            )
        }
    }

    /** 类型筛选：选中类型即按类型搜索，不填关键词也生效；再点同一类型取消。 */
    fun setFileTypeFilter(filter: FileTypeFilter?) {
        if (filter == state.fileTypeFilter) return
        val provider = com.cloud123.app.core.AccountStorage.provider
        if (filter != null && com.cloud123.app.model.ProviderFileFilters.categoriesFor(provider).none { it.filter == filter }) return
        state = state.copy(fileTypeFilter = filter)
        if (filter == null && state.query.isBlank()) {
            invalidateQuery()
            state = state.copy(
                results = emptyList(), searched = false, loading = false, hasMore = false,
                error = "", paginationError = "", tagHint = "",
            )
        } else {
            search()
        }
    }

    fun search(text: String = state.query) {
        val keyword = text.trim()
        val filter = state.fileTypeFilter
        if (keyword.isEmpty() && filter == null) return
        if (keyword.startsWith("#")) {
            searchTags(keyword)
            return
        }
        val token = invalidateQuery()
        page = 1
        state = state.copy(
            query = text, results = emptyList(), loading = true, searched = true,
            hasMore = false, error = "", paginationError = "", tagHint = "",
        )
        job = viewModelScope.launch {
            runCatching { api.list(parentId = "0", page = 1, filter = filter, keyword = keyword) }
                .onSuccess { result ->
                    if (token != generation) return@onSuccess
                    page = result.nextPage
                    state = state.copy(results = result.files, loading = false, hasMore = result.hasMore)
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (token != generation) return@onFailure
                    state = state.copy(loading = false, error = error.userMessage("搜索失败，请重试"))
                }
        }
    }

    fun loadMore(retry: Boolean = false) {
        val current = state
        if (current.query.trim().startsWith("#") || current.loading || !current.hasMore ||
            (current.paginationError.isNotEmpty() && !retry)
        ) return
        val keyword = current.query.trim()
        if (keyword.isEmpty() && current.fileTypeFilter == null) return
        val token = generation
        val requestedPage = page
        state = state.copy(loading = true, paginationError = "")
        moreJob = viewModelScope.launch {
            try {
                val result = api.list(parentId = "0", page = requestedPage, filter = current.fileTypeFilter, keyword = keyword)
                if (token != generation) return@launch
                val merged = com.cloud123.app.data.FilePagination.append(state.results, result, requestedPage)
                page = result.nextPage
                state = state.copy(results = merged, hasMore = result.hasMore, loading = false, paginationError = "")
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                if (token == generation) {
                    state = state.withPaginationError(error.userMessage("搜索分页失败"))
                }
            }
        }
    }

    /** 本机标签搜索：`#工作` / `#电影 #4K` 取同时包含这些标签的文件。 */
    private fun searchTags(keyword: String) {
        val token = invalidateQuery()
        page = 1
        state = state.copy(
            query = keyword, results = emptyList(), loading = true, searched = true,
            hasMore = false, error = "", paginationError = "", tagHint = "",
        )
        job = viewModelScope.launch {
            val terms = keyword.trim().removePrefix("#").split("#")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val allTags = LocalLibraryStore.tags()
            if (terms.isEmpty()) {
                if (token != generation) return@launch
                state = state.copy(loading = false, results = emptyList(), hasMore = false, tagHint = "输入标签名，例如 #工作")
                return@launch
            }
            if (allTags.isEmpty()) {
                if (token != generation) return@launch
                state = state.copy(
                    loading = false,
                    results = emptyList(),
                    hasMore = false,
                    tagHint = "还没有创建任何标签，可在「我的 → 标签」中创建",
                )
                return@launch
            }
            val resolved = terms.mapNotNull { term -> allTags.firstOrNull { it.name.equals(term, true) }?.id }
            val missing = terms.filter { term -> allTags.none { it.name.equals(term, true) } }
            if (missing.isNotEmpty() || resolved.isEmpty()) {
                if (token != generation) return@launch
                state = state.copy(
                    loading = false,
                    results = emptyList(),
                    hasMore = false,
                    tagHint = "没有名为「${missing.firstOrNull().orEmpty()}」的标签",
                )
                return@launch
            }
            val ids = LocalLibraryStore.taggedFiles()
                .filter { tagged -> resolved.all { it in tagged.tagIds } }
                .map { it.fileId }
            if (ids.isEmpty()) {
                if (token != generation) return@launch
                state = state.copy(
                    loading = false,
                    results = emptyList(),
                    hasMore = false,
                    tagHint = "没有文件同时包含这些标签，试试其他标签",
                )
                return@launch
            }
            runCatching { api.filesByIds(ids) }
                .onSuccess { files ->
                    if (token != generation) return@onSuccess
                    state = state.copy(
                        loading = false,
                        results = files.sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() })),
                        hasMore = false,
                    )
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (token != generation) return@onFailure
                    state = state.copy(loading = false, results = emptyList(), error = error.userMessage("标签搜索失败"))
                }
        }
    }

    fun rememberTerm(term: String = state.query) {
        // 标签检索词不写历史，和鸿蒙 SearchHistoryStore 的 `#` 过滤一致。
        if (term.trim().startsWith("#")) return
        history = historyStore.record(term)
        historyError = historyStore.storageError
    }

    fun clearHistory() {
        if (historyStore.clear()) history = historyStore.terms()
        historyError = historyStore.storageError
    }

    fun clearCorruptHistory() {
        if (historyStore.clearCorruptHistory()) history = emptyList()
        historyError = historyStore.storageError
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

    private fun <T> runAction(block: suspend () -> T, onResult: (Result<T>) -> Unit) {
        if (state.busy) return
        state = state.copy(busy = true, actionError = "")
        viewModelScope.launch {
            try {
                val result = try { Result.success(block()) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (error: Exception) { Result.failure(error) }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                state = state.copy(actionError = result.exceptionOrNull()?.userMessage("操作失败，请重试").orEmpty())
                if (result.isSuccess) search(state.query)
                onResult(result)
            } finally { state = state.copy(busy = false) }
        }
    }
}
