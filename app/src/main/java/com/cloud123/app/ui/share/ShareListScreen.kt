package com.cloud123.app.ui.share

import androidx.compose.foundation.lazy.LazyListState
import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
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
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.ShareExport
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ShareListState(
    val records: List<ShareRecord> = emptyList(),
    val keyword: String = "",
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String = "",
    val loadMoreError: String = "",
    val busy: Boolean = false,
    val exporting: Boolean = false,
    val selecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val detail: ShareRecord? = null,
)

class ShareListViewModel(private val api: ShareApi) : ViewModel() {
    var state by mutableStateOf(ShareListState())
        private set

    private var seq = 0
    private var searchJob: Job? = null
    private var nextCursor = ""
    private val cursors = mutableSetOf<String>()
    private val removedIds = mutableSetOf<String>()

    fun load() {
        val requestSeq = ++seq
        val keyword = state.keyword
        state = state.copy(
            loading = true, loadingMore = false, error = "", loadMoreError = "",
            hasMore = false, records = emptyList(),
            selecting = false, selectedIds = emptySet(), detail = null,
        )
        viewModelScope.launch {
            nextCursor = ""
            cursors.clear()
            removedIds.clear()
            runCatching { api.list(keyword = keyword) }
                .onSuccess { page ->
                    if (requestSeq != seq) return@onSuccess
                    state = state.copy(
                        records = page.records,
                        loading = false,
                        hasMore = page.hasMore,
                    )
                    nextCursor = page.nextCursor
                    if (page.hasMore) cursors.add(page.nextCursor)
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (requestSeq != seq) return@onFailure
                    state = state.copy(loading = false, error = error.message ?: "加载失败")
                }
        }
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
        if (state.loading || state.loadingMore || !state.hasMore || state.loadMoreError.isNotEmpty()) return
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
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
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
        state = state.copy(detail = record)
    }

    fun closeDetail() {
        state = state.copy(detail = null)
    }

    fun startSelect(record: ShareRecord) {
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

    fun selectAll() {
        if (state.selectedIds.size >= state.records.size) {
            exitSelect()
        } else {
            val ids = state.records.map { it.shareId }.toSet()
            state = state.copy(selectedIds = ids, selecting = ids.isNotEmpty())
        }
    }

    fun selectedCopyText(): String = state.records
        .filter { state.selectedIds.contains(it.shareId) }
        .joinToString("\n") { ShareApi.copyText(it.shareName, it.url) }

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

/** 分享管理：服务端搜索 + 游标分页、详情、批量取消、导出 CSV，与鸿蒙 ShareListView 同口径。 */
@Composable
fun ShareListScreen(onClose: () -> Unit) {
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
    BackHandler(enabled = state.selecting && !confirmBatch && pending == null) { vm.exitSelect() }
    // 确认弹窗打开时返回先关弹窗，不穿透到 AppRoot 关整页；
    // 弹窗自带返回处理时优先级更高，这里是兜底。忙碌时与弹窗 onDismissRequest 一致吞掉。
    BackHandler(enabled = confirmBatch || pending != null) {
        if (!state.busy) {
            confirmBatch = false
            pending = null
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
                vm.state.records.size,
                vm.state.hasMore,
            )
        }.collect { (lastVisible, size, hasMore) ->
            if (hasMore && lastVisible >= size - 1) vm.loadMore()
        }
    }

    Box(Modifier.fillMaxSize()) {
    ShareListContent(
        state = state,
        listState = listState,
        onClose = onClose,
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
        onLoad = vm::load,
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
            onCopy = {
                clipboard.setText(AnnotatedString(ShareApi.copyText(record.shareName, record.url)))
                Toast.makeText(context, "已复制分享口令", Toast.LENGTH_SHORT).show()
            },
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
private fun ShareListRow(
    record: ShareRecord,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = if (selecting && selected) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent),
        cornerRadius = 0.dp,
        showIndication = true,
        onClick = onClick,
        onLongPress = onLongClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeIcon(file = shareFile(record), size = 44.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = record.shareName.ifBlank { "未命名分享" },
                    fontSize = FontSize.callout,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(record.createdAt)),
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(Space.sm))
                    Text(
                        text = record.typeLabel,
                        fontSize = FontSize.caption,
                        color = if (record.expired) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
            if (selecting) {
                SelectionCheck(selected, onClick = { onClick() })
            } else {
                Icon(
                    MiuixSymbols.chevronForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }
    }
}

@Composable
internal fun ShareDetailSheet(
    record: ShareRecord,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onCancel: () -> Unit,
) {
    OverlayDialog(show = true, onDismissRequest = { if (!busy) onDismiss() }) {
        ShareDetailContent(
            record = record,
            busy = busy,
            onDismiss = onDismiss,
            onCopy = onCopy,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun ShareStatCard(count: Int, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .padding(vertical = Space.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$count", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Text(label, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/** 分享名无后缀按文件夹展示，与鸿蒙 ShareListView 同口径。 */
private fun shareFile(record: ShareRecord): PanFile = PanFile(
    id = record.shareId,
    name = record.shareName,
    isFolder = fileExtOf(record.shareName).isEmpty(),
    size = 0,
    downloadSize = 0,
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

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ShareListContent(
    state: ShareListState,
    listState: LazyListState = rememberLazyListState(),
    onClose: () -> Unit,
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
    PageScaffold(
        title = "分享",
        onBack = { if (state.selecting) onExitSelect() else onClose() },
        showTitle = !state.selecting,
        actions = {
            PageIconButton(
                onClick = onExport,
                enabled = !state.exporting,
            ) {
                if (state.exporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                        size = 18.dp,
                    )
                } else {
                    Icon(MiuixSymbols.tasks, contentDescription = "导出全部链接", modifier = Modifier.size(21.dp), tint = MiuixTheme.colorScheme.onSurface)
                }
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
                TextButton(
                    text = if (state.selectedIds.size >= state.records.size) "取消全选" else "全选",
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

        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = 26.dp,
                )
            }

            state.error.isNotEmpty() && state.records.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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

            state.records.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                    }
                }
            }

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = 120.dp),
            ) {
                items(state.records, key = { it.shareId }) { record ->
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
                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine, thickness = Control.hairline)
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

    if (state.selecting) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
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

@Composable
internal fun ShareDetailContent(
    record: ShareRecord,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Space.lg)
                .padding(bottom = Space.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分享详情", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TextButton(
                    text = "关闭",
                    onClick = onDismiss,
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            Spacer(Modifier.height(Space.sm))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.lg))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileTypeIcon(file = shareFile(record), size = 56.dp)
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = record.shareName.ifBlank { "未命名分享" },
                    fontSize = FontSize.headline,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(2.dp))
                Text("共 ${record.fileCount} 个文件", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (!record.expired && record.fileCount == 1 && record.fileIds.size == 1 &&
                    com.cloud123.app.data.zy.ZyDraft.tmdb(record.shareName).isNotEmpty()) {
                    Row {
                        com.cloud123.app.ui.zy.SubmitEntry(record.fileIds.single(), record.url)
                        com.cloud123.app.ui.community.CommunitySubmitEntry(record.fileIds.single(), record.url)
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("有效期", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.width(Space.sm))
                Text(
                    text = record.typeLabel,
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                    color = if (record.expired) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                ShareStatCard(record.previewCount, "浏览", Modifier.weight(1f))
                ShareStatCard(record.downloadCount, "下载", Modifier.weight(1f))
                ShareStatCard(record.saveCount, "转存", Modifier.weight(1f))
            }
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Button(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
                    insideMargin = PaddingValues(horizontal = 12.dp),
                    minHeight = Control.buttonHeight,
                ) {
                    Text(if (busy) "正在取消…" else "取消分享", color = MiuixTheme.colorScheme.onPrimary, fontSize = FontSize.body)
                }
                Button(
                    onClick = onCopy,
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp),
                    minHeight = Control.buttonHeight,
                ) {
                    Text("复制口令", color = MiuixTheme.colorScheme.onPrimary, fontSize = FontSize.body)
                }
            }
        }
    }
}
