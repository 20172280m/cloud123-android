package com.cloud123.app.ui.search

import androidx.compose.foundation.lazy.LazyListState
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Button
import com.cloud123.app.ui.files.SelectionTopBar
import androidx.compose.foundation.layout.navigationBarsPadding
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.initializer
import com.cloud123.app.AppGraph
import com.cloud123.app.core.SearchHistoryStore
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.data.TagRecord
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.isDefinitiveShareLinkFailure
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.data.StorageCleanupScanner
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.rootCrumb
import com.cloud123.app.ui.components.FileListRow
import com.cloud123.app.ui.community.CommunityScreen
import com.cloud123.app.ui.files.BatchDeleteSheet
import com.cloud123.app.ui.files.BatchMoreSheet
import com.cloud123.app.ui.files.DeleteConfirmSheet
import com.cloud123.app.ui.files.SelectionBottomBar
import com.cloud123.app.ui.files.FileActionSheet
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.ui.files.FileDetailSheet
import com.cloud123.app.ui.files.FastlinkSheet
import com.cloud123.app.ui.files.GuangyaTo123Sheet
import com.cloud123.app.ui.files.PikPakToGuangyaSheet
import com.cloud123.app.ui.files.MovePickerSheet
import com.cloud123.app.ui.files.NameInputSheet
import com.cloud123.app.ui.files.SafeBoxMoveSheet
import com.cloud123.app.ui.files.ShareSheet
import com.cloud123.app.ui.library.TagPickerSheet
import com.cloud123.app.ui.rename.BatchRenameScreen
import com.cloud123.app.ui.safebox.SafeBoxSession
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface SearchSheet {
    data class Actions(val file: PanFile) : SearchSheet
    data class Detail(val file: PanFile) : SearchSheet
    data class Rename(val file: PanFile) : SearchSheet
    data class Move(val file: PanFile) : SearchSheet
    data class Delete(val file: PanFile) : SearchSheet
    data class Share(val file: PanFile) : SearchSheet
    data class BatchShare(val files: List<PanFile>) : SearchSheet
    data object BatchMove : SearchSheet
    data class BatchCopy(val files: List<PanFile>) : SearchSheet
    data class BatchMore(val files: List<PanFile>) : SearchSheet
    data object BatchDelete : SearchSheet
    data class BatchTags(val files: List<PanFile>) : SearchSheet
}

/** 整页搜索：返回 + 搜索框 + 历史词 + 结果列表（结果复用文件行的图标与操作）。 */
@Composable
fun SearchScreen(
    onClose: () -> Unit,
    onOpenFolder: (PanFile) -> Unit = {},
    onOpenDirectory: (FolderNavigationTarget) -> Unit = {},
    onOrganize: (List<PanFile>) -> Unit = {},
    onOpenSharedLink: (String) -> Unit = {},
    initialCommunityQuery: String? = null,
    onOpenCommunityShare: ((String, String) -> Unit)? = null,
    onCommunityQueryRestored: () -> Unit = {},
) {
    val vm: SearchViewModel = viewModel(
        factory = viewModelFactory {
            initializer { SearchViewModel(AppGraph.files, SearchHistoryStore(AppGraph.appContext)) }
        },
    )
    val state = vm.state
    var zyQuery by remember { mutableStateOf<String?>(null) }
    var communityQuery by rememberSaveable { mutableStateOf(initialCommunityQuery) }
    var communitySearchQuery by rememberSaveable { mutableStateOf(initialCommunityQuery.orEmpty()) }
    LaunchedEffect(initialCommunityQuery) {
        if (initialCommunityQuery != null) {
            communityQuery = initialCommunityQuery
            communitySearchQuery = initialCommunityQuery
            onCommunityQueryRestored()
        }
    }
    zyQuery?.let { keyword ->
        com.cloud123.app.ui.zy.ZyScreen(
            onClose = { zyQuery = null },
            initialQuery = keyword,
        )
    }
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current

    var sheet by remember { mutableStateOf<SearchSheet?>(null) }
    var toast by remember { mutableStateOf("") }
    var confirmClearCorruptHistory by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    var fastlinkTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var transferTo123Targets by remember { mutableStateOf<List<PanFile>?>(null) }
    var transferToGuangyaTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var batchBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val attemptedShareLinks = remember { mutableSetOf<Triple<CloudProvider, String, String>>() }
    val validShareLinks = remember { mutableSetOf<Triple<CloudProvider, String, String>>() }
    val failedShareLinks = remember { mutableSetOf<Triple<CloudProvider, String, String>>() }
    val selectedFiles = state.results.filter { it.id in selectedIds }
    val tags = LocalLibraryStore.tags().take(10)
    var batchRenameFiles by remember { mutableStateOf<List<PanFile>?>(null) }
    var safeBoxTargets by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var safeBoxBusy by remember { mutableStateOf(false) }
    var safeBoxError by remember { mutableStateOf("") }

    fun searchOrOpenShare(text: String, alreadyDebounced: Boolean = false) {
        val detected = detectSharedLinkProvider(text)
        if (detected != null && detected != activeProvider) {
            // Cross-provider link: never query or rewrite it with the wrong provider's URL.
            vm.search(text)
            return
        }
        val ref = parseSharedLinkForProvider(text, activeProvider)
        if (ref == null) {
            vm.search(text)
            return
        }
        val provider = activeProvider
        val shareUrl = when (provider) {
            CloudProvider.GUANGYA -> GuangyaConfig.shareUrl(ref.shareKey, ref.sharePwd)
            CloudProvider.PIKPAK -> {
                val base = com.cloud123.app.core.PikPakConfig.shareUrl(ref.shareKey)
                if (ref.sharePwd.isNotBlank()) "$base?pass_code=${ref.sharePwd}" else base
            }
            CloudProvider.BAIDU -> {
                val base = com.cloud123.app.core.BaiduConfig.sharePageUrl(ref.shareKey)
                if (ref.sharePwd.isNotBlank()) "$base?pwd=${ref.sharePwd}" else base
            }
            CloudProvider.PAN115 -> {
                val base = "https://115.com/s/${ref.shareKey}"
                if (ref.sharePwd.isNotBlank()) "$base?password=${ref.sharePwd}" else base
            }
            CloudProvider.QUARK -> {
                val base = com.cloud123.app.core.QuarkConfig.sharePageUrl(ref.shareKey)
                if (ref.sharePwd.isNotBlank()) "$base?pwd=${ref.sharePwd}" else base
            }
            CloudProvider.CLOUD123 -> ShareApi.shareUrl(ref.shareKey, ref.sharePwd)
        }
        val key = Triple(provider, ref.shareKey, ref.sharePwd)
        when {
            key in validShareLinks -> {
                vm.setQuery("")
                onOpenSharedLink(shareUrl)
                return
            }
            key in failedShareLinks -> {
                vm.search(text)
                return
            }
            !attemptedShareLinks.add(key) -> return
        }
        scope.launch {
            if (!alreadyDebounced) delay(400)
            if (vm.state.query != text || activeProvider != provider) {
                attemptedShareLinks.remove(key)
                return@launch
            }
            var cacheFailure = false
            try {
                val info = AppGraph.sharedLinks.info(ref)
                if (vm.state.query != text || activeProvider != provider) {
                    attemptedShareLinks.remove(key)
                    return@launch
                }
                if (!info.expired) {
                    validShareLinks += key
                    vm.setQuery("")
                    onOpenSharedLink(shareUrl)
                    return@launch
                }
                cacheFailure = true
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                attemptedShareLinks.remove(key)
                throw cancel
            } catch (error: Exception) {
                // Invalid/unreachable links remain ordinary search text without another error.
                cacheFailure = isDefinitiveShareLinkFailure(error)
            }
            attemptedShareLinks.remove(key)
            if (cacheFailure && vm.state.query == text && activeProvider == provider) failedShareLinks += key
            if (vm.state.query == text && activeProvider == provider) vm.search(text)
        }
    }

    fun closeSheet() {
        sheet = null
    }

    fun download(file: PanFile) {
        AppGraph.downloads.enqueue(file)
            .onSuccess { toast = "已加入下载" }
            .onFailure { toast = it.message ?: "下载失败" }
    }

    fun moveToSafeBox(files: List<PanFile>, password: String? = null) {
        if (files.isEmpty() || safeBoxBusy) return
        scope.launch {
            safeBoxBusy = true
            safeBoxError = ""
            try {
                val boxId = if (SafeBoxSession.unlocked) {
                    SafeBoxSession.fileId
                } else {
                    AppGraph.safeBox.unlock(password.orEmpty()).also { SafeBoxSession.fileId = it }
                }
                AppGraph.files.move(files.map { it.id }, boxId.toString())
                safeBoxTargets = emptyList()
                selectedIds = emptySet()
                toast = "已移入保险箱 ${files.size} 项"
                vm.search()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                safeBoxError = error.message ?: "移入保险箱失败"
            } finally {
                safeBoxBusy = false
            }
        }
    }

    LaunchedEffect(state.query) {
        failedShareLinks.clear()
        selectedIds = emptySet()
        val text = state.query
        if (text.isBlank() || state.searched) return@LaunchedEffect
        delay(320)
        if (vm.state.query == text && !vm.state.searched) {
            searchOrOpenShare(text, alreadyDebounced = true)
        }
    }

    LaunchedEffect(listState, state.results.size, state.hasMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= vm.state.results.size - 4 && !(activeProvider == CloudProvider.PAN115 && vm.state.fileTypeFilter == FileTypeFilter.OTHER)) vm.loadMore() }
    }

    BackHandler {
        if (communityQuery != null) communityQuery = null
        else if (confirmClearCorruptHistory) confirmClearCorruptHistory = false
        else if (selectedIds.isNotEmpty()) selectedIds = emptySet() else onClose()
    }

    Box(modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        SearchContent(
            state = state,
            selectedIds = selectedIds,
            tags = tags,
            history = vm.history,
            historyError = vm.historyError,
            historyRecoveryAvailable = vm.historyRecoveryAvailable,
            showCloud123Portals = activeProvider == CloudProvider.CLOUD123,
            pan115 = activeProvider == CloudProvider.PAN115,
            listState = listState,
            onClose = onClose,
            onOpenFolder = onOpenFolder,
            onSelection = { selectedIds = it },
            onActions = { sheet = SearchSheet.Actions(it) },
            onZy = { zyQuery = it },
            onCommunity = {
                communityQuery = it
                communitySearchQuery = it
            },
            onRemember = { vm.rememberTerm() },
            onSearch = { searchOrOpenShare(state.query) },
            onSearchTerm = { searchOrOpenShare(it) },
            onLoadMore = { vm.loadMore() },
            onRetryMore = { vm.loadMore(retry = true) },
            onHideKeyboard = { keyboard?.hide() },
            onSetQuery = { text ->
                if (text != vm.state.query) failedShareLinks.clear()
                vm.setQuery(text)
            },
            onSetFileTypeFilter = vm::setFileTypeFilter,
            onClearHistory = vm::clearHistory,
            onCopyHistoryRecovery = {
                vm.historyRecoveryRaw()?.let { raw ->
                    clipboard.setText(AnnotatedString(raw))
                    toast = "已复制原始搜索历史，请先另存备份"
                }
            },
            onClearCorruptHistory = { confirmClearCorruptHistory = true },
        )

        if (confirmClearCorruptHistory) {
            OverlayDialog(
                show = true,
                title = "清除损坏搜索历史？",
                onDismissRequest = { confirmClearCorruptHistory = false },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text("原始 JSON 已保留。请先复制并另存；确认后才清除并重建搜索历史。", color = MiuixTheme.colorScheme.onSurface)
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            modifier = Modifier.weight(1f), text = "取消", onClick = { confirmClearCorruptHistory = false },
                            colors = ButtonDefaults.textButtonColors(), insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                        )
                        TextButton(
                            modifier = Modifier.weight(1f), text = "清除并重建",
                            onClick = {
                                vm.clearCorruptHistory()
                                toast = vm.historyError.ifBlank { "已清除损坏搜索历史" }
                                confirmClearCorruptHistory = false
                            },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                        )
                    }
                }
            }
        }

        if (selectedIds.isNotEmpty()) {
            SelectionBottomBar(
                onMove = { sheet = SearchSheet.BatchMove },
                onCopy = { if (selectedFiles.isNotEmpty()) sheet = SearchSheet.BatchCopy(selectedFiles) },
                onRename = { if (selectedFiles.isNotEmpty()) batchRenameFiles = selectedFiles },
                onDelete = { sheet = SearchSheet.BatchDelete },
                onShare = { sheet = SearchSheet.BatchShare(selectedFiles) },
                onMore = { if (selectedFiles.isNotEmpty()) sheet = SearchSheet.BatchMore(selectedFiles) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(bottom = 12.dp),
            )
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
        }

        communityQuery?.let { keyword ->
            CommunityScreen(
                onClose = { communityQuery = null },
                onOpenTransfer = { link ->
                    val openCommunityShare = onOpenCommunityShare
                    if (openCommunityShare != null) {
                        openCommunityShare(link, communitySearchQuery)
                    } else {
                        communityQuery = null
                        onOpenSharedLink(link)
                    }
                },
                initialQuery = keyword,
                onQueryChanged = { communitySearchQuery = it },
            )
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    val panActions = com.cloud123.app.ui.files.pan115ActionsFor(activeProvider, ::closeSheet, { vm.search() })
    when (val target = sheet) {
        null -> Unit
        is SearchSheet.Actions -> FileActionSheet(
            pan115 = panActions(target.file),
            file = target.file,
            onDismiss = ::closeSheet,
            onDetail = { sheet = SearchSheet.Detail(target.file) },
            onRename = { sheet = SearchSheet.Rename(target.file) },
            onMove = { sheet = SearchSheet.Move(target.file) },
            onDelete = { sheet = SearchSheet.Delete(target.file) },
            onDownload = {
                val file = target.file
                closeSheet()
                download(file)
            },
            onShare = { sheet = SearchSheet.Share(target.file) },
            onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                {
                    val file = target.file
                    closeSheet()
                    transferTo123Targets = listOf(file)
                }
            } else null,
            onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                {
                    val file = target.file
                    closeSheet()
                    transferToGuangyaTargets = listOf(file)
                }
            } else null,
        )

        is SearchSheet.Detail -> {
            var resolvedCrumbs by remember(target.file.id) { mutableStateOf<List<Crumb>>(emptyList()) }
            var resolvedLocation by remember(target.file.id) { mutableStateOf("搜索结果") }
            LaunchedEffect(target.file.id) {
                val pid = target.file.parentId.ifBlank { "0" }
                val crumbs = StorageCleanupScanner.resolveFolderCrumbs(AppGraph.files, pid)
                resolvedCrumbs = crumbs
                resolvedLocation = crumbs.joinToString(" > ") { it.name }.ifBlank { "根目录" }
            }
            FileDetailSheet(
                pan115 = panActions(target.file),
                file = target.file,
                location = resolvedLocation,
                onDismiss = ::closeSheet,
                onOpenLocation = {
                    val pid = target.file.parentId.ifBlank { "0" }
                    val crumbs = resolvedCrumbs
                    closeSheet()
                    onOpenDirectory(
                        FolderNavigationTarget(
                            folderId = pid,
                            folderName = crumbs.lastOrNull()?.name.orEmpty(),
                            crumbs = crumbs,
                        ),
                    )
                },
                onOpenDirectory = { folderTarget ->
                    closeSheet()
                    onOpenDirectory(folderTarget)
                },
                onFilesChanged = { vm.search() },
                onFastlink = if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA) {
                    {
                        val file = target.file
                        closeSheet()
                        fastlinkTargets = listOf(file)
                    }
                } else null,
                onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val file = target.file
                        closeSheet()
                        transferTo123Targets = listOf(file)
                    }
                } else null,
                onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                    {
                        val file = target.file
                        closeSheet()
                        transferToGuangyaTargets = listOf(file)
                    }
                } else null,
            )
        }

        is SearchSheet.Share -> ShareSheet(
            files = listOf(target.file),
            onDismiss = ::closeSheet,
        )

        is SearchSheet.Rename -> NameInputSheet(
            title = "重命名",
            initial = target.file.name,
            placeholder = "请输入新名称",
            confirmText = "保存",
            busy = state.busy,
            serverError = state.actionError,
            onDismiss = ::closeSheet,
            onConfirm = { name ->
                vm.rename(target.file, name) { result ->
                    if (result.isSuccess) {
                        toast = "已重命名"
                        closeSheet()
                    }
                }
            },
        )

        is SearchSheet.Move -> MovePickerSheet(
            fileName = target.file.name,
            excludeIds = setOf(target.file.id),
            sourceParentId = target.file.parentId,
            startCrumbs = listOf(rootCrumb()),
            busy = state.busy,
            serverError = state.actionError,
            onDismiss = ::closeSheet,
            onMove = { targetId ->
                vm.move(target.file, targetId) { result ->
                    if (result.isSuccess) {
                        toast = "已移动"
                        closeSheet()
                    }
                }
            },
        )

        is SearchSheet.BatchShare -> ShareSheet(
            files = target.files,
            onDismiss = ::closeSheet,
        )

        SearchSheet.BatchMove -> MovePickerSheet(
            fileName = "${selectedIds.size} 个文件",
            excludeIds = selectedIds,
            sourceParentId = null,
            startCrumbs = listOf(rootCrumb()),
            busy = batchBusy,
            serverError = "",
            onDismiss = { if (!batchBusy) closeSheet() },
            onMove = { targetId ->
                if (batchBusy) return@MovePickerSheet
                val ids = selectedIds.toList()
                batchBusy = true
                scope.launch {
                    try {
                        val result = try { Result.success(AppGraph.files.move(ids, targetId)) }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (error: Exception) { Result.failure(error) }
                        closeSheet()
                        if (result.isSuccess) {
                            selectedIds = emptySet()
                            toast = "已移动 ${ids.size} 项"
                            vm.search()
                        } else {
                            toast = result.exceptionOrNull()?.message ?: "移动失败"
                        }
                    } finally {
                        batchBusy = false
                    }
                }
            },
        )

        is SearchSheet.BatchCopy -> MovePickerSheet(
            fileName = "${target.files.size} 个文件",
            excludeIds = target.files.map { it.id }.toSet(),
            sourceParentId = null,
            startCrumbs = listOf(rootCrumb()),
            busy = batchBusy,
            serverError = "",
            title = "复制到",
            confirmText = "复制到这里",
            onDismiss = { if (!batchBusy) closeSheet() },
            onMove = { targetId ->
                if (batchBusy) return@MovePickerSheet
                val files = target.files
                batchBusy = true
                scope.launch {
                    try {
                        val result = try { Result.success(AppGraph.files.copyBatch(files, targetId)) }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (error: Exception) { Result.failure(error) }
                        closeSheet()
                        if (result.isSuccess) {
                            selectedIds = emptySet()
                            toast = "已复制 ${files.size} 项"
                            vm.search()
                        } else {
                            toast = result.exceptionOrNull()?.message ?: "复制失败"
                        }
                    } finally {
                        batchBusy = false
                    }
                }
            },
        )

        is SearchSheet.BatchMore -> BatchMoreSheet(
            files = target.files,
            onDismiss = ::closeSheet,
            onDownload = {
                val files = target.files
                val videos = files.filterNot { it.isFolder }
                closeSheet()
                if (videos.isEmpty()) {
                    toast = "没有可下载的文件"
                } else {
                    var ok = 0
                    var fail = 0
                    videos.forEach { file ->
                        AppGraph.downloads.enqueue(file).onSuccess { ok++ }.onFailure { fail++ }
                    }
                    toast = if (fail == 0) "已加入下载 $ok 项" else "已加入 $ok 项，$fail 项失败"
                }
            },
            onFavorite = {
                val result = LocalLibraryStore.addFavorites(target.files)
                closeSheet()
                toast = when {
                    result.added > 0 -> "已收藏 ${result.added} 项"
                    result.moved > 0 -> "已更新 ${result.moved} 项收藏分组"
                    else -> "所选文件都已在收藏中"
                }
            },
            onRename = {
                val files = target.files
                closeSheet()
                if (files.isNotEmpty()) batchRenameFiles = files
            },
            onMoveToSafeBox = if (activeProvider == CloudProvider.CLOUD123) {
                {
                    val files = target.files
                    closeSheet()
                    if (SafeBoxSession.unlocked) {
                        moveToSafeBox(files)
                    } else {
                        safeBoxError = ""
                        safeBoxTargets = files
                    }
                }
            } else null,
            onUnfavorite = {
                val files = target.files
                LocalLibraryStore.removeFavorites(files.map { it.id })
                closeSheet()
                toast = "已取消收藏 ${files.size} 项"
            },
            onCopy = { sheet = SearchSheet.BatchCopy(target.files) },
            onOrganize = {
                val files = target.files
                closeSheet()
                onOrganize(files)
            },
            onFastlink = if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA) {
                {
                    val files = target.files
                    closeSheet()
                    fastlinkTargets = files
                }
            } else null,
            onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                {
                    val files = target.files
                    closeSheet()
                    transferTo123Targets = files
                }
            } else null,
            onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                {
                    val files = target.files
                    closeSheet()
                    transferToGuangyaTargets = files
                }
            } else null,
            onTags = { sheet = SearchSheet.BatchTags(target.files) },
            onDelete = { sheet = SearchSheet.BatchDelete },
            onEnableDirectLink = {
                val targets = target.files.filter { it.directLink == 2 || it.directLink == 3 }
                closeSheet()
                if (targets.isEmpty()) {
                    toast = "所选项目不支持直链空间"
                } else if (batchBusy) {
                    toast = "批量操作正在进行，请稍候"
                } else {
                    batchBusy = true
                    scope.launch {
                        try {
                            var ok = 0
                            var fail = 0
                            targets.forEach { file ->
                                try {
                                    AppGraph.files.enableDirectLink(file.id)
                                    ok++
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    fail++
                                }
                            }
                            toast = if (fail == 0) "已开启 $ok 项直链空间" else "开启 $ok 项，失败 $fail 项"
                            vm.search()
                        } finally {
                            batchBusy = false
                        }
                    }
                }
            },
            onDisableDirectLink = {
                val targets = target.files.filter { it.directLink == 1 }
                closeSheet()
                if (targets.isEmpty()) {
                    toast = "所选项目没有已开启的直链"
                } else if (batchBusy) {
                    toast = "批量操作正在进行，请稍候"
                } else {
                    batchBusy = true
                    scope.launch {
                        try {
                            var ok = 0
                            var fail = 0
                            targets.forEach { file ->
                                try {
                                    AppGraph.files.disableDirectLink(file.id)
                                    ok++
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    fail++
                                }
                            }
                            toast = if (fail == 0) "已关闭 $ok 项直链空间" else "关闭 $ok 项，失败 $fail 项"
                            vm.search()
                        } finally {
                            batchBusy = false
                        }
                    }
                }
            },
        )

        SearchSheet.BatchDelete -> BatchDeleteSheet(
            count = selectedIds.size,
            busy = batchBusy,
            error = "",
            onDismiss = { if (!batchBusy) closeSheet() },
            onConfirm = {
                if (batchBusy) return@BatchDeleteSheet
                val ids = selectedIds.toList()
                batchBusy = true
                scope.launch {
                    try {
                        val result = try { Result.success(AppGraph.files.trash(ids)) }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (error: Exception) { Result.failure(error) }
                        closeSheet()
                        if (result.isSuccess) {
                            selectedIds = emptySet()
                            toast = "已移入回收站 ${ids.size} 项"
                            vm.search()
                        } else {
                            toast = result.exceptionOrNull()?.message ?: "删除失败"
                        }
                    } finally {
                        batchBusy = false
                    }
                }
            },
        )

        is SearchSheet.BatchTags -> TagPickerSheet(
            files = target.files,
            onDismiss = ::closeSheet,
        )

        is SearchSheet.Delete -> DeleteConfirmSheet(
            file = target.file,
            busy = state.busy,
            error = state.actionError,
            onDismiss = ::closeSheet,
            onConfirm = {
                vm.trash(target.file) { result ->
                    if (result.isSuccess) {
                        toast = "已移入回收站"
                        closeSheet()
                    }
                }
            },
        )
    }

    fastlinkTargets?.let { files ->
        FastlinkSheet(
            files = files,
            onDismiss = { fastlinkTargets = null },
            onToast = { toast = it },
        )
    }

    transferTo123Targets?.let { files ->
        GuangyaTo123Sheet(
            files = files,
            onDismiss = { transferTo123Targets = null },
            onToast = { toast = it },
        )
    }

    transferToGuangyaTargets?.let { files ->
        PikPakToGuangyaSheet(
            files = files,
            onDismiss = { transferToGuangyaTargets = null },
            onToast = { toast = it },
        )
    }

    if (safeBoxTargets.isNotEmpty()) {
        SafeBoxMoveSheet(
            fileName = "${safeBoxTargets.size} 项",
            busy = safeBoxBusy,
            error = safeBoxError,
            onDismiss = { if (!safeBoxBusy) safeBoxTargets = emptyList() },
            onConfirm = { password -> moveToSafeBox(safeBoxTargets, password) },
        )
    }

    batchRenameFiles?.let { files ->
        FullScreenLayer(onClose = { batchRenameFiles = null }) {
            BatchRenameScreen(
                files = files,
                folderName = "搜索结果",
                parentFolderName = "",
                onClose = { batchRenameFiles = null },
                onDone = { vm.search() },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistory(
    pan115: Boolean,
    selectedType: FileTypeFilter?,
    onType: (FileTypeFilter?) -> Unit,
    history: List<String> = emptyList(),
    historyError: String = "",
    historyRecoveryAvailable: Boolean = false,
    onCopyRecovery: () -> Unit = {},
    onClearCorrupt: () -> Unit = {},
    onHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    tags: List<TagRecord> = emptyList(),
    onTag: (TagRecord) -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = Space.md, end = Space.md, top = 28.dp, bottom = Space.md),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "搜索历史",
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (history.isNotEmpty()) {
                TextButton(
                    text = "清空",
                    onClick = onClearHistory,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        if (historyError.isNotBlank()) {
            Column(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface).padding(Space.sm)) {
                Text(historyError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                if (historyRecoveryAvailable) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        TextButton(text = "复制原始 JSON", onClick = onCopyRecovery)
                        TextButton(
                            text = "清除损坏历史…", onClick = onClearCorrupt,
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                        )
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
        }
        if (history.isEmpty()) {
            Text("暂无搜索记录", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                history.take(10).forEach { term ->
                    Button(
                        onClick = { onHistory(term) },
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.surface),
                        minWidth = 0.dp,
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xs),
                    ) {
                        Text(
                            text = term,
                            fontSize = FontSize.body,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier,
                        )
                    }
                }
            }
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            Text(
                text = "标签",
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.sm))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                tags.forEach { tag ->
                    Button(
                        onClick = { onTag(tag) },
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.surface),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xs),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(tag.color)) }
                                        .getOrDefault(MiuixTheme.colorScheme.primary),
                                ),
                        )
                        Spacer(Modifier.width(Space.xxs))
                        Text(
                            text = tag.name,
                            fontSize = FontSize.body,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        // 搜索指定内容：按文件类型直接搜（等同筛选，不填关键词也生效），五列三行。
        Text(
            text = "搜索指定内容",
            fontSize = FontSize.sub,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.sm))
        val columns = if (pan115) 4 else 5
        val choices = if (pan115) com.cloud123.app.data.pan115.Pan115Category.entries.map { category ->
            val icon = SEARCH_TYPES.firstOrNull { it.filter == category.filter }?.icon ?: MiuixSymbols.bookmark
            SearchTypeEntry(category.title, icon, category.filter)
        } else SEARCH_TYPES
        choices.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xxs)) {
                row.forEach { type ->
                    val selected = selectedType == type.filter
                    val color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                    Button(
                        onClick = { onType(if (selected) null else type.filter) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                        insideMargin = PaddingValues(vertical = 14.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = type.icon,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = color,
                            )
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                text = type.label,
                                fontSize = 13.sp,
                                color = color,
                                maxLines = 1,
                            )
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

    }
}

private data class SearchTypeEntry(
    val label: String,
    val icon: ImageVector,
    val filter: FileTypeFilter,
)

private val SEARCH_TYPES = listOf(
    SearchTypeEntry("图片", MiuixSymbols.image, FileTypeFilter.IMAGE),
    SearchTypeEntry("视频", MiuixSymbols.play, FileTypeFilter.VIDEO),
    SearchTypeEntry("音频", MiuixSymbols.music1, FileTypeFilter.AUDIO),
    SearchTypeEntry("压缩包", MiuixSymbols.compress, FileTypeFilter.ARCHIVE),
    SearchTypeEntry("文档", MiuixSymbols.document, FileTypeFilter.DOCUMENT),
    SearchTypeEntry("文件夹", MiuixSymbols.folder, FileTypeFilter.FOLDER),
    SearchTypeEntry("程序", MiuixSymbols.appData, FileTypeFilter.APPLICATION),
    SearchTypeEntry("光盘", MiuixSymbols.album1, FileTypeFilter.DISC),
    SearchTypeEntry("字幕", MiuixSymbols.editSubtitle, FileTypeFilter.SUBTITLE),
    SearchTypeEntry("游戏", MiuixSymbols.gameConsole, FileTypeFilter.GAME),
    SearchTypeEntry("设计", MiuixSymbols.doodlePen, FileTypeFilter.DESIGN),
    SearchTypeEntry("系统", MiuixSymbols.settings, FileTypeFilter.SYSTEM),
    SearchTypeEntry("代码", MiuixSymbols.htmlViewer, FileTypeFilter.CODE),
    SearchTypeEntry("种子", MiuixSymbols.sort2, FileTypeFilter.TORRENT),
    SearchTypeEntry("其他", MiuixSymbols.more, FileTypeFilter.OTHER),
)

@Composable
internal fun SearchContent(
    state: SearchUiState,
    selectedIds: Set<String>,
    tags: List<TagRecord>,
    history: List<String>,
    historyError: String = "",
    historyRecoveryAvailable: Boolean = false,
    showCloud123Portals: Boolean = true,
    pan115: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    onClose: () -> Unit,
    onOpenFolder: (PanFile) -> Unit,
    onSelection: (Set<String>) -> Unit,
    onActions: (PanFile) -> Unit,
    onZy: (String) -> Unit,
    onCommunity: (String) -> Unit,
    onRemember: () -> Unit,
    onSearch: () -> Unit,
    onSearchTerm: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetryMore: () -> Unit,
    onHideKeyboard: () -> Unit,
    onSetQuery: (String) -> Unit,
    onSetFileTypeFilter: (FileTypeFilter?) -> Unit,
    onClearHistory: () -> Unit,
    onCopyHistoryRecovery: () -> Unit = {},
    onClearCorruptHistory: () -> Unit = {},
) {
    PageScaffold(
        title = "搜索",
        onBack = onClose,
        showTitle = selectedIds.isEmpty(),
    ) {
        if (selectedIds.isNotEmpty()) {
            val all = state.results.isNotEmpty() && state.results.all { it.id in selectedIds }
            SelectionTopBar(
                count = selectedIds.size,
                allSelected = all,
                onClose = { onSelection(emptySet()) },
                onToggleAll = {
                    onSelection(if (all) emptySet() else state.results.map { it.id }.toSet())
                },
            )
        } else {
            CloudSearch(
                query = state.query,
                onQueryChange = onSetQuery,
                label = "搜索文件",
                onSearch = {
                    onRemember()
                    onSearch()
                    onHideKeyboard()
                },
            )
        }

        if (pan115 && state.fileTypeFilter != null && selectedIds.isEmpty()) {
            val name = com.cloud123.app.data.pan115.Pan115Category.of(state.fileTypeFilter)?.title ?: state.fileTypeFilter.label
            TextButton(text = "类型 · $name  ×", onClick = { onSetFileTypeFilter(null) }, modifier = Modifier.padding(start = Space.md))
        }
        if (showCloud123Portals) {
            TextButton(
                text = if (state.query.isBlank()) "在臻影搜索影片" else "去臻影搜「${state.query.take(25)}」",
                onClick = {
                    onHideKeyboard()
                    onZy(state.query.trim())
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = if (state.query.isBlank()) "在社区搜索帖子" else "去社区搜「${state.query.take(25)}」",
                onClick = {
                    onHideKeyboard()
                    onCommunity(state.query.trim())
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        if (state.query.isBlank() && state.fileTypeFilter == null) {
            SearchHistory(
                pan115 = pan115,
                selectedType = state.fileTypeFilter,
                onType = onSetFileTypeFilter,
                history = history,
                historyError = historyError,
                historyRecoveryAvailable = historyRecoveryAvailable,
                onCopyRecovery = onCopyHistoryRecovery,
                onClearCorrupt = onClearCorruptHistory,
                onHistory = { term ->
                    onSetQuery(term)
                    onSearchTerm(term)
                    onHideKeyboard()
                },
                onClearHistory = onClearHistory,
                tags = tags,
                onTag = { tag ->
                    onSetQuery("#${tag.name}")
                    onHideKeyboard()
                },
            )
        } else {
            when {
                state.loading && state.results.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(
                    strokeWidth = 2.5.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                ) }

                state.error.isNotEmpty() && state.results.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.sub)
                        Spacer(Modifier.height(Space.sm))
                        TextButton(
                            text = "重试",
                            onClick = { onSearch() },
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            modifier = Modifier.height(Control.touch),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = Space.xs),
                            minWidth = 0.dp,
                            minHeight = Control.touch,
                        )
                    }
                }

                state.results.isEmpty() && state.hasMore -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    TextButton(text = if (state.paginationError.isBlank()) "继续加载" else "重试加载", onClick = onRetryMore)
                }
                state.results.isEmpty() && state.searched && !state.loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        state.tagHint.ifBlank { "没有找到相关文件" },
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                state.results.isEmpty() && !state.searched && !state.loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "输入关键词开始搜索",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = if (selectedIds.isEmpty()) 0.dp else 76.dp),
                ) {
                    item {
                        Text(
                            text = "找到 ${state.results.size} 项",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
                        )
                    }
                    items(state.results, key = { it.id }) { file ->
                        FileListRow(
                            file = file,
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    onSelection(if (file.id in selectedIds) selectedIds - file.id else selectedIds + file.id)
                                } else {
                                    onRemember()
                                    if (file.isFolder) onOpenFolder(file) else onActions(file)
                                }
                            },
                            onLongClick = {
                                onSelection(if (file.id in selectedIds) selectedIds - file.id else selectedIds + file.id)
                            },
                            onMore = if (selectedIds.isEmpty()) ({
                                onRemember()
                                onActions(file)
                            }) else null,
                            selected = if (selectedIds.isEmpty()) null else file.id in selectedIds,
                        )
                    }
                    if (state.loading) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(Space.md),
                                contentAlignment = Alignment.Center,
                            ) { CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                size = 20.dp,
                            ) }
                        }
                    } else if (state.paginationError.isNotEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.md),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    "加载更多失败：${state.paginationError}",
                                    color = MiuixTheme.colorScheme.error,
                                    fontSize = FontSize.caption,
                                    textAlign = TextAlign.Center,
                                )
                                TextButton(
                                    text = "重试加载",
                                    onClick = onRetryMore,
                                    modifier = Modifier.height(Control.touch),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                                    minWidth = 0.dp,
                                )
                            }
                        }
                    } else if (state.hasMore) {
                        item {
                            TextButton(
                                text = "加载更多",
                                onClick = onLoadMore,
                                modifier = Modifier.fillMaxWidth().height(Control.touch),
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.primary,
                                ),
                                insideMargin = PaddingValues(vertical = Space.xs),
                                minWidth = 0.dp,
                            )
                        }
                    } else {
                        item { Spacer(Modifier.height(Space.xxl)) }
                    }
                }
            }
        }
    }
}
