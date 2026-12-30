package com.cloud123.app.ui.share

import com.cloud123.app.ui.components.PagePullToRefresh
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.foundation.lazy.LazyListState
import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageScaffold
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.ShareExport
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.isShareRecordFolder
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.share.ShareListRow
import com.cloud123.app.ui.share.ShareSummaryHeader
import com.cloud123.app.ui.share.ShareDetailSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class ShareStatusFilter(val label: String) {
    ALL("全部"),
    ACTIVE("有效"),
    EXPIRED("已失效"),
}

enum class ShareSortMode(val label: String) {
    NEWEST("最新创建"), MOST_SAVED("转存最多"), MOST_DOWNLOADED("下载最多"), MOST_VIEWED("浏览最多"),
}

data class ShareSummaryMetrics(
    val totalCount: Int,
    val activeCount: Int,
    val totalSaves: Long?,
    val totalDownloads: Long?,
    val totalPreviews: Long?,
    val partial: Boolean,
    val receiveLabel: Boolean,
) {
    val sorts get() = buildList {
        add(ShareSortMode.NEWEST)
        if (totalSaves != null) add(ShareSortMode.MOST_SAVED)
        if (totalDownloads != null) add(ShareSortMode.MOST_DOWNLOADED)
        if (totalPreviews != null) add(ShareSortMode.MOST_VIEWED)
    }
}

fun summarizeShares(records: List<ShareRecord>): ShareSummaryMetrics {
    var partial = false
    fun sum(read: (ShareRecord) -> Int?): Long? {
        val counts = records.mapNotNull(read)
        if (counts.isEmpty()) return null
        if (counts.size < records.size) partial = true
        return counts.sumOf { it.toLong() }
    }
    return ShareSummaryMetrics(
        totalCount = records.size,
        activeCount = records.count { !it.expired },
        totalSaves = sum { it.saveCount },
        totalDownloads = sum { it.downloadCount },
        totalPreviews = sum { it.previewCount },
        partial = partial,
        receiveLabel = records.firstOrNull()?.provider == com.cloud123.app.core.CloudProvider.PAN115,
    )
}

fun filterAndSortShares(records: List<ShareRecord>, filter: ShareStatusFilter, sort: ShareSortMode): List<ShareRecord> {
    val filtered = when (filter) {
        ShareStatusFilter.ALL -> records
        ShareStatusFilter.ACTIVE -> records.filterNot { it.expired }
        ShareStatusFilter.EXPIRED -> records.filter { it.expired }
    }
    val count: (ShareRecord) -> Int? = when (sort) {
        ShareSortMode.NEWEST -> return filtered
        ShareSortMode.MOST_SAVED -> { it -> it.saveCount }
        ShareSortMode.MOST_DOWNLOADED -> { it -> it.downloadCount }
        ShareSortMode.MOST_VIEWED -> { it -> it.previewCount }
    }
    if (filtered.none { count(it) != null }) return filtered
    return filtered.sortedWith(compareByDescending<ShareRecord> { count(it) }.thenByDescending { it.createdAt })
}

data class ShareListState(
    val records: List<ShareRecord> = emptyList(),
    val keyword: String = "",
    val filter: ShareStatusFilter = ShareStatusFilter.ALL,
    val sort: ShareSortMode = ShareSortMode.NEWEST,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val enrichingStats: Boolean = false,
    val error: String = "",
    val loadMoreError: String = "",
    val busy: Boolean = false,
    val exporting: Boolean = false,
    val selecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val detail: ShareRecord? = null,
) {
    val canRefresh: Boolean get() = !loading && !refreshing && !busy && !selecting && detail == null

    internal fun beginLoad(keepVisible: Boolean) = copy(
        loading = !keepVisible, refreshing = keepVisible, loadingMore = false, enrichingStats = false,
        error = "", loadMoreError = "", hasMore = keepVisible && hasMore,
        records = if (keepVisible) records else emptyList(),
        selecting = false, selectedIds = emptySet(), detail = null,
    )
}

class ShareListViewModel(private val api: com.cloud123.app.data.CloudShareBackend) : ViewModel() {
    var state by mutableStateOf(ShareListState())
        private set

    private var seq = 0
    private var searchJob: Job? = null
    private var enrichJob: Job? = null
    private var typeResolveJob: Job? = null
    private var nextCursor = ""
    private val cursors = mutableSetOf<String>()
    private val removedIds = mutableSetOf<String>()

    fun load() = loadFirstPage(keepVisible = false)

    fun refresh() {
        if (!state.canRefresh) return
        searchJob?.cancel()
        loadFirstPage(keepVisible = true)
    }

    private fun loadFirstPage(keepVisible: Boolean) {
        val requestSeq = ++seq
        enrichJob?.cancel()
        typeResolveJob?.cancel()
        val keyword = state.keyword
        state = state.beginLoad(keepVisible)
        viewModelScope.launch {
            runCatching { api.list(keyword = keyword) }
                .onSuccess { page ->
                    if (requestSeq != seq) return@onSuccess
                    // 刷新成功后再替换游标，失败时旧列表仍然可以继续翻页。
                    nextCursor = page.nextCursor
                    cursors.clear()
                    removedIds.clear()
                    if (page.hasMore) cursors.add(page.nextCursor)
                    state = state.copy(
                        records = page.records,
                        loading = false,
                        refreshing = false,
                        hasMore = page.hasMore,
                    )
                    enqueueStatsEnrichment(requestSeq, page.records)
                    enqueueTypeResolution(requestSeq, page.records)
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (requestSeq != seq) return@onFailure
                    state = state.copy(loading = false, refreshing = false, error = error.message ?: "加载失败")
                }
        }
    }

    private fun enqueueStatsEnrichment(requestSeq: Int, incoming: List<ShareRecord>) {
        val targets = incoming.filter { !it.statsResolved }
        if (targets.isEmpty()) return
        val priorJob = enrichJob
        enrichJob = viewModelScope.launch {
            priorJob?.join()
            if (requestSeq != seq) return@launch
            state = state.copy(enrichingStats = true)
            val semaphore = Semaphore(4)
            try {
                coroutineScope {
                    targets.forEach { target ->
                        launch {
                            semaphore.withPermit {
                                if (requestSeq != seq) return@withPermit
                                val enriched = runCatching { api.enrichStats(target) }
                                    .onFailure { if (it is CancellationException) throw it }
                                    .getOrElse { target.copy(statsResolved = true) }
                                if (requestSeq != seq) return@withPermit
                                applyEnrichedRecord(enriched)
                            }
                        }
                    }
                }
            } finally {
                if (requestSeq == seq) {
                    state = state.copy(enrichingStats = false)
                }
            }
        }
    }

    private fun enqueueTypeResolution(requestSeq: Int, incoming: List<ShareRecord>) {
        val targets = incoming.filter { it.isFolder == null && it.fileIds.size == 1 && it.fileCount <= 1 }
        if (targets.isEmpty()) return
        val priorJob = typeResolveJob
        typeResolveJob = viewModelScope.launch {
            priorJob?.join()
            if (requestSeq != seq) return@launch
            val resolved = runCatching { api.resolveShareTypes(targets) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyMap())
            if (requestSeq != seq || resolved.isEmpty()) return@launch
            val updatedList = state.records.map { item ->
                val flag = resolved[item.shareId]
                if (flag != null && item.isFolder != flag) item.copy(isFolder = flag) else item
            }
            val currentDetail = state.detail
            val updatedDetail = currentDetail?.let { d ->
                resolved[d.shareId]?.let { flag -> d.copy(isFolder = flag) } ?: d
            }
            state = state.copy(records = updatedList, detail = updatedDetail)
        }
    }

    private fun applyEnrichedRecord(enriched: ShareRecord) {
        val currentList = state.records
        val idx = currentList.indexOfFirst { it.shareId == enriched.shareId }
        val updatedList = if (idx >= 0) {
            currentList.toMutableList().apply { set(idx, enriched) }
        } else currentList
        val updatedDetail = if (state.detail?.shareId == enriched.shareId) enriched else state.detail
        state = state.copy(records = updatedList, detail = updatedDetail)
    }

    fun setFilter(filter: ShareStatusFilter) {
        if (filter == state.filter) return
        state = state.copy(filter = filter, selecting = false, selectedIds = emptySet())
    }

    fun setSort(sort: ShareSortMode) {
        if (sort == state.sort) return
        state = state.copy(sort = sort)
    }

    fun setKeyword(value: String) {
        if (value == state.keyword) return
        state = state.copy(keyword = value, selecting = false, selectedIds = emptySet())
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(320)
            load()
        }
    }

    fun clearKeyword() {
        searchJob?.cancel()
        state = state.copy(keyword = "")
        load()
    }

    fun loadMore() {
        if (state.loading || state.refreshing || state.loadingMore || !state.hasMore || state.loadMoreError.isNotEmpty()) return
        val requestSeq = seq
        val keyword = state.keyword
        viewModelScope.launch {
            state = state.copy(loadingMore = true)
            runCatching { api.list(nextCursor, keyword) }
                .onSuccess { page ->
                    if (requestSeq != seq) return@onSuccess
                    val existingIds = state.records.map { it.shareId }.toSet()
                    if (page.records.any { it.shareId in existingIds }) {
                        state = state.copy(
                            loadingMore = false,
                            hasMore = true,
                            loadMoreError = "分享分页出现重复项目，未继续追加；请重试或刷新",
                        )
                        return@onSuccess
                    }
                    val repeated = page.hasMore && !cursors.add(page.nextCursor)
                    if (repeated) {
                        // Keep the same cursor retryable; a later response may recover.
                        state = state.copy(
                            loadingMore = false,
                            hasMore = true,
                            loadMoreError = "分享分页游标重复，未继续追加；请重试或刷新",
                        )
                        return@onSuccess
                    }
                    val incoming = page.records.filterNot { it.shareId in removedIds }
                    state = state.copy(
                        records = state.records + incoming,
                        loadingMore = false,
                        hasMore = page.hasMore,
                        loadMoreError = "",
                    )
                    nextCursor = page.nextCursor
                    enqueueStatsEnrichment(requestSeq, incoming)
                    enqueueTypeResolution(requestSeq, incoming)
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (requestSeq != seq) return@onFailure
                    state = state.copy(loadingMore = false, loadMoreError = error.message ?: "加载更多失败")
                }
        }
    }

    fun retryLoadMore() {
        // The failed cursor was already recorded; remove it once so a manual retry can re-request it.
        if (state.loadMoreError.isNotEmpty() && nextCursor.isNotBlank()) cursors.remove(nextCursor)
        state = state.copy(loadMoreError = "")
        loadMore()
    }

    fun openDetail(record: ShareRecord) {
        val requestSeq = seq
        state = state.copy(detail = record)
        viewModelScope.launch {
            runCatching { api.enrichStats(record) }
                .onFailure { if (it is CancellationException) throw it }
                .onSuccess { fresh ->
                    if (requestSeq == seq) applyEnrichedRecord(fresh)
                }
        }
    }

    fun closeDetail() {
        state = state.copy(detail = null)
    }

    fun startSelect(record: ShareRecord) {
        if (state.refreshing) return
        state = state.copy(selecting = true, selectedIds = setOf(record.shareId), detail = null)
    }

    fun exitSelect() {
        state = state.copy(selecting = false, selectedIds = emptySet())
    }

    fun toggleSelect(record: ShareRecord) {
        val next = state.selectedIds.toMutableSet()
        if (!next.add(record.shareId)) next.remove(record.shareId)
        state = state.copy(selectedIds = next, selecting = next.isNotEmpty())
    }

    private fun visibleRecords(): List<ShareRecord> =
        filterAndSortShares(state.records, state.filter, state.sort)

    fun selectAll() {
        val visible = visibleRecords()
        if (visible.isNotEmpty() && visible.all { it.shareId in state.selectedIds }) {
            exitSelect()
        } else {
            val ids = visible.map { it.shareId }.toSet()
            state = state.copy(selectedIds = ids, selecting = ids.isNotEmpty())
        }
    }

    fun selectedCopyText(): String = visibleRecords()
        .filter { state.selectedIds.contains(it.shareId) }
        .joinToString("\n") { it.copyText }

    fun cancel(record: ShareRecord, onDone: (Result<Unit>) -> Unit) {
        if (state.busy) return
        state = state.copy(busy = true)
        viewModelScope.launch {
            val result = runCatching { api.cancel(record.shareId) }
            if (result.isSuccess) {
                removedIds += record.shareId
                state = state.copy(
                    busy = false,
                    records = state.records.filterNot { it.shareId == record.shareId },
                    detail = null,
                )
            } else {
                state = state.copy(busy = false)
            }
            onDone(result)
        }
    }

    /** 批量取消：逐个调用，成功即本地移除；任一失败中止并汇报已取消数量。 */
    fun cancelSelected(onDone: (cancelled: Int, error: String?) -> Unit) {
        if (state.busy || state.selectedIds.isEmpty()) return
        val ids = state.selectedIds.toList()
        state = state.copy(busy = true)
        viewModelScope.launch {
            var cancelled = 0
            var failure: String? = null
            for (id in ids) {
                val result = runCatching { api.cancel(id) }
                if (result.isSuccess) {
                    cancelled += 1
                    removedIds += id
                    state = state.copy(records = state.records.filterNot { it.shareId == id })
                } else {
                    failure = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "取消分享失败"
                    break
                }
            }
            state = state.copy(
                busy = false,
                selecting = false,
                selectedIds = emptySet(),
            )
            onDone(cancelled, failure)
        }
    }

    /** 导出全部链接：现场全量拉取后写系统下载目录，失败页保留已读内容。 */
    fun export(context: Context, onDone: (count: Int, complete: Boolean, path: String?, error: String?) -> Unit) {
        if (state.exporting) return
        if (state.records.isEmpty()) {
            onDone(0, true, null, "暂无可导出的分享链接")
            return
        }
        state = state.copy(exporting = true)
        viewModelScope.launch {
            val result = runCatching {
                val data = api.listAll(state.keyword)
                val records = data.records.filterNot { removedIds.contains(it.shareId) }
                val path = ShareExport.writeToDownloads(context, ShareApi.buildCsv(records))
                Triple(records.size, data.complete, path)
            }
            state = state.copy(exporting = false)
            result.onSuccess { (count, complete, path) ->
                onDone(count, complete, path, null)
            }.onFailure {
                onDone(0, true, null, it.message ?: "导出失败")
            }
        }
    }
}

/** 分享管理：服务端搜索 + 游标分页、转存统计、详情、批量取消、导出 CSV。 */
@Composable
fun ShareListScreen(
    onClose: (() -> Unit)? = null,
    bottomClearance: Dp = 0.dp,
    onOpenSharedLink: (() -> Unit)? = null,
    onSendToPan115Chat: ((String) -> Unit)? = null,
    active: Boolean = true,
) {
    val vm: ShareListViewModel = viewModel(
        factory = viewModelFactory { initializer { ShareListViewModel(AppGraph.shares) } },
    )
    val state = vm.state
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var pending by remember { mutableStateOf<ShareRecord?>(null) }
    var confirmBatch by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(state.error) {
        if (state.records.isNotEmpty() && state.error.isNotEmpty()) {
            Toast.makeText(context, "刷新失败，已保留原列表：${state.error}", Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler(enabled = active && state.selecting && !confirmBatch && pending == null) { vm.exitSelect() }
    // 确认弹窗打开时返回先关弹窗，不穿透到 AppRoot 关整页；
    // 弹窗自带返回处理时优先级更高，这里是兜底。忙碌时与弹窗 onDismissRequest 一致吞掉。
    BackHandler(enabled = active && (confirmBatch || pending != null)) {
        if (!state.busy) {
            confirmBatch = false
            pending = null
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
                listState.layoutInfo.totalItemsCount,
                vm.state.hasMore && !vm.state.refreshing,
            )
        }.collect { (lastVisible, totalItems, hasMore) ->
            if (hasMore && totalItems > 0 && lastVisible >= (totalItems - 2).coerceAtLeast(0)) vm.loadMore()
        }
    }

    Box(Modifier.fillMaxSize()) {
    ShareListContent(
        state = state,
        listState = listState,
        onClose = onClose,
        bottomClearance = bottomClearance,
        onOpenSharedLink = onOpenSharedLink,
        onSetFilter = vm::setFilter,
        onSetSort = vm::setSort,
        onExport = {
            vm.export(context) { count, complete, path, error ->
                val message = when {
                    error != null -> "导出未完成：$error"
                    else -> {
                        val suffix = if (complete) "" else "（部分加载失败，仅含已读取内容）"
                        "已导出 $count 条分享链接$suffix，保存至 $path"
                    }
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        },

        onCopySelected = {
            val text = vm.selectedCopyText()
            if (text.isBlank()) {
                Toast.makeText(context, "请先选择分享", Toast.LENGTH_SHORT).show()
            } else {
                clipboard.setText(AnnotatedString(text))
                Toast.makeText(context, "已复制 ${state.selectedIds.size} 条分享口令", Toast.LENGTH_SHORT).show()
            }
        },
        onCancelSelected = { confirmBatch = true },
        onExitSelect = vm::exitSelect,
        onSelectAll = vm::selectAll,
        onSetKeyword = vm::setKeyword,
        onLoad = vm::refresh,
        onClearKeyword = vm::clearKeyword,
        onToggleSelect = vm::toggleSelect,
        onOpenDetail = vm::openDetail,
        onStartSelect = vm::startSelect,
        onRetryLoadMore = vm::retryLoadMore,
    )

    state.detail?.let { record ->
        ShareDetailSheet(
            record = record,
            busy = state.busy,
            onDismiss = vm::closeDetail,
            onChat = onSendToPan115Chat?.let { forward -> { text -> vm.closeDetail(); forward(text) } },
            onCancel = { pending = record },
        )
    }

    pending?.let { record ->
        OverlayDialog(
            show = true,
            title = "取消分享",
            onDismissRequest = { if (!state.busy) pending = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("确定取消「${record.shareName}」吗？取消后分享链接立即失效，该操作不可恢复。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        text = "保留",
                        onClick = { pending = null },
                        enabled = !state.busy,
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                        minHeight = Control.buttonHeight,
                    )
                    Button(
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        onClick = {
                            vm.cancel(record) { result ->
                                if (result.isSuccess) {
                                    pending = null
                                    Toast.makeText(context, "已取消分享，链接立即失效", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "取消分享失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !state.busy,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        minHeight = Control.buttonHeight,
                    ) { Text(if (state.busy) "正在取消…" else "取消分享", color = MiuixTheme.colorScheme.onPrimary) }
                }
            }
        }
    }

    if (confirmBatch) {
        OverlayDialog(
            show = true,
            title = "取消分享",
            onDismissRequest = { if (!state.busy) confirmBatch = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("确定取消已选的 ${state.selectedIds.size} 个分享吗？取消后分享链接立即失效，该操作不可恢复。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        text = "保留",
                        onClick = { confirmBatch = false },
                        enabled = !state.busy,
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                        minHeight = Control.buttonHeight,
                    )
                    Button(
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        onClick = {
                            vm.cancelSelected { cancelled, error ->
                                confirmBatch = false
                                val message = if (error == null) {
                                    "已取消 $cancelled 个分享"
                                } else {
                                    "已取消 $cancelled 个，随后失败：$error"
                                }
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            }
                        },
                        enabled = !state.busy,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        minHeight = Control.buttonHeight,
                    ) { Text(if (state.busy) "正在取消…" else "取消分享", color = MiuixTheme.colorScheme.onPrimary) }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)

@Composable
internal fun SharePillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(
                if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MiuixTheme.colorScheme.secondaryContainer,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            fontSize = FontSize.caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}


/** 按后端确认的目录类型或智能名称判定生成展示用图标模型，避免带点号的文件夹名被误判为文件。 */
internal fun shareFile(record: ShareRecord): PanFile = PanFile(
    id = record.shareId,
    name = record.shareName,
    isFolder = isShareRecordFolder(record),
    size = record.sizeBytes ?: 0L,
    downloadSize = record.sizeBytes ?: 0L,
    modifiedAt = record.createdAt,
    createdAt = record.createdAt,
    isSystem = false,
    parentId = "",
    etag = "",
    s3KeyFlag = "",
    downloadUrl = "",
    thumbnail = "",
    directLink = 0,
    liveSize = 0,
    liveLink = "",
)

private val ShareExportIcon by lazy {
    ImageVector.Builder("ShareExport", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(12f, 3f)
            verticalLineTo(15f)
            moveTo(7f, 10f)
            lineTo(12f, 15f)
            lineTo(17f, 10f)
            moveTo(3f, 15f)
            verticalLineTo(18f)
            quadTo(3f, 21f, 6f, 21f)
            horizontalLineTo(18f)
            quadTo(21f, 21f, 21f, 18f)
            verticalLineTo(15f)
        }
    }.build()
}

@Composable
private fun ShareToolbarAction(label: String, enabled: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(CircleShape)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ShareListContent(
    state: ShareListState,
    listState: LazyListState = rememberLazyListState(),
    onClose: (() -> Unit)? = null,
    bottomClearance: Dp = 0.dp,
    onOpenSharedLink: (() -> Unit)? = null,
    onSetFilter: (ShareStatusFilter) -> Unit = {},
    onSetSort: (ShareSortMode) -> Unit = {},
    onExport: () -> Unit,

    onCopySelected: () -> Unit,
    onCancelSelected: () -> Unit,
    onExitSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onSetKeyword: (String) -> Unit,
    onLoad: () -> Unit,
    onClearKeyword: () -> Unit,
    onToggleSelect: (ShareRecord) -> Unit,
    onOpenDetail: (ShareRecord) -> Unit,
    onStartSelect: (ShareRecord) -> Unit,
    onRetryLoadMore: () -> Unit,
) {
    val visibleRecords = remember(state.records, state.filter, state.sort) {
        filterAndSortShares(state.records, state.filter, state.sort)
    }
    val metrics = remember(state.records) { summarizeShares(state.records) }
    LaunchedEffect(metrics.sorts, state.loading, state.enrichingStats, state.sort) {
        if (!state.loading && !state.enrichingStats && state.sort !in metrics.sorts) onSetSort(ShareSortMode.NEWEST)
    }
    val embedded = onClose == null

    PageScaffold(
        title = "分享管理",
        embedded = embedded,
        onBack = if (state.selecting) onExitSelect else onClose,
        showTitle = !state.selecting,
        actions = {
            ShareToolbarAction("导出全部链接", !state.exporting, onExport) {
                if (state.exporting) {
                    CircularProgressIndicator(modifier = Modifier.size(17.dp), strokeWidth = 2.dp, size = 17.dp)
                } else {
                    Icon(ShareExportIcon, null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurface)
                }
            }
            ShareToolbarAction("刷新列表", state.canRefresh, onLoad) {
                Icon(MiuixSymbols.refresh, null, Modifier.size(18.dp), tint = if (state.canRefresh)
                    MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface)
            }
        },
    ) {
        if (state.selecting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.sm)
                    .height(Control.navBarHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "取消",
                    onClick = onExitSelect,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(Space.xs),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
                Text(
                    text = "已选 ${state.selectedIds.size} 个",
                    fontSize = FontSize.title,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                val allVisibleSelected = visibleRecords.isNotEmpty() &&
                    visibleRecords.all { state.selectedIds.contains(it.shareId) }
                TextButton(
                    text = if (allVisibleSelected) "取消全选" else "全选",
                    onClick = onSelectAll,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(Space.xs),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            }
        }

        if (!state.selecting) {
            CloudSearch(state.keyword, onSetKeyword, "搜索分享文件")
        }

        PagePullToRefresh(
            refreshing = state.refreshing,
            failed = state.error.isNotEmpty(),
            enabled = !state.selecting && !state.loading,
            onRefresh = onLoad,
        ) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                        size = 26.dp,
                    )
                }

                state.error.isNotEmpty() && state.records.isEmpty() -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("分享列表加载失败", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.xxs))
                        Text(state.error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        Spacer(Modifier.height(Space.sm))
                        TextButton(
                            text = "重新加载",
                            onClick = onLoad,
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }

                state.records.isEmpty() -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(bottom = bottomClearance),
                    ) {
                        Icon(MiuixSymbols.link, null, modifier = Modifier.size(52.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            text = if (state.keyword.isNotBlank()) "没有找到匹配的分享" else "还没有创建分享",
                            fontSize = FontSize.callout,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            text = if (state.keyword.isNotBlank()) "换个分享名称试试" else "在文件详情页选择「分享」即可创建分享链接",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                        if (state.keyword.isNotBlank()) {
                            Spacer(Modifier.height(Space.sm))
                            TextButton(
                                text = "清空搜索",
                                onClick = onClearKeyword,
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        } else if (onOpenSharedLink != null) {
                            Spacer(Modifier.height(Space.sm))
                            Button(
                                onClick = onOpenSharedLink,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Text("转存他人分享链接", color = MiuixTheme.colorScheme.onPrimary, fontSize = FontSize.sub)
                            }
                        }
                    }
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = Space.md,
                        end = Space.md,
                        bottom = if (embedded) bottomClearance + 24.dp else 120.dp,
                    ),
                ) {
                    if (!state.selecting) {
                        item(key = "share_summary_bar", contentType = "summary") {
                            ShareSummaryHeader(
                                metrics = metrics,
                                hasMore = state.hasMore,
                                enrichingStats = state.enrichingStats,
                                filter = state.filter,
                                sort = state.sort,
                                onSetFilter = onSetFilter,
                                onSetSort = onSetSort,
                            )
                        }
                    }
                    if (visibleRecords.isEmpty()) {
                        item(key = "share_filter_empty", contentType = "empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.xxl),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("当前筛选条件下暂无分享", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                Spacer(Modifier.height(Space.xs))
                                TextButton(
                                    text = "显示全部",
                                    onClick = { onSetFilter(ShareStatusFilter.ALL) },
                                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    minWidth = 0.dp,
                                )
                            }
                        }
                    } else {
                        items(visibleRecords, key = { it.shareId }) { record ->
                            ShareListRow(
                                record = record,
                                selecting = state.selecting,
                                selected = state.selectedIds.contains(record.shareId),
                                onClick = {
                                    if (state.selecting) onToggleSelect(record) else onOpenDetail(record)
                                },
                                onLongClick = {
                                    if (!state.selecting) onStartSelect(record)
                                },

                            )
                                HorizontalDivider(modifier = Modifier.padding(start = 54.dp), color = MiuixTheme.colorScheme.dividerLine, thickness = Control.hairline)
                        }
                    }
                    item(key = "share_footer", contentType = "footer") {
                        if (state.loadMoreError.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.md),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(state.loadMoreError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                                TextButton(
                                    text = "重试",
                                    onClick = onRetryLoadMore,
                                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    minWidth = 0.dp,
                                )
                            }
                        } else if (state.hasMore) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.lg),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 1.5.dp,
                                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                        foregroundColor = MiuixTheme.colorScheme.primary,
                                    ),
                                    size = 16.dp,
                                )
                                Spacer(Modifier.width(Space.xs))
                                Text("正在加载更多…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        } else {
                            Text(
                                text = "- 已加载全部内容 -",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.lg),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.selecting) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (embedded) Modifier.padding(bottom = bottomClearance) else Modifier.navigationBarsPadding())
                .padding(horizontal = Space.md, vertical = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onCancelSelected,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                enabled = !state.busy && state.selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
                insideMargin = PaddingValues(horizontal = 12.dp),
                minHeight = Control.buttonHeight,
            ) {
                Text(if (state.busy) "正在取消…" else "取消分享", color = MiuixTheme.colorScheme.onPrimary, fontSize = FontSize.body)
            }
            Button(
                onClick = onCopySelected,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                enabled = !state.busy && state.selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                insideMargin = PaddingValues(horizontal = 12.dp),
                minHeight = Control.buttonHeight,
            ) {
                Text("复制口令", color = MiuixTheme.colorScheme.primary, fontSize = FontSize.body)
            }
        }
    }
}
