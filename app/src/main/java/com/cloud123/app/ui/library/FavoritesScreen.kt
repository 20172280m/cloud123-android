package com.cloud123.app.ui.library

import com.cloud123.app.ui.userMessage
import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Button
import com.cloud123.app.ui.components.CloudSearch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.FAVORITE_FILTER_ALL
import com.cloud123.app.data.FAVORITE_GROUP_MAX_DEPTH
import com.cloud123.app.data.FAVORITE_GROUP_NAME_MAX_LENGTH
import com.cloud123.app.data.FAVORITE_NOTE_MAX_LENGTH
import com.cloud123.app.data.FAVORITE_RECENT_LIMIT
import com.cloud123.app.data.FavoriteDisplayStats
import com.cloud123.app.data.FavoriteEntry
import com.cloud123.app.data.FavoriteFolderStats
import com.cloud123.app.data.FavoriteGroup
import com.cloud123.app.data.FavoriteGroupNode
import com.cloud123.app.data.FavoriteSort
import com.cloud123.app.data.FavoriteSortKey
import com.cloud123.app.data.FolderSizeStore
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.data.UNGROUPED_GROUP_ID
import com.cloud123.app.data.favoriteDisplayStats
import com.cloud123.app.data.favoriteGroupScope
import com.cloud123.app.data.favoriteGroupUsage
import com.cloud123.app.data.favoriteMatches
import com.cloud123.app.data.favoriteSnapshotFile
import com.cloud123.app.data.recentFavorites
import com.cloud123.app.data.sortFavorites
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class SortDimension(val key: FavoriteSortKey, val label: String, val defaultAscending: Boolean)

private val FAVORITE_SORT_DIMENSIONS = listOf(
    SortDimension(FavoriteSortKey.NAME, "名称", true),
    SortDimension(FavoriteSortKey.TIME, "收藏时间", false),
    SortDimension(FavoriteSortKey.SIZE, "大小", false),
)

/**
 * 收藏夹：本地书签式收藏中心，支持分组、备注、搜索、排序与批量管理。
 * 收藏只存本机，按云端 fileId 关联；进入页面批量刷新名称 / 大小快照。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(
    onClose: () -> Unit,
    onOpen: (PanFile) -> Unit = {},
) {
    LocalLibraryStore.revision
    val allItems = LocalLibraryStore.favorites()
    val groups = LocalLibraryStore.favoriteGroups()
    val groupTree = LocalLibraryStore.favoriteGroupTree()

    var query by remember { mutableStateOf("") }
    var activeGroupId by remember { mutableStateOf(FAVORITE_FILTER_ALL) }
    var sortKey by remember { mutableStateOf(FavoriteSortKey.TIME) }
    var ascending by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val selectionMode = selectedIds.isNotEmpty()
    BackHandler(enabled = selectionMode) { selectedIds = emptySet() }

    val account = AccountStorage.namespace
    var fileIndex by remember { mutableStateOf<Map<String, PanFile>>(emptyMap()) }
    var folderStats by remember(account) { mutableStateOf<Map<String, FavoriteFolderStats>>(emptyMap()) }
    var loadingFolderIds by remember(account) { mutableStateOf<Set<String>>(emptySet()) }
    var missingCount by remember { mutableStateOf(0) }
    var refreshError by remember { mutableStateOf("") }

    var menuFor by remember { mutableStateOf<String?>(null) }
    var noteTarget by remember { mutableStateOf<FavoriteEntry?>(null) }
    var noteText by remember { mutableStateOf("") }
    var noteError by remember { mutableStateOf("") }

    var showGroupEdit by remember { mutableStateOf(false) }
    var groupEditing by remember { mutableStateOf<FavoriteGroup?>(null) }
    var groupParentId by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var groupError by remember { mutableStateOf("") }

    var showManage by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var pickerForSelection by remember { mutableStateOf(false) }
    var pickerTargetId by remember { mutableStateOf("") }
    var pickerError by remember { mutableStateOf("") }

    var confirmDeleteGroup by remember { mutableStateOf<FavoriteGroup?>(null) }
    var confirmUnstarIds by remember { mutableStateOf<Set<String>?>(null) }
    var toastMessage by remember { mutableStateOf("") }
    var openingFileId by remember { mutableStateOf("") }
    val uiScope = rememberCoroutineScope()

    fun toast(message: String) {
        toastMessage = message
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage.isNotEmpty()) {
            delay(1800)
            toastMessage = ""
        }
    }

    val folderIds = remember(allItems) {
        allItems.filter { it.isFolder }.map { it.fileId }
    }

    LaunchedEffect(allItems.size, folderIds, account) {
        if (allItems.isEmpty()) return@LaunchedEffect
        val cached = buildMap {
            for (id in folderIds) {
                val size = FolderSizeStore.get(id, account) ?: continue
                val counts = FolderSizeStore.counts(id, account)
                put(id, FavoriteFolderStats(size, counts?.first, counts?.second))
            }
        }
        if (cached.isNotEmpty()) {
            folderStats = folderStats + cached
        }

        var existingFolderIds = folderIds
        refreshError = ""
        try {
            val files = AppGraph.files.filesByIds(allItems.map { it.fileId })
            if (account != AccountStorage.namespace) return@LaunchedEffect
            LocalLibraryStore.refreshFavoriteMetadata(files)
            fileIndex = files.associateBy { it.id }
            missingCount = (allItems.size - files.size).coerceAtLeast(0)
            existingFolderIds = files.filter { it.isFolder }.map { it.id }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            refreshError = error.userMessage("刷新收藏信息失败")
        }

        val toFetch = existingFolderIds.filter { id ->
            val current = folderStats[id]
            current == null || current.fileCount == null || current.dirCount == null
        }
        if (toFetch.isEmpty()) return@LaunchedEffect
        loadingFolderIds = loadingFolderIds + toFetch
        val semaphore = Semaphore(3)
        try {
            coroutineScope {
                toFetch.map { id ->
                    async {
                        semaphore.withPermit {
                            try {
                                val stats = AppGraph.files.folderStats(id)
                                if (account != AccountStorage.namespace) return@withPermit
                                FolderSizeStore.put(id, stats.size, stats.files, stats.dirs, account)
                                folderStats = folderStats + (id to FavoriteFolderStats(stats.size, stats.files, stats.dirs))
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                // 单目录统计失败时保留缓存或回退显示「文件夹」，不阻塞整体列表。
                            } finally {
                                loadingFolderIds = loadingFolderIds - id
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            loadingFolderIds = loadingFolderIds - toFetch.toSet()
        }
    }


    fun open(item: FavoriteEntry) {
        if (selectionMode) {
            selectedIds = if (item.fileId in selectedIds) selectedIds - item.fileId else selectedIds + item.fileId
            return
        }
        val cached = fileIndex[item.fileId]
        if (cached != null) {
            onOpen(cached)
            return
        }
        // 批量刷新没覆盖到（刷新失败 / 刚收藏）时点开条目：按需取一次元数据，取不到才视为失效。
        if (openingFileId == item.fileId) return
        openingFileId = item.fileId
        uiScope.launch {
            try {
                val files = AppGraph.files.filesByIds(listOf(item.fileId))
                val file = files.firstOrNull()
                if (file == null) {
                    missingCount = maxOf(missingCount, 1)
                    toast("该文件已失效（可能已被删除或移动）")
                } else {
                    LocalLibraryStore.refreshFavoriteMetadata(files)
                    fileIndex = fileIndex + (item.fileId to file)
                    missingCount = (allItems.size - fileIndex.size).coerceAtLeast(0)
                    onOpen(file)
                }
            } catch (error: Exception) {
                toast(error.userMessage("读取文件信息失败，请稍后重试"))
            } finally {
                openingFileId = ""
            }
        }
    }

    fun toggleSelection(item: FavoriteEntry) {
        selectedIds = if (item.fileId in selectedIds) selectedIds - item.fileId else selectedIds + item.fileId
    }

    fun openGroupEditor(editing: FavoriteGroup?, parentId: String) {
        groupEditing = editing
        groupParentId = parentId
        groupName = editing?.name.orEmpty()
        groupError = ""
        showGroupEdit = true
    }

    fun newGroupParentId(): String {
        if (activeGroupId == FAVORITE_FILTER_ALL || activeGroupId == UNGROUPED_GROUP_ID) return ""
        val node = groupTree.firstOrNull { it.group.id == activeGroupId } ?: return ""
        return if (node.depth >= FAVORITE_GROUP_MAX_DEPTH) node.group.parentId else activeGroupId
    }

    fun unfavorite(ids: Set<String>) {
        if (ids.isEmpty()) return
        LocalLibraryStore.removeFavorites(ids)
        selectedIds = selectedIds - ids
        toast(if (ids.size > 1) "已取消 ${ids.size} 项收藏" else "已取消收藏")
    }

    FavoritesContent(
        allItems = allItems,
        groups = groups,
        groupTree = groupTree,
        query = query,
        activeGroupId = activeGroupId,
        sortKey = sortKey,
        ascending = ascending,
        sortOpen = sortOpen,
        showFilters = showFilters,
        selectedIds = selectedIds,
        fileIndex = fileIndex,
        folderStats = folderStats,
        loadingFolderIds = loadingFolderIds,
        missingCount = missingCount,
        refreshError = refreshError,
        menuFor = menuFor,
        toastMessage = toastMessage,
        groupPath = LocalLibraryStore::favoriteGroupPath,
        onClose = onClose,
        onCreate = { openGroupEditor(null, newGroupParentId()) },
        onShowFilters = { showFilters = !showFilters },
        onSortOpen = { sortOpen = it },
        onSort = { key, asc -> sortKey = key; ascending = asc },
        onSelection = { selectedIds = it },
        onGroup = { activeGroupId = it; selectedIds = emptySet() },
        onManage = { showManage = true },
        onQuery = { query = it; selectedIds = emptySet() },
        onOpenItem = ::open,
        toggleSelection = ::toggleSelection,
        onMenu = { menuFor = it },
        onEditNote = { item ->
            menuFor = null
            noteTarget = item
            noteText = item.note
            noteError = ""
        },
        onMove = { item ->
            menuFor = null
            pickerForSelection = false
            pickerTargetId = item.fileId
            pickerError = ""
            showPicker = true
        },
        onMoveSelected = {
            pickerForSelection = true
            pickerTargetId = ""
            pickerError = ""
            showPicker = true
        },
        onUnstar = { confirmUnstarIds = it },
    )

    if (showGroupEdit) {
        FavoriteGroupEditSheet(
            editing = groupEditing,
            parentPath = if (groupParentId.isEmpty()) "顶层分组" else LocalLibraryStore.favoriteGroupPath(groupParentId),
            name = groupName,
            error = groupError,
            onNameChange = { groupName = it; groupError = "" },
            onDismiss = { showGroupEdit = false },
            onSave = {
                try {
                    if (groupEditing == null) LocalLibraryStore.createFavoriteGroup(groupName, groupParentId)
                    else LocalLibraryStore.renameFavoriteGroup(groupEditing!!.id, groupName)
                    showGroupEdit = false
                    toast(if (groupEditing == null) "分组已创建" else "分组已重命名")
                } catch (error: Exception) {
                    groupError = error.userMessage("保存分组失败")
                }
            },
        )
    }

    if (showManage) {
        GroupManageSheet(
            nodes = groupTree,
            items = allItems,
            onDismiss = { showManage = false },
            onRename = { group ->
                showManage = false
                openGroupEditor(group, group.parentId)
            },
            onCreateChild = { group ->
                showManage = false
                openGroupEditor(null, group.id)
            },
            onDelete = { group ->
                showManage = false
                confirmDeleteGroup = group
            },
        )
    }

    if (showPicker) {
        FavoriteGroupPickerSheet(
            nodes = groupTree,
            currentGroupId = if (pickerForSelection) "" else allItems.firstOrNull { it.fileId == pickerTargetId }?.groupId.orEmpty(),
            error = pickerError,
            onDismiss = { showPicker = false },
            onPick = { groupId ->
                try {
                    if (pickerForSelection) {
                        LocalLibraryStore.moveFavorites(selectedIds, groupId)
                        selectedIds = emptySet()
                    } else {
                        LocalLibraryStore.moveFavorites(setOf(pickerTargetId), groupId)
                    }
                    showPicker = false
                    toast("已移动到「${LocalLibraryStore.favoriteGroupPath(groupId)}」")
                } catch (error: Exception) {
                    pickerError = error.userMessage("移动分组失败")
                }
            },
            onCreateGroup = {
                showPicker = false
                openGroupEditor(null, "")
            },
        )
    }

    noteTarget?.let { item ->
        FavoriteNoteEditSheet(
            title = item.name,
            value = noteText,
            error = noteError,
            onValueChange = { noteText = it.take(FAVORITE_NOTE_MAX_LENGTH); noteError = "" },
            onDismiss = { noteTarget = null },
            onSave = {
                LocalLibraryStore.setFavoriteNote(item.fileId, noteText)
                noteTarget = null
                toast(if (noteText.isBlank()) "备注已清除" else "备注已保存")
            },
        )
    }

    confirmDeleteGroup?.let { group ->
        OverlayDialog(
            show = true,
            title = "删除分组",
            onDismissRequest = { confirmDeleteGroup = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("删除「${group.name}」后，子分组会上提一级，组内收藏会移到上级分组（顶层则移入未分组）；收藏本身不会被取消。")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { confirmDeleteGroup = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "删除",
                            onClick = {
                            try {
                                LocalLibraryStore.deleteFavoriteGroup(group.id)
                                if (activeGroupId == group.id) activeGroupId = FAVORITE_FILTER_ALL
                                confirmDeleteGroup = null
                                toast("分组已删除，收藏未受影响")
                            } catch (error: Exception) {
                                toast(error.userMessage("删除分组失败"))
                            }
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    confirmUnstarIds?.let { ids ->
        OverlayDialog(
            show = true,
            title = "取消收藏",
            onDismissRequest = { confirmUnstarIds = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        if (ids.size > 1) "确定取消所选 ${ids.size} 项收藏吗？云端文件不会被删除。"
                        else "确定取消收藏「${allItems.firstOrNull { it.fileId == ids.first() }?.name.orEmpty()}」吗？云端文件不会被删除。",
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "再想想",
                            onClick = { confirmUnstarIds = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消收藏",
                            onClick = {
                            unfavorite(ids)
                            confirmUnstarIds = null
                        },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteSearchBar(value: String, onChange: (String) -> Unit) {
    CloudSearch(value, onChange, "搜索收藏名称或备注")
}

private fun formatFavoriteCount(value: Long): String =
    if (value >= 100_000L) String.format(Locale.CHINA, "%.1f万", value / 10_000.0)
    else NumberFormat.getIntegerInstance().format(value)

@Composable
private fun SummaryCard(
    stats: FavoriteDisplayStats,
    loadingFolderCount: Int,
    recent: List<FavoriteEntry>,
    missingCount: Int,
    refreshError: String,
    onRecentClick: (FavoriteEntry) -> Unit,
) {
    val (thirdValue, thirdLabel) = when {
        stats.folderCount > 0 && stats.directFileCount == 0 -> {
            if (stats.hasFolderCounts) formatFavoriteCount(stats.containedFileCount) to "内含文件"
            else formatFavoriteCount(stats.folderCount.toLong()) to "文件夹"
        }
        stats.folderCount == 0 -> formatFavoriteCount(stats.directFileCount.toLong()) to "文件"
        stats.hasFolderCounts -> formatFavoriteCount(stats.totalFileCount) to "文件总数"
        else -> "${stats.folderCount} / ${stats.directFileCount}" to "文件夹 / 文件"
    }
    val summaryDetail = buildList {
        when {
            stats.folderCount > 0 && stats.directFileCount > 0 ->
                add("${stats.folderCount} 个文件夹 · ${stats.directFileCount} 个单文件")
            stats.folderCount > 0 && stats.hasFolderCounts -> {
                if (stats.containedDirCount > 0L) {
                    add("${stats.folderCount} 个文件夹（含 ${formatFavoriteCount(stats.containedDirCount)} 个子文件夹）")
                } else {
                    add("${stats.folderCount} 个文件夹")
                }
            }
        }
        if (stats.totalBytes > 0L) {
            add(if (stats.folderCount > 0) "共 ${formatSize(stats.totalBytes)}" else "文件总大小 ${formatSize(stats.totalBytes)}")
        }
        when {
            loadingFolderCount > 0 -> add("统计目录中…")
            stats.folderCount > 0 && !stats.hasFolderCounts -> add("目录内文件数暂不可用")
        }
    }.joinToString(" · ")
    Column(
        Modifier
            .padding(horizontal = Space.md, vertical = Space.sm)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.surface)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.md),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xl)) {
            StatBlock(formatFavoriteCount(stats.total.toLong()), "收藏总数")
            StatBlock(formatFavoriteCount(stats.groupCount.toLong()), "分组")
            StatBlock(thirdValue, thirdLabel)
        }
        if (summaryDetail.isNotEmpty()) {
            Spacer(Modifier.height(Space.xxs))
            Text(summaryDetail, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (missingCount > 0) {
            Spacer(Modifier.height(Space.xs))
            Text(
                "$missingCount 项收藏的文件已失效，可长按选择后取消收藏",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.error,
            )
        }
        if (refreshError.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(
                "收藏信息刷新失败：$refreshError（列表展示本机快照）",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.error,
            )
        }
        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(Space.sm))
            Text("最近收藏", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(Space.xxs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                items(recent, key = { it.fileId }) { item ->
                    Button(
                        onClick = { onRecentClick(item) },
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Text(
                            item.name,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBlock(value: String, label: String, small: Boolean = false) {
    Column {
        Text(
            value,
            fontSize = if (small) FontSize.headline else 26.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun FavoriteFilterChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer),
        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
        minWidth = 0.dp,
        minHeight = 32.dp,
    ) {
        Text(label, fontSize = FontSize.caption, color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.width(5.dp))
        Text("$count", fontSize = FontSize.caption, color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteRow(
    item: FavoriteEntry,
    file: PanFile,
    stats: FavoriteFolderStats?,
    loadingStats: Boolean,
    groupPath: String,
    selected: Boolean,
    selectionMode: Boolean,
    menuVisible: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onNote: () -> Unit,
    onMove: () -> Unit,
    onUnstar: () -> Unit,
) {
    val primaryMeta = if (item.isFolder) {
        when {
            stats != null && stats.fileCount != null -> {
                val fCount = stats.fileCount
                val dCount = stats.dirCount ?: 0L
                if (fCount == 0L && dCount == 0L) {
                    if (stats.size > 0L) "文件夹 · ${formatSize(stats.size)}" else "空文件夹"
                } else {
                    buildList {
                        if (fCount > 0L || dCount == 0L) add("${formatFavoriteCount(fCount)} 个文件")
                        if (dCount > 0L) add("${formatFavoriteCount(dCount)} 个子文件夹")
                        if (stats.size > 0L) add(formatSize(stats.size))
                    }.joinToString(" · ")
                }
            }
            stats != null && stats.size > 0L -> "文件夹 · ${formatSize(stats.size)}"
            loadingStats -> "文件夹 · 统计中…"
            else -> "文件夹"
        }
    } else {
        if (item.size > 0L) formatSize(item.size) else ""
    }
    val secondaryMeta = buildList {
        add("收藏于 ${formatFavoriteTime(item.favoritedAt)}")
        if (groupPath.isNotEmpty()) add(groupPath)
    }.joinToString(" · ")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = if (selectionMode && selected) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent),
        cornerRadius = 0.dp,
        showIndication = true,
        onClick = onOpen,
        onLongPress = onLongPress,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = Space.md, end = 2.dp, top = Space.xs, bottom = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeIcon(file = file, size = 44.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                if (item.isFolder) {
                    Text(
                        primaryMeta,
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        secondaryMeta,
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        buildList {
                            if (primaryMeta.isNotEmpty()) add(primaryMeta)
                            add(secondaryMeta)
                        }.joinToString(" · "),
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.note.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(item.note, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (selectionMode) {
                SelectionCheck(selected, onClick = { onOpen() })
            } else {
                Box {
                    IconButton(onClick = onMenu) {
                        Icon(MiuixSymbols.more, "更多操作", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(20.dp))
                    }
                    if (menuVisible) {
                        OverlayListPopup(show = true, onDismissRequest = onDismissMenu) {
                            ListPopupColumn {
                                BasicComponent(title = if (item.note.isEmpty()) "添加备注" else "编辑备注", onClick = onNote)
                                BasicComponent(title = "移动到分组", onClick = onMove)
                                BasicComponent(
                                    title = "取消收藏",
                                    onClick = onUnstar,
                                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.error),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        insideMargin = PaddingValues(vertical = 11.dp),
        minWidth = 0.dp,
        minHeight = 32.dp,
    ) {
        Icon(icon, null, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun FavoriteGroupEditSheet(
    editing: FavoriteGroup?,
    parentPath: String,
    name: String,
    error: String,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (editing == null) "新建分组" else "重命名分组", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text(parentPath, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            IconButton(onClick = onDismiss) { Icon(MiuixSymbols.close1, "关闭", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
        }
        Spacer(Modifier.height(Space.sm))
        TextField(
            value = name,
            onValueChange = { if (it.length <= FAVORITE_GROUP_NAME_MAX_LENGTH) onNameChange(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = "分组名称",
            useLabelAsPlaceholder = true,
            colors = TextFieldDefaults.textFieldColors(borderColor = if (error.isNotEmpty()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error, modifier = Modifier.weight(1f))
            Text("${name.length}/$FAVORITE_GROUP_NAME_MAX_LENGTH", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "保存",
                onClick = onSave,
                modifier = Modifier.weight(1f),
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
    }
}

@Composable
private fun GroupManageSheet(
    nodes: List<FavoriteGroupNode>,
    items: List<FavoriteEntry>,
    onDismiss: () -> Unit,
    onRename: (FavoriteGroup) -> Unit,
    onCreateChild: (FavoriteGroup) -> Unit,
    onDelete: (FavoriteGroup) -> Unit,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("管理分组", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Icon(MiuixSymbols.close1, "关闭", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
        }
        if (nodes.isEmpty()) {
            Text("还没有分组", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(vertical = Space.md))
        } else {
            nodes.forEach { node ->
                Row(
                    Modifier.fillMaxWidth().padding(start = ((node.depth - 1) * 14).dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(MiuixSymbols.folder, null, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Space.xs))
                    Column(Modifier.weight(1f)) {
                        Text(node.group.name, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${items.count { it.groupId == node.group.id }} 项收藏",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    TextButton(
                        text = "重命名",
                        onClick = { onRename(node.group) },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                    if (node.depth < FAVORITE_GROUP_MAX_DEPTH) {
                        TextButton(
                            text = "子分组",
                            onClick = { onCreateChild(node.group) },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    IconButton(onClick = { onDelete(node.group) }) {
                        Icon(MiuixSymbols.delete, "删除分组", tint = MiuixTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Text(
            "删除分组只会把组内收藏移入上级分组（顶层则移入未分组），不会取消收藏或删除文件。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            modifier = Modifier.padding(top = Space.sm),
        )
    }
}

@Composable
internal fun FavoriteGroupPickerSheet(
    nodes: List<FavoriteGroupNode>,
    currentGroupId: String,
    error: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onCreateGroup: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("移动到分组", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Icon(MiuixSymbols.close1, "关闭", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
        }
        GroupPickRow(
            label = "未分组",
            depth = 1,
            selected = currentGroupId.isEmpty(),
            onClick = { onPick("") },
        )
        nodes.forEach { node ->
            GroupPickRow(
                label = node.group.name,
                depth = node.depth,
                selected = currentGroupId == node.group.id,
                onClick = { onPick(node.group.id) },
            )
        }
        if (error.isNotEmpty()) {
            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp))
        }
        Button(
            onClick = onCreateGroup,
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(vertical = 11.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        ) {
            Icon(MiuixSymbols.add, null, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("新建分组", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun GroupPickRow(label: String, depth: Int, selected: Boolean, onClick: () -> Unit) {
    BasicComponent(
        title = label,
        startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
        endActions = { if (selected) Icon(MiuixSymbols.ok, "已选择", tint = MiuixTheme.colorScheme.primary) },
        modifier = Modifier.fillMaxWidth().padding(start = ((depth - 1) * 16).dp),
        onClick = onClick,
    )
}

@Composable
internal fun FavoriteNoteEditSheet(
    title: String,
    value: String,
    error: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("收藏备注", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text(title, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onDismiss) { Icon(MiuixSymbols.close1, "关闭", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
        }
        Spacer(Modifier.height(Space.sm))
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            minLines = 4,
            maxLines = 7,
            label = "记下为什么收藏它（留空即清除备注）",
            useLabelAsPlaceholder = true,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error, modifier = Modifier.weight(1f))
            Text("${value.length}/$FAVORITE_NOTE_MAX_LENGTH", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "保存",
                onClick = onSave,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
    }
}

private val FAVORITE_TIME_SAME_YEAR = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val FAVORITE_TIME_OTHER_YEAR = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatFavoriteTime(ms: Long): String {
    if (ms <= 0) return "时间未知"
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(ms).atZone(zone)
    val formatter = if (dateTime.year == LocalDate.now(zone).year) FAVORITE_TIME_SAME_YEAR else FAVORITE_TIME_OTHER_YEAR
    return formatter.format(dateTime)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoritesContent(
    allItems: List<FavoriteEntry>,
    groups: List<FavoriteGroup>,
    groupTree: List<FavoriteGroupNode>,
    query: String,
    activeGroupId: String,
    sortKey: FavoriteSortKey,
    ascending: Boolean,
    sortOpen: Boolean,
    showFilters: Boolean,
    selectedIds: Set<String>,
    fileIndex: Map<String, PanFile>,
    folderStats: Map<String, FavoriteFolderStats> = emptyMap(),
    loadingFolderIds: Set<String> = emptySet(),
    missingCount: Int,
    refreshError: String,
    menuFor: String?,
    toastMessage: String,
    groupPath: (String) -> String,
    onClose: () -> Unit,
    onCreate: () -> Unit,
    onShowFilters: () -> Unit,
    onSortOpen: (Boolean) -> Unit,
    onSort: (FavoriteSortKey, Boolean) -> Unit,
    onSelection: (Set<String>) -> Unit,
    onGroup: (String) -> Unit,
    onManage: () -> Unit,
    onQuery: (String) -> Unit,
    onOpenItem: (FavoriteEntry) -> Unit,
    toggleSelection: (FavoriteEntry) -> Unit,
    onMenu: (String?) -> Unit,
    onEditNote: (FavoriteEntry) -> Unit,
    onMove: (FavoriteEntry) -> Unit,
    onMoveSelected: () -> Unit,
    onUnstar: (Set<String>) -> Unit,
) {
    val selectionMode = selectedIds.isNotEmpty()
    val scope = remember(groups, activeGroupId) {
        if (activeGroupId == FAVORITE_FILTER_ALL) null else favoriteGroupScope(groups, activeGroupId)
    }
    val visible = remember(allItems, scope, query, sortKey, ascending, folderStats) {
        sortFavorites(
            allItems.filter { item ->
                (scope == null || item.groupId in scope) && favoriteMatches(item, query)
            },
            FavoriteSort(sortKey, ascending),
            folderStats,
        )
    }
    val stats = remember(allItems, groups.size, folderStats) {
        favoriteDisplayStats(allItems, groups.size, folderStats)
    }
    val recent = remember(allItems) { recentFavorites(allItems, FAVORITE_RECENT_LIMIT) }
    val ungroupedCount = remember(allItems) { favoriteGroupUsage(allItems, UNGROUPED_GROUP_ID) }
    val groupCounts = remember(allItems, groups, groupTree) {
        groupTree.associate { node ->
            val ids = favoriteGroupScope(groups, node.group.id)
            node.group.id to allItems.count { it.groupId in ids }
        }
    }
    val selectedCount = selectedIds.size
    val allVisibleSelected = visible.isNotEmpty() && visible.all { it.fileId in selectedIds }

    fun fileOf(item: FavoriteEntry): PanFile = fileIndex[item.fileId] ?: favoriteSnapshotFile(item)

    Box(Modifier.fillMaxSize()) {
        PageScaffold(
            title = "收藏夹",
            onBack = { if (selectionMode) onSelection(emptySet()) else onClose() },
            showTitle = !selectionMode,
            actions = {
                PageIconButton(onClick = onCreate) {
                    Icon(MiuixSymbols.addFolder, "新建分组", Modifier.size(23.dp))
                }
                Spacer(Modifier.width(24.dp))
                PageIconButton(onClick = onShowFilters) {
                    Icon(MiuixSymbols.filter, "筛选", Modifier.size(23.dp))
                }
                Spacer(Modifier.width(24.dp))
                Box {
                    PageIconButton(onClick = { onSortOpen(true) }) {
                        Icon(MiuixSymbols.sort1, "排序", Modifier.size(23.dp))
                    }
                    if (sortOpen) {
                        OverlayListPopup(
                            show = true,
                            onDismissRequest = { onSortOpen(false) },
                        ) {
                            ListPopupColumn {
                                FAVORITE_SORT_DIMENSIONS.forEach { dimension ->
                                    val selected = sortKey == dimension.key
                                    BasicComponent(
                                        title = dimension.label,
                                        onClick = {
                                            onSort(dimension.key, if (selected) !ascending else dimension.defaultAscending)
                                            onSortOpen(false)
                                        },
                                        endActions = { if (selected) Icon(
                                                        if (ascending) MiuixSymbols.expandLess else MiuixSymbols.expandMore1,
                                                        null,
                                                        tint = MiuixTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    ) },
                                        titleColor = BasicComponentDefaults.titleColor(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) {
            if (selectionMode) {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onSelection(emptySet()) }) {
                        Icon(MiuixSymbols.close1, "退出多选", tint = MiuixTheme.colorScheme.onSurface)
                    }
                    Text("已选 $selectedCount 项", fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        text = if (allVisibleSelected) "取消全选" else "全选",
                        onClick = {
                        onSelection(if (allVisibleSelected) emptySet() else visible.map { it.fileId }.toSet())
                    },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }

            if (allItems.isEmpty() && groups.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp).padding(bottom = 64.dp),
                    ) {
                        Box(
                            Modifier.size(100.dp)
                                .shadow(3.dp, CircleShape)
                                .background(MiuixTheme.colorScheme.surface, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MiuixSymbols.favorites, null, modifier = Modifier.size(38.dp), tint = MiuixTheme.colorScheme.onSurface)
                        }
                        Spacer(Modifier.height(Space.lg))
                        Text("还没有收藏", fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            "在文件详情页或多选栏点「收藏」，把文件与文件夹收进这里；收藏只存本机，可分组、写备注。",
                            fontSize = FontSize.sub,
                            lineHeight = 23.sp,
                            textAlign = TextAlign.Center,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.widthIn(max = 300.dp),
                        )
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                    item {
                        SummaryCard(
                            stats = stats,
                            loadingFolderCount = loadingFolderIds.size,
                            recent = recent,
                            missingCount = missingCount,
                            refreshError = refreshError,
                            onRecentClick = { item -> onOpenItem(item) },
                        )
                    }
                    if (showFilters) item {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.md),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            item {
                                FavoriteFilterChip(
                                    label = "全部",
                                    count = allItems.size,
                                    selected = activeGroupId == FAVORITE_FILTER_ALL,
                                    onClick = { onGroup(FAVORITE_FILTER_ALL) },
                                )
                            }
                            item {
                                FavoriteFilterChip(
                                    label = "未分组",
                                    count = ungroupedCount,
                                    selected = activeGroupId == UNGROUPED_GROUP_ID,
                                    onClick = { onGroup(UNGROUPED_GROUP_ID) },
                                )
                            }
                            items(groupTree, key = { it.group.id }) { node ->
                                val count = groupCounts[node.group.id] ?: 0
                                FavoriteFilterChip(
                                    label = ("　".repeat(node.depth - 1)) + node.group.name,
                                    count = count,
                                    selected = activeGroupId == node.group.id,
                                    onClick = { onGroup(node.group.id) },
                                )
                            }
                            if (groupTree.isNotEmpty()) {
                                item {
                                    TextButton(
                                        text = "管理分组",
                                        onClick = { onManage() },
                                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        minWidth = 0.dp,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(Space.xs))
                    }
                    item {
                        FavoriteSearchBar(
                            value = query,
                            onChange = { onQuery(it) },
                        )
                        Spacer(Modifier.height(Space.xs))
                    }
                    if (visible.isEmpty()) {
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(MiuixSymbols.search, null, modifier = Modifier.size(40.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                                Spacer(Modifier.height(Space.sm))
                                Text(
                                    if (query.isNotBlank()) "没有匹配的收藏" else "该分组还没有收藏",
                                    fontSize = FontSize.sub,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    } else {
                        items(visible, key = { it.fileId }, contentType = { "favorite_row" }) { item ->
                            FavoriteRow(
                                item = item,
                                file = fileOf(item),
                                stats = if (item.isFolder) folderStats[item.fileId] else null,
                                loadingStats = item.isFolder && item.fileId in loadingFolderIds,
                                groupPath = if (item.groupId.isEmpty()) "" else groupPath(item.groupId),
                                selected = item.fileId in selectedIds,
                                selectionMode = selectionMode,
                                menuVisible = menuFor == item.fileId,
                                onOpen = { onOpenItem(item) },
                                onLongPress = { if (!selectionMode) toggleSelection(item) },
                                onMenu = { onMenu(item.fileId) },
                                onDismissMenu = { onMenu(null) },
                                onNote = {
                                    onEditNote(item)
                                },
                                onMove = {
                                    onMove(item)
                                },
                                onUnstar = { onMenu(null); onUnstar(setOf(item.fileId)) },
                            )
                            HorizontalDivider(
                                Modifier.padding(start = 56.dp),
                                thickness = Control.hairline,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                        item {
                            Text(
                                "- 共 ${visible.size} 项 -",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.md),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }

                if (selectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MiuixTheme.colorScheme.surface)
                            .navigationBarsPadding()
                            .padding(horizontal = Space.md, vertical = Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        SelectionAction(
                            label = "移动分组",
                            icon = MiuixSymbols.moveFile,
                            modifier = Modifier.weight(1f),
                        ) {
                            onMoveSelected()
                        }
                        SelectionAction(
                            label = "取消收藏",
                            icon = MiuixSymbols.favorites,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (selectedIds.isNotEmpty()) onUnstar(selectedIds)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = toastMessage.isNotEmpty(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (selectionMode) 76.dp else Space.md),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            PageMessage(toastMessage)
        }
    }
}
