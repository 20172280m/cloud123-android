package com.cloud123.app.ui.trash

import androidx.compose.foundation.lazy.LazyListState
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import com.cloud123.app.ui.files.SelectionTopBar
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.VerifyApi
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.components.SafetyVerifyConfig
import com.cloud123.app.ui.components.SafetyVerifySheet
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TRASH_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

private sealed interface TrashSheet {
    data class Item(val file: PanFile) : TrashSheet
    data object ClearAll : TrashSheet
    data object DeleteSelected : TrashSheet
}

/** 11000 后待重试的删除动作。 */
private sealed interface TrashVerify {
    data class Delete(val ids: List<String>) : TrashVerify
    data object Clear : TrashVerify
}

/** 回收站整页：返回 + 标题 + 清空、名称过滤、列表、选择栏、还原/彻底删除。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(onClose: () -> Unit) {
    val vm: TrashViewModel = viewModel(
        factory = viewModelFactory { initializer { TrashViewModel(AppGraph.files) } },
    )
    val state = vm.state
    val listState = rememberLazyListState()
    var sheet by remember { mutableStateOf<TrashSheet?>(null) }
    var toast by remember { mutableStateOf("") }
    var passport by remember { mutableStateOf("") }
    var pendingVerify by remember { mutableStateOf<TrashVerify?>(null) }
    val scope = rememberCoroutineScope()

    fun requestVerify(action: TrashVerify) {
        if (passport.isNotBlank()) {
            pendingVerify = action
            return
        }
        scope.launch {
            runCatching { AppGraph.users.profile().passport.trim() }
                .onSuccess { value ->
                    if (value.isBlank()) toast = "账号未绑定手机号，暂时无法完成安全验证"
                    else {
                        passport = value
                        pendingVerify = action
                    }
                }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; toast = "获取账号信息失败：${it.message ?: "请稍后重试"}" }
        }
    }

    fun handleVerifyFailure(result: Result<Unit>, action: TrashVerify): Boolean {
        if (!VerifyApi.needsVerify(result.exceptionOrNull())) return false
        sheet = null
        requestVerify(action)
        return true
    }

    LaunchedEffect(Unit) { vm.refresh() }

    BackHandler {
        if (sheet != null) sheet = null
        else if (state.selectionMode) vm.clearSelection()
        else onClose()
    }

    LaunchedEffect(
        listState,
        state.items.size,
        state.visibleItems.size,
        state.hasMore,
        state.loading,
        state.loadingMore,
        state.paginationError,
    ) {
        if (!state.hasMore || state.loading || state.loadingMore || state.paginationError.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                val visibleCount = vm.state.visibleItems.size
                if (visibleCount == 0 || last >= visibleCount - 4) vm.loadMore()
            }
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    TrashContent(
        state = state,
        listState = listState,
        toast = toast,
        onClose = onClose,
        onClear = { sheet = TrashSheet.ClearAll },
        onItem = { sheet = TrashSheet.Item(it) },
        onRestore = { vm.restore(listOf(it.id)) },
        onRestoreSelected = { vm.restore() },
        onDeleteSelected = { sheet = TrashSheet.DeleteSelected },
        onClearSelection = vm::clearSelection,
        onSelectAll = vm::selectAll,
        onSetFilter = vm::setFilter,
        onReload = vm::reload,
        onRetryMore = { vm.loadMore(retry = true) },
        onToggleSelection = vm::toggleSelection,
        onEnterSelection = vm::enterSelection,
    )

    when (val target = sheet) {
        null -> Unit
        is TrashSheet.Item -> TrashItemSheet(
            file = target.file,
            busy = state.busy,
            error = state.actionError,
            onDismiss = { sheet = null },
            onRestore = {
                vm.restore(listOf(target.file.id)) { result ->
                    if (result.isSuccess) {
                        toast = "已还原"
                        sheet = null
                    }
                }
            },
            onDelete = {
                vm.deleteForever(listOf(target.file.id)) { result ->
                    if (result.isSuccess) {
                        toast = "已彻底删除"
                        sheet = null
                    } else {
                        handleVerifyFailure(result, TrashVerify.Delete(listOf(target.file.id)))
                    }
                }
            },
        )

        TrashSheet.ClearAll -> ConfirmSheet(
            title = "清空回收站",
            message = "将永久删除回收站内的全部文件和文件夹，包括尚未加载的项目。此操作无法恢复。",
            confirmText = "清空",
            busy = state.busy,
            error = state.actionError,
            onDismiss = { sheet = null },
            onConfirm = {
                vm.clearAll { result ->
                    if (result.isSuccess) {
                        toast = "回收站已清空"
                        sheet = null
                    } else {
                        handleVerifyFailure(result, TrashVerify.Clear)
                    }
                }
            },
        )

        TrashSheet.DeleteSelected -> ConfirmSheet(
            title = "彻底删除",
            message = "已选择的 ${state.selectedIds.size} 项将被永久删除，无法恢复。",
            confirmText = "删除",
            busy = state.busy,
            error = state.actionError,
            onDismiss = { sheet = null },
            onConfirm = {
                val ids = state.selectedIds.toList()
                vm.deleteForever(ids) { result ->
                    if (result.isSuccess) {
                        toast = "已彻底删除"
                        sheet = null
                    } else {
                        handleVerifyFailure(result, TrashVerify.Delete(ids))
                    }
                }
            },
        )
    }

    pendingVerify?.let { action ->
        SafetyVerifySheet(
            SafetyVerifyConfig(
                passport = passport,
                sendSms = { captcha ->
                    AppGraph.verify.sendSmsCode(passport, captcha, VerifyApi.OPERATION_FILE_DELETE)
                },
                checkSms = { code ->
                    AppGraph.verify.checkSmsCode(passport, code, VerifyApi.OPERATION_FILE_DELETE)
                },
                onConfirm = { code ->
                    val result = when (action) {
                        is TrashVerify.Delete -> vm.deleteForeverVerified(action.ids, code)
                        TrashVerify.Clear -> vm.clearAllVerified(code)
                    }
                    if (result.isSuccess) "" else result.exceptionOrNull()?.message ?: "操作失败"
                },
                onSuccess = {
                    toast = if (action is TrashVerify.Clear) "回收站已清空" else "已彻底删除"
                    pendingVerify = null
                },
                onDismiss = { pendingVerify = null },
            ),
        )
    }
}

@Composable
private fun SelectionAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(color = Color.Transparent),
        insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xs),
        minWidth = 0.dp,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = FontSize.caption, color = color)
    }
}

@Composable
internal fun TrashItemSheet(
    file: PanFile,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        TrashItemContent(
            file = file,
            busy = busy,
            error = error,
            onDismiss = onDismiss,
            onRestore = onRestore,
            onDelete = onDelete,
        )
    }
}

@Composable
internal fun ConfirmSheet(
    title: String,
    message: String,
    confirmText: String,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        TrashConfirmContent(
            title = title,
            message = message,
            confirmText = confirmText,
            busy = busy,
            error = error,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TrashContent(
    state: TrashUiState,
    listState: LazyListState = rememberLazyListState(),
    toast: String = "",
    onClose: () -> Unit,
    onClear: () -> Unit,
    onItem: (PanFile) -> Unit,
    onRestore: (PanFile) -> Unit,
    onRestoreSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onSetFilter: (String) -> Unit,
    onReload: () -> Unit,
    onRetryMore: () -> Unit,
    onToggleSelection: (PanFile) -> Unit,
    onEnterSelection: (PanFile) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "回收站",
            onBack = onClose,
            showTitle = !state.selectionMode,
            actions = {
                if (state.items.isNotEmpty()) TextButton(
                    text = "清空回收站", onClick = { onClear() },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                )
            },
        ) {
            if (state.selectionMode) {
                SelectionTopBar(
                    count = state.selectedIds.size,
                    allSelected = state.allVisibleSelected,
                    onClose = onClearSelection,
                    onToggleAll = onSelectAll,
                )
            }

            CloudSearch(state.filter, onSetFilter, "搜索回收站文件")
            Spacer(Modifier.height(Space.xxs))

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    )
                }

                state.error.isNotEmpty() && state.items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.sub)
                        Spacer(Modifier.height(Space.sm))
                        TextButton(
                            text = "重试",
                            onClick = { onReload() },
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                        )
                    }
                }

                state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = MiuixSymbols.clear,
                            contentDescription = null,
                            modifier = Modifier.size(54.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f),
                        )
                        Spacer(Modifier.height(Space.sm))
                        Text("回收站是空的", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            "删除的文件会在这里保留 10 天",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
                        )
                        if (state.paginationError.isNotEmpty()) {
                            Text(state.paginationError, modifier = Modifier.padding(top = Space.xs), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                            TextButton(
                                text = "重试加载",
                                onClick = onRetryMore,
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        } else if (state.hasMore) {
                            TextButton(
                                text = if (state.loadingMore) "正在继续查找…" else "继续查找",
                                onClick = onRetryMore,
                                enabled = !state.loadingMore,
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        }
                    }
                }

                state.visibleItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("没有匹配的文件", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        if (state.paginationError.isNotEmpty()) {
                            Text(state.paginationError, modifier = Modifier.padding(top = Space.xs), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                            TextButton(
                                text = "重试加载",
                                onClick = onRetryMore,
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        } else if (state.hasMore) {
                            TextButton(
                                text = if (state.loadingMore) "正在继续查找…" else "继续查找",
                                onClick = onRetryMore,
                                enabled = !state.loadingMore,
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
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        bottom = if (state.selectionMode) 96.dp else Space.xl,
                    ),
                ) {
                    items(state.visibleItems, key = { it.id }, contentType = { if (it.isFolder) "folder" else "file" }) { file ->
                        val meta = remember(file.trashedAt, file.isFolder, file.size) {
                            buildString {
                                append(
                                    if (file.trashedAt > 0L) {
                                        TRASH_TIME_FMT.format(Instant.ofEpochMilli(file.trashedAt).atZone(ZoneId.systemDefault()))
                                    } else {
                                        "时间未知"
                                    },
                                )
                                append("  ")
                                append(if (file.isFolder) "文件夹" else formatSize(file.size))
                            }
                        }
                        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xxs)) {
                            Card(
                                modifier = Modifier,
                                colors = CardDefaults.defaultColors(color = Color.Transparent),
                                cornerRadius = 0.dp,
                                showIndication = true,
                                onClick = {
                                    if (state.selectionMode) onToggleSelection(file) else onItem(file)
                                },
                                onLongPress = {
                                    if (state.selectionMode) onToggleSelection(file) else onEnterSelection(file)
                                },
                            ) {
                                BasicComponent(
                                    title = file.name,
                                    summary = meta,
                                    modifier = Modifier.fillMaxWidth(),
                                    startAction = {
                                        FileTypeIcon(file, Control.listFileIcon)
                                        Spacer(Modifier.width(Space.sm))
                                    },
                                    endActions = {
                                        if (state.selectionMode) {
                                            SelectionCheck(file.id in state.selectedIds) { onToggleSelection(file) }
                                        } else {
                                            TextButton(text = "还原", onClick = { onRestore(file) })
                                        }
                                    },
                                )
                            }
                        }
                    }
                    if (state.paginationError.isNotEmpty()) {
                        item(key = "footer_error", contentType = "footer") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(Space.md),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(state.paginationError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                                TextButton(
                                    text = "重试",
                                    onClick = onRetryMore,
                                    colors = ButtonDefaults.textButtonColors(
                                        color = Color.Transparent,
                                        textColor = MiuixTheme.colorScheme.primary,
                                    ),
                                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    minWidth = 0.dp,
                                )
                            }
                        }
                    } else if (state.hasMore) {
                        item(key = "footer_loading", contentType = "footer") {
                            Box(Modifier.fillMaxWidth().padding(Space.md), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    size = 20.dp,
                                )
                            }
                        }
                    } else if (state.visibleItems.isNotEmpty()) {
                        item(key = "footer_end", contentType = "footer") {
                            Box(Modifier.fillMaxWidth().padding(Space.md), contentAlignment = Alignment.Center) {
                                Text("- 已加载全部内容 -", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
            }
        }

        if (state.selectionMode) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                FloatingToolbar {
                    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SelectionAction(MiuixSymbols.undo, "还原") {
                            if (state.selectedIds.isNotEmpty()) onRestoreSelected()
                        }
                        if (AppGraph.provider.current != com.cloud123.app.core.CloudProvider.GUANGYA) {
                            SelectionAction(MiuixSymbols.delete, "彻底删除", danger = true) {
                                if (state.selectedIds.isNotEmpty()) onDeleteSelected()
                            }
                        }
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
        }
    }
}

@Composable
internal fun TrashConfirmContent(
    title: String,
    message: String,
    confirmText: String,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Text(
        title,
        fontSize = FontSize.title,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = Space.xs),
    )
    Spacer(Modifier.height(Space.xs))
    Text(message, fontSize = FontSize.body, lineHeight = 22.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    if (error.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
    }
    Spacer(Modifier.height(Space.lg))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        TextButton(
            text = "取消",
            onClick = onDismiss,
            enabled = !busy,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        Button(
            onClick = onConfirm,
            enabled = !busy,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = MiuixTheme.colorScheme.onPrimary,
                    ),
                    size = 18.dp,
                )
            } else {
                Text(confirmText, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
internal fun TrashItemContent(
    file: PanFile,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FileTypeIcon(file, 44.dp)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(
                file.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "删除于 ${formatShortDateTime(file.trashedAt)}",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
    if (error.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
    }
    Spacer(Modifier.height(Space.md))
    TextButton(
        text = "还原",
        onClick = onRestore,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    )
    if (AppGraph.provider.current != com.cloud123.app.core.CloudProvider.GUANGYA) {
        Spacer(Modifier.height(Space.xs))
        TextButton(
            text = "彻底删除",
            onClick = onDelete,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColors(
                color = MiuixTheme.colorScheme.error.copy(alpha = 0.1f),
                textColor = MiuixTheme.colorScheme.error,
            ),
        )
    }
    Spacer(Modifier.height(Space.xs))
    TextButton(
        text = "取消",
        onClick = onDismiss,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        minWidth = 0.dp,
    )
}
