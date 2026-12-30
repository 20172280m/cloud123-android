package com.cloud123.app.ui.transfer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.data.OfflineBatchRunner
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.OfflineTaskActions
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.displayMessage
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private val SwipeSecondaryActionColor = Color(0xFFE07A22)

private data class PendingOfflineDelete(
    val tasks: List<OfflineTask>,
    val initialDeleteFiles: Boolean,
    val showDeleteFilesToggle: Boolean,
    val title: String,
    val description: String,
)

@Composable
fun OfflineList(
    bottomClearance: Dp,
    tasks: List<OfflineTask>,
    error: String,
    statusMessage: String = "",
    busy: Boolean = false,
    onDismissStatusMessage: () -> Unit = {},
    onAdd: () -> Unit,
    onRetry: (OfflineTask) -> Unit,
    onDeleteTasks: (tasks: List<OfflineTask>, deleteFiles: Boolean) -> Unit,
    onMoveTasks: (tasks: List<OfflineTask>, targetParentId: String, targetName: String) -> Unit,
    onClearFinished: () -> Unit,
    providerOverride: CloudProvider? = null,
    initialOpenSwipeId: String? = null,
    initialSelectionIds: Set<String> = emptySet(),
    initialShowBatchDeleteDialog: Boolean = false,
) {
    val provider = providerOverride ?: AppGraph.provider.current
    val isGuangya = provider == CloudProvider.GUANGYA
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()

    var openSwipeTaskId by remember { mutableStateOf(initialOpenSwipeId) }
    var selectedIds by remember { mutableStateOf(initialSelectionIds) }
    var pendingDelete by remember {
        mutableStateOf<PendingOfflineDelete?>(
            if (initialShowBatchDeleteDialog && initialSelectionIds.isNotEmpty()) {
                val initTargets = tasks.filter { it.id in initialSelectionIds }
                if (initTargets.isNotEmpty()) {
                    PendingOfflineDelete(
                        tasks = initTargets,
                        initialDeleteFiles = false,
                        showDeleteFilesToggle = true,
                        title = "删除选中的记录",
                        description = "确定要删除选中的 ${initTargets.size} 个任务吗？",
                    )
                } else null
            } else null,
        )
    }
    var deleteFilesChecked by remember(pendingDelete) {
        mutableStateOf(pendingDelete?.initialDeleteFiles == true)
    }
    var showMovePicker by remember { mutableStateOf(false) }
    var showClearFinishedDialog by remember { mutableStateOf(false) }
    var localNotice by remember { mutableStateOf("") }

    // Keep selection coherent when tasks refresh or get deleted.
    LaunchedEffect(tasks) {
        if (selectedIds.isNotEmpty()) {
            val existingIds = tasks.mapTo(hashSetOf()) { it.id }
            val pruned = selectedIds.intersect(existingIds)
            if (pruned != selectedIds) selectedIds = pruned
        }
        if (openSwipeTaskId != null && tasks.none { it.id == openSwipeTaskId }) {
            openSwipeTaskId = null
        }
    }

    // Close any open swipe drawer when scrolling vertically.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && openSwipeTaskId != null) {
            openSwipeTaskId = null
        }
    }

    val selectionMode = selectedIds.isNotEmpty()
    val selectedTasks = remember(tasks, selectedIds) {
        tasks.filter { it.id in selectedIds }
    }
    val allSelected = tasks.isNotEmpty() && selectedIds.size == tasks.size

    BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }

    val enterSelection: (OfflineTask) -> Unit = { task ->
        if (!busy) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            openSwipeTaskId = null
            localNotice = ""
            selectedIds = setOf(task.id)
        }
    }

    val toggleSelection: (OfflineTask) -> Unit = { task ->
        selectedIds = if (task.id in selectedIds) {
            selectedIds - task.id
        } else {
            selectedIds + task.id
        }
    }

    val requestDelete: (List<OfflineTask>, Boolean, Boolean, Boolean) -> Unit = { targetTasks, deleteFiles, isRecordSection, showToggle ->
        if (!busy && targetTasks.isNotEmpty()) {
            openSwipeTaskId = null
            if (!showToggle && !deleteFiles && targetTasks.size == 1 && !targetTasks.first().active) {
                onDeleteTasks(targetTasks, false)
            } else {
                val count = targetTasks.size
                val noun = when {
                    showToggle && isRecordSection -> "记录"
                    isRecordSection -> "任务记录"
                    else -> "任务"
                }
                val title = when {
                    showToggle && isRecordSection -> "删除选中的记录"
                    showToggle -> "删除选中的任务"
                    deleteFiles && count == 1 -> "删除${noun}及文件"
                    deleteFiles -> "删除 $count 条${noun}及文件"
                    count == 1 -> "删除${noun}"
                    else -> "删除 $count 条${noun}"
                }
                val description = when {
                    showToggle -> "确定要删除选中的 $count 个${noun}吗？"
                    deleteFiles -> "将删除所选 $count 条${noun}，并尝试将唯一匹配的对应云盘文件移入回收站。" +
                        "若服务端未返回文件 ID 或存在同名候选文件，将仅删除${noun}并提示结果。"
                    else -> "确认删除所选 $count 条${noun}？云盘中的对应文件不会被删除。"
                }
                pendingDelete = PendingOfflineDelete(
                    tasks = targetTasks,
                    initialDeleteFiles = deleteFiles,
                    showDeleteFilesToggle = showToggle,
                    title = title,
                    description = description,
                )
            }
        }
    }

    pendingDelete?.let { req ->
        val effectiveDeleteFiles = if (req.showDeleteFilesToggle) deleteFilesChecked else req.initialDeleteFiles
        OverlayDialog(
            show = true,
            title = req.title,
            onDismissRequest = { pendingDelete = null },
        ) {
            Text(
                req.description,
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(bottom = if (req.showDeleteFilesToggle) Space.sm else Space.md),
            )
            if (req.showDeleteFilesToggle) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.sm))
                        .clickable { deleteFilesChecked = !deleteFilesChecked }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        state = ToggleableState(deleteFilesChecked),
                        onClick = { deleteFilesChecked = !deleteFilesChecked },
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        text = "同时删除云盘文件",
                        fontSize = FontSize.callout,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (deleteFilesChecked) {
                    Text(
                        text = "仅会将唯一匹配的对应云盘文件移入回收站；若服务端未返回文件 ID 或存在同名候选，将仅删除任务记录并提示结果。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = Space.md),
                    )
                } else {
                    Spacer(Modifier.height(Space.sm))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { pendingDelete = null },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        textColor = MiuixTheme.colorScheme.onSurface,
                    ),
                )
                TextButton(
                    text = if (req.showDeleteFilesToggle) "确定" else if (effectiveDeleteFiles) "确认删除" else "删除",
                    onClick = {
                        val chosenDeleteFiles = effectiveDeleteFiles
                        pendingDelete = null
                        selectedIds = emptySet()
                        onDeleteTasks(req.tasks, chosenDeleteFiles)
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = if (effectiveDeleteFiles) MiuixTheme.colorScheme.error else SwipeSecondaryActionColor,
                        textColor = Color.White,
                    ),
                )
            }
        }
    }

    if (showClearFinishedDialog) {
        OverlayDialog(
            show = true,
            title = "清空已完成记录",
            onDismissRequest = { showClearFinishedDialog = false },
        ) {
            Text(
                "确认清空所有已完成的离线下载记录？云盘中的对应文件不会被删除。",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(bottom = Space.md),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { showClearFinishedDialog = false },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        textColor = MiuixTheme.colorScheme.onSurface,
                    ),
                )
                TextButton(
                    text = "确认清空",
                    onClick = {
                        showClearFinishedDialog = false
                        onClearFinished()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.error,
                        textColor = Color.White,
                    ),
                )
            }
        }
    }

    if (showMovePicker) {
        OrganizeFolderPicker(
            title = "选择搬运目标目录",
            provider = provider,
            onClose = { showMovePicker = false },
            onPick = { targetId, targetName ->
                showMovePicker = false
                val moving = selectedTasks
                selectedIds = emptySet()
                onMoveTasks(moving, targetId, targetName)
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selectionMode) {
                OfflineSelectionHeader(
                    selectedCount = selectedTasks.size,
                    allSelected = allSelected,
                    onCancel = { selectedIds = emptySet() },
                    onToggleAll = {
                        selectedIds = if (allSelected) emptySet() else tasks.mapTo(hashSetOf()) { it.id }
                    },
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (error.isBlank()) {
                            if (isGuangya) "支持磁力、http(s) 及 .torrent · 左滑删除，长按多选"
                            else "左滑可删除，长按可多选搬运"
                        } else error.displayMessage("加载失败，请稍后重试"),
                        fontSize = FontSize.caption,
                        color = if (error.isBlank()) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Space.xs))
                    Button(
                        onClick = onAdd,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Icon(
                            MiuixSymbols.add,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "新建任务",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            val bannerText = statusMessage.ifBlank { localNotice }
            if (bannerText.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.xxs)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.tertiaryContainer)
                        .padding(start = Space.sm, end = Space.xxs, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bannerText,
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {
                            localNotice = ""
                            onDismissStatusMessage()
                        },
                        modifier = Modifier.size(30.dp),
                        minWidth = 0.dp,
                    ) {
                        Icon(
                            MiuixSymbols.close1,
                            contentDescription = "关闭提示",
                            modifier = Modifier.size(14.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            }

            if (tasks.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            MiuixSymbols.sort2,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            "暂无离线任务",
                            fontSize = FontSize.callout,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            "点右上角「新建任务」，粘贴磁力或直链开始离线下载",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
                return@Column
            }

            val (active, failed, done) = remember(tasks) {
                val (act, inact) = tasks.partition { it.active }
                val (dn, fl) = inact.partition { it.success }
                Triple(act, fl, dn)
            }

            val listBottomPadding = if (selectionMode) bottomClearance + 76.dp else bottomClearance

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = listBottomPadding),
            ) {
                if (active.isNotEmpty()) {
                    item(key = "off_header_active", contentType = "header") {
                        OfflineGroupHeader("进行中 ${active.size}")
                    }
                    items(active, key = { it.id }, contentType = { "offline_active" }) { task ->
                        OfflineSwipeRow(
                            task = task,
                            isRecordSection = false,
                            swipeEnabled = !selectionMode && !busy,
                            isOpen = openSwipeTaskId == task.id,
                            selectionMode = selectionMode,
                            selected = task.id in selectedIds,
                            showRetry = false,
                            onOpenChange = { open ->
                                openSwipeTaskId = if (open) task.id else openSwipeTaskId?.takeIf { it != task.id }
                            },
                            onStartDrag = {
                                if (openSwipeTaskId != null && openSwipeTaskId != task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onClick = {
                                if (selectionMode) {
                                    toggleSelection(task)
                                } else if (openSwipeTaskId == task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onLongClick = { enterSelection(task) },
                            onRetry = { onRetry(task) },
                            onDeleteOnly = { requestDelete(listOf(task), false, false, false) },
                            onDeleteWithFiles = { requestDelete(listOf(task), true, false, false) },
                        )
                    }
                }
                if (failed.isNotEmpty()) {
                    item(key = "off_header_failed", contentType = "header") {
                        val label = if (failed.all { it.status == 1 }) "下载失败" else "未完成"
                        OfflineGroupHeader("$label ${failed.size}")
                    }
                    items(failed, key = { it.id }, contentType = { "offline_failed" }) { task ->
                        OfflineSwipeRow(
                            task = task,
                            isRecordSection = false,
                            swipeEnabled = !selectionMode && !busy,
                            isOpen = openSwipeTaskId == task.id,
                            selectionMode = selectionMode,
                            selected = task.id in selectedIds,
                            showRetry = task.status == 1,
                            onOpenChange = { open ->
                                openSwipeTaskId = if (open) task.id else openSwipeTaskId?.takeIf { it != task.id }
                            },
                            onStartDrag = {
                                if (openSwipeTaskId != null && openSwipeTaskId != task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onClick = {
                                if (selectionMode) {
                                    toggleSelection(task)
                                } else if (openSwipeTaskId == task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onLongClick = { enterSelection(task) },
                            onRetry = { onRetry(task) },
                            onDeleteOnly = { requestDelete(listOf(task), false, false, false) },
                            onDeleteWithFiles = { requestDelete(listOf(task), true, false, false) },
                        )
                    }
                }
                if (done.isNotEmpty()) {
                    val showClear = !selectionMode
                    item(key = "off_header_done", contentType = "header") {
                        OfflineGroupHeader("已完成 ${done.size}") {
                            if (showClear) {
                                TextButton(
                                    text = "清空记录",
                                    onClick = { showClearFinishedDialog = true },
                                    colors = ButtonDefaults.textButtonColors(
                                        color = Color.Transparent,
                                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        disabledColor = Color.Transparent,
                                    ),
                                    insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
                                    minWidth = 0.dp,
                                    minHeight = 34.dp,
                                )
                            }
                        }
                    }
                    items(done, key = { it.id }, contentType = { "offline_done" }) { task ->
                        OfflineSwipeRow(
                            task = task,
                            isRecordSection = true,
                            swipeEnabled = !selectionMode && !busy,
                            isOpen = openSwipeTaskId == task.id,
                            selectionMode = selectionMode,
                            selected = task.id in selectedIds,
                            showRetry = false,
                            onOpenChange = { open ->
                                openSwipeTaskId = if (open) task.id else openSwipeTaskId?.takeIf { it != task.id }
                            },
                            onStartDrag = {
                                if (openSwipeTaskId != null && openSwipeTaskId != task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onClick = {
                                if (selectionMode) {
                                    toggleSelection(task)
                                } else if (openSwipeTaskId == task.id) {
                                    openSwipeTaskId = null
                                }
                            },
                            onLongClick = { enterSelection(task) },
                            onRetry = { onRetry(task) },
                            onDeleteOnly = { requestDelete(listOf(task), false, true, false) },
                            onDeleteWithFiles = { requestDelete(listOf(task), true, true, false) },
                        )
                    }
                }
            }
        }

        if (selectionMode) {
            val allDone = selectedTasks.isNotEmpty() && selectedTasks.all { it.success }
            OfflineSelectionBottomBar(
                canDelete = !busy,
                canMove = !busy,
                onMove = {
                    if (selectedTasks.none { it.success }) {
                        localNotice = "请先等待任务完成后再搬运云盘文件"
                    } else {
                        localNotice = ""
                        showMovePicker = true
                    }
                },
                onDelete = {
                    requestDelete(selectedTasks, false, allDone, true)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomClearance + Space.xs),
            )
        }
    }
}

@Composable
private fun OfflineSelectionHeader(
    selectedCount: Int,
    allSelected: Boolean,
    onCancel: () -> Unit,
    onToggleAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            text = "取消",
            onClick = onCancel,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            ),
            insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        )
        Text(
            text = "已选 $selectedCount 项",
            fontSize = FontSize.callout,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = Space.xs),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            text = if (allSelected) "取消全选" else "全选",
            onClick = onToggleAll,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
            ),
            insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        )
    }
}

@Composable
private fun OfflineSelectionBottomBar(
    canDelete: Boolean,
    canMove: Boolean,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(horizontal = Space.md)) {
        FloatingToolbar(
            outSidePadding = PaddingValues(0.dp),
            showDivider = true,
        ) {
            Row(
                modifier = Modifier
                    .width(220.dp)
                    .height(60.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OfflineBarAction(
                    icon = MiuixSymbols.moveFile,
                    label = "搬运",
                    enabled = canMove,
                    onClick = onMove,
                )
                OfflineBarAction(
                    icon = MiuixSymbols.delete,
                    label = "删除",
                    danger = true,
                    enabled = canDelete,
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun RowScope.OfflineBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = when {
        !enabled -> MiuixTheme.colorScheme.onSurfaceVariantActions
        danger -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurface
    }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .weight(1f)
            .height(50.dp),
        minWidth = 0.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = color)
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OfflineGroupHeader(title: String, action: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.sm, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            fontSize = FontSize.callout,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OfflineSwipeRow(
    task: OfflineTask,
    isRecordSection: Boolean,
    swipeEnabled: Boolean,
    isOpen: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    showRetry: Boolean,
    onOpenChange: (Boolean) -> Unit,
    onStartDrag: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRetry: () -> Unit,
    onDeleteOnly: () -> Unit,
    onDeleteWithFiles: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val firstActionWidth = if (isRecordSection) 80.dp else 76.dp
    val secondActionWidth = if (isRecordSection) 98.dp else 92.dp
    val totalActionWidth = firstActionWidth + secondActionWidth
    val maxSwipePx = with(density) { totalActionWidth.toPx() }
    val offsetX = remember(task.id) { Animatable(if (isOpen && swipeEnabled) -maxSwipePx else 0f) }
    var cardHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(isOpen, swipeEnabled, maxSwipePx) {
        val target = if (isOpen && swipeEnabled) -maxSwipePx else 0f
        if (offsetX.value != target) {
            offsetX.animateTo(
                targetValue = target,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    val draggableState = rememberDraggableState { delta ->
        if (!swipeEnabled) return@rememberDraggableState
        val next = (offsetX.value + delta).coerceIn(-maxSwipePx, 0f)
        scope.launch { offsetX.snapTo(next) }
    }

    val cardShape = RoundedCornerShape(Radius.md)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.xxs)
            .clip(cardShape),
    ) {
        if (swipeEnabled && offsetX.value < -0.5f) {
            val actionHeight = if (cardHeightPx > 0) with(density) { cardHeightPx.toDp() } else 72.dp
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(totalActionWidth)
                    .height(actionHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SwipeActionButton(
                    text = if (isRecordSection) "删除任务\n记录" else "删除任务",
                    backgroundColor = SwipeSecondaryActionColor,
                    modifier = Modifier
                        .width(firstActionWidth)
                        .fillMaxHeight(),
                    onClick = onDeleteOnly,
                )
                SwipeActionButton(
                    text = if (isRecordSection) "删除任务\n记录及文件" else "删除任务\n及文件",
                    backgroundColor = MiuixTheme.colorScheme.error,
                    modifier = Modifier
                        .width(secondActionWidth)
                        .fillMaxHeight(),
                    onClick = onDeleteWithFiles,
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { cardHeightPx = it.height }
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .then(
                    if (swipeEnabled) {
                        Modifier.draggable(
                            state = draggableState,
                            orientation = Orientation.Horizontal,
                            onDragStarted = { onStartDrag() },
                            onDragStopped = { velocity ->
                                val shouldOpen = velocity < -600f ||
                                    (velocity <= 600f && offsetX.value < -maxSwipePx * 0.35f)
                                val target = if (shouldOpen) -maxSwipePx else 0f
                                onOpenChange(shouldOpen)
                                scope.launch {
                                    offsetX.animateTo(
                                        targetValue = target,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            },
                        )
                    } else Modifier,
                )
                .then(
                    if (selected) Modifier.border(1.5.dp, MiuixTheme.colorScheme.primary, cardShape)
                    else Modifier,
                )
                .clip(cardShape)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xs),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    Checkbox(
                        state = ToggleableState(selected),
                        onClick = onClick,
                        modifier = Modifier.padding(end = Space.xs),
                    )
                }
                FileTypeIcon(fileName = task.name, size = 44.dp)
                Spacer(Modifier.width(Space.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.name,
                        fontSize = FontSize.callout,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    val meta = OfflineTaskActions.metaLine(task).let { raw ->
                        if (task.status == 1) raw.displayMessage("下载失败，请重试") else raw
                    }
                    Text(
                        text = meta,
                        fontSize = FontSize.caption,
                        color = if (task.status == 1) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (task.active) {
                        Spacer(Modifier.height(6.dp))
                        val progress = task.progress.coerceIn(0, 100) / 100f
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier.fillMaxWidth(),
                            height = 3.dp,
                        )
                    } else {
                        val stamp = if (task.success) task.finishedAt else task.createdAt
                        if (stamp > 0) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = formatShortDateTime(stamp),
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                if (showRetry && !selectionMode) {
                    Spacer(Modifier.width(Space.xs))
                    TextButton(
                        text = "重试",
                        onClick = onRetry,
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.tertiaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                            disabledColor = Color.Transparent,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 5.dp),
                        minWidth = 0.dp,
                        minHeight = 30.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeActionButton(
    text: String,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(backgroundColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OfflineAddSheet(onDismiss: () -> Unit, onFinished: () -> Unit) {
    val runner = AppGraph.offlineBatch
    val folderContext = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(runner) { com.cloud123.app.core.AccountStorage.preferences(folderContext, "cloud123_offline_target") }
    var folder by remember(runner) { mutableStateOf(prefs.getString("folder", "").orEmpty()) }
    var label by remember(runner) { mutableStateOf(prefs.getString("label", "网盘默认目录").orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    val state by runner.state.collectAsState()
    val links = remember(state.text) { com.cloud123.app.data.OfflineBatchRules.links(state.text) }
    val isGuangya = AppGraph.provider.current == CloudProvider.GUANGYA
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var torrentStatus by remember { mutableStateOf("") }
    var torrentBusy by remember { mutableStateOf(false) }
    val torrentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || torrentBusy) return@rememberLauncherForActivityResult
        torrentBusy = true
        torrentStatus = "正在解析种子文件…"
        scope.launch {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        readBoundedTorrent(input)
                    } ?: error("无法读取种子文件")
                }
                val fileName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "task.torrent" } ?: "task.torrent"
                val resolved = AppGraph.offline.resolveTorrent(fileName, bytes)
                if (folder.isBlank()) AppGraph.offline.submit(resolved.resourceId, resolved.fileIds)
                else AppGraph.offline.submitToFolder(resolved.resourceId, resolved.fileIds, folder)
                resolved
            }.onSuccess { resolved ->
                torrentBusy = false
                torrentStatus = "已提交种子离线任务：${resolved.name}"
                onFinished()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                torrentBusy = false
                torrentStatus = err.message ?: "种子解析失败"
            }
        }
    }
    if (picking) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { picking = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            com.cloud123.app.ui.organize.OrganizeFolderPicker(title = "离线保存位置", selectedId = folder,
                onClose = { picking = false }, onPick = { id, name ->
                    folder = id
                    label = name
                    prefs.edit().putString("folder", id).putString("label", name).apply()
                    picking = false
                })
        }
        return
    }
    AppSheet(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(text = "保存到  $label  ›", modifier = Modifier.weight(1f),
                enabled = !state.running && !torrentBusy, onClick = { picking = true })
            if (folder.isNotBlank()) TextButton(text = "恢复默认", enabled = !state.running && !torrentBusy, onClick = {
                folder = ""
                label = "网盘默认目录"
                prefs.edit().remove("folder").remove("label").apply()
            })
        }
        OfflineAddContent(
            state = state,
            links = links,
            onFinished = onFinished,
            onText = runner::setText,
            retry = { runner.start(retryFailed = true, targetParentId = folder) },
            clearUnknown = { runner.clearUnknown(it) },
            stop = runner::stop,
            start = { runner.start(targetParentId = folder) },
            torrentAction = if (isGuangya) {
                {
                    if (torrentStatus.isNotBlank()) {
                        Text(
                            torrentStatus,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = Space.xs),
                        )
                    }
                    TextButton(
                        text = if (torrentBusy) "正在上传解析 .torrent…" else "选择 .torrent 种子文件提交",
                        enabled = !torrentBusy && !state.running,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { torrentLauncher.launch(arrayOf("application/x-bittorrent", "*/*")) },
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.secondaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                    Spacer(Modifier.height(Space.xs))
                }
            } else null,
        )
    }
}

private const val MAX_TORRENT_BYTES = 10 * 1024 * 1024

private fun readBoundedTorrent(input: java.io.InputStream): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val remaining = MAX_TORRENT_BYTES - out.size() + 1
        val n = input.read(buf, 0, minOf(buf.size, remaining))
        if (n < 0) break
        if (n == 0) continue
        require(out.size() + n <= MAX_TORRENT_BYTES) { "种子文件超过 10 MB 上限，请选择有效的 .torrent 文件" }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

@Composable
internal fun OfflineAddContent(
    state: OfflineBatchRunner.State,
    links: List<String>,
    onFinished: () -> Unit,
    onText: (String) -> Unit,
    retry: () -> Unit,
    clearUnknown: (String) -> Unit,
    stop: () -> Unit,
    start: () -> Unit,
    torrentAction: (@Composable () -> Unit)? = null,
) {
    Text("离线下载", fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
    Spacer(Modifier.height(Space.xs))
    Text("每行一条 magnet: 或 http(s) 链接，最多100条。关闭面板后当前批次仍会继续；进程退出不自动重发提交。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Spacer(Modifier.height(Space.sm))
    torrentAction?.invoke()
    TextField(
        value = state.text,
        onValueChange = onText,
        enabled = !state.running,
        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 180.dp),
        label = "magnet:?xt=urn:btih:…",
        useLabelAsPlaceholder = true,
    )
    Text("已识别 ${links.size} 条" + if (links.size > 100) "，本批仅处理前100条" else "", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    if (state.message.isNotEmpty()) Text(state.message, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
    if (state.items.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp), contentPadding = PaddingValues(vertical = Space.xs)) {
            items(state.items, key = { it.url }) { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = Space.xs)) {
                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
                    Text(item.message, fontSize = FontSize.caption, color = when (item.phase) {
                        OfflineBatchRunner.Phase.OK, OfflineBatchRunner.Phase.EXISTS -> MiuixTheme.colorScheme.primary
                        OfflineBatchRunner.Phase.FAILED, OfflineBatchRunner.Phase.UNKNOWN -> MiuixTheme.colorScheme.error
                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    })
                    if (item.phase == OfflineBatchRunner.Phase.UNKNOWN && item.resourceId.isNotBlank()) {
                        TextButton(
                            text = "已核对任务列表，解除保护",
                            enabled = !state.running,
                            onClick = { clearUnknown(item.url) },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        TextButton(
            text = if (state.running) "后台继续" else "关闭",
            onClick = onFinished,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        TextButton(
            text = "重试失败",
            enabled = !state.running && state.items.any { it.phase == OfflineBatchRunner.Phase.FAILED },
            onClick = retry,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        Spacer(Modifier.weight(1f))
        if (state.running) TextButton(
            text = if (state.stopping) "停止中…" else "停止",
            onClick = stop,
            enabled = !state.stopping,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        else TextButton(
            text = "开始 / 继续",
            onClick = start,
            enabled = links.isNotEmpty(),
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
    }
    Spacer(Modifier.height(Space.xs))
}
