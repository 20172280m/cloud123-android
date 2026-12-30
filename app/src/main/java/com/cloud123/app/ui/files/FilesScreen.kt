package com.cloud123.app.ui.files

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.ui.dockScrim
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.cloud123.app.ui.medialib.librarySetupMessage
import kotlinx.coroutines.Dispatchers
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.DirectFolderPicker
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import androidx.compose.foundation.layout.RowScope
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.documentfile.provider.DocumentFile
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.cloud123.app.AppGraph
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.FileCoverVisual
import com.cloud123.app.ui.components.FileListRow
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.components.FolderIcon
import com.cloud123.app.ui.rename.BatchRenameScreen
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.ui.library.FileNoteSheet
import com.cloud123.app.ui.library.TagPickerSheet
import com.cloud123.app.ui.preview.AudioPreviewDialog
import com.cloud123.app.ui.preview.ImagePreviewDialog
import com.cloud123.app.ui.preview.OfficePreviewDialog
import com.cloud123.app.ui.preview.PdfPreviewDialog
import com.cloud123.app.ui.preview.PreviewKind
import com.cloud123.app.ui.preview.TextPreviewDialog
import com.cloud123.app.ui.preview.previewKindOf
import com.cloud123.app.ui.safebox.SafeBoxSession
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.HeaderStyle
import com.cloud123.app.ui.theme.LocalAppearance
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private sealed interface FileSheet {
    data class Actions(val file: PanFile) : FileSheet
    data class Detail(val file: PanFile) : FileSheet
    data class Rename(val file: PanFile) : FileSheet
    data class Move(val file: PanFile) : FileSheet
    data class Copy(val file: PanFile) : FileSheet
    data class Delete(val file: PanFile) : FileSheet
    data class Share(val file: PanFile) : FileSheet
    data class Tags(val file: PanFile) : FileSheet
    data class Note(val file: PanFile) : FileSheet
    data object CreateMenu : FileSheet
    data object CreateFolder : FileSheet
    data object BatchMove : FileSheet
    data object BatchCopy : FileSheet
    data object BatchDelete : FileSheet
    data object Cleanup : FileSheet
    data class BatchShare(val files: List<PanFile>) : FileSheet
    data class BatchTags(val files: List<PanFile>) : FileSheet
    data class BatchMore(val files: List<PanFile>) : FileSheet
}

@Composable
internal fun filesViewModel(): FilesViewModel = viewModel(
    factory = viewModelFactory { initializer { FilesViewModel(AppGraph.files) } },
)

@Composable
fun FilesScreen(
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
    onOpenSafeBox: () -> Unit = {},
    onOpenArchive: (PanFile) -> Unit = {},
    onOpenOrganize: (List<PanFile>) -> Unit = {},
    onOpenOffline: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenPan115Chat: (String) -> Unit = {},
    onOpenGuangyaMultiTransfer: (Int) -> Unit = {},
    onPlayMedia: (PanFile, String) -> Unit = { _, _ -> },
    pendingFolder: PanFile? = null,
    onPendingFolderConsumed: () -> Unit = {},
    pendingFolderTarget: FolderNavigationTarget? = null,
    onPendingFolderTargetConsumed: () -> Unit = {},
    pendingOpenFile: PanFile? = null,
    onPendingOpenFileConsumed: () -> Unit = {},
    refreshSignal: Int = 0,
    topRequest: Int = 0,
    organizeDoneSignal: Int = 0,
    showSafeBoxEntry: Boolean = true,
    vm: FilesViewModel = filesViewModel(),
    onClose: (() -> Unit)? = null,
    active: Boolean = true,
) {
    // Keep the ViewModel's loaded data, but do not compose hidden lists, thumbnails,
    // drag handlers or folder-size effects merely to prewarm another home tab.
    if (!active) return
    val state = vm.state
    val context = LocalContext.current
    val browseAccount = remember { com.cloud123.app.core.AccountStorage.namespace }

    LaunchedEffect(refreshSignal) {
        if (refreshSignal > 0) vm.refreshSilently()
    }
    // 整理执行成功会搬走/重命名已选文件：退出多选；文件列表由 MainScreen 的刷新信号统一刷新。
    LaunchedEffect(organizeDoneSignal) {
        if (organizeDoneSignal > 0) {
            vm.exitSelection()
        }
    }
    LocalLibraryStore.revision
    val uploadCompleted = AppGraph.uploads.completedRevision
    LaunchedEffect(uploadCompleted) {
        if (uploadCompleted > 0) vm.refreshSilently()
    }
    LaunchedEffect(pendingFolder?.id) {
        val folder = pendingFolder ?: return@LaunchedEffect
        vm.open(folder)
        onPendingFolderConsumed()
    }
    LaunchedEffect(pendingFolderTarget) {
        val target = pendingFolderTarget ?: return@LaunchedEffect
        vm.openFolderById(target)
        onPendingFolderTargetConsumed()
    }
    val folderId = state.crumbs.lastOrNull()?.id ?: "0"
    // Do not share a lazy state between the outgoing and incoming folder: an
    // asynchronous scroll restore used to move the wrong page for a frame.
    val listStates = remember(browseAccount) { java.util.LinkedHashMap<String, LazyListState>(16, 0.75f, true) }
    val gridStates = remember(browseAccount) { java.util.LinkedHashMap<String, LazyGridState>(16, 0.75f, true) }
    fun listStateFor(id: String): LazyListState = listStates.getOrPut(id) {
        val saved = BrowseScrollStore.list(id, browseAccount)
        LazyListState(saved?.index ?: 0, saved?.offset ?: 0)
    }.also { while (listStates.size > 16) listStates.remove(listStates.keys.first()) }
    fun gridStateFor(id: String): LazyGridState = gridStates.getOrPut(id) {
        val saved = BrowseScrollStore.grid(id, browseAccount)
        LazyGridState(saved?.index ?: 0, saved?.offset ?: 0)
    }.also { while (gridStates.size > 16) gridStates.remove(gridStates.keys.first()) }
    // 星标、各分类和原目录分别恢复滚动位置，避免复用深层列表位置触发无关翻页。
    val listingId = if (com.cloud123.app.core.AccountStorage.provider == CloudProvider.PAN115 && state.filter != null)
        "$folderId#${state.filter.name}" else folderId
    val listState = listStateFor(listingId)
    val gridState = gridStateFor(listingId)
    val savedList = remember(browseAccount, listingId) { BrowseScrollStore.list(listingId, browseAccount) }
    val savedGrid = remember(browseAccount, listingId) { BrowseScrollStore.grid(listingId, browseAccount) }
    var restoredFolder by remember(browseAccount, listingId) { mutableStateOf("") }
    val restoreKey = "$listingId:${state.displayMode}"
    var settledState by remember(vm) { mutableStateOf(state) }
    val contentState = if (state.navigationPending) settledState else state
    SideEffect { if (!state.navigationPending) settledState = state }

    // 切目录/切页签回来时恢复该目录的滚动位置；首次进入新目录回到顶部。
    LaunchedEffect(listingId, state.loading, state.files.size, state.loadingMore, state.displayMode, state.paginationError) {
        if (state.loading || restoredFolder == restoreKey) return@LaunchedEffect
        val target = if (state.displayMode == FileDisplayMode.LIST) savedList else savedGrid
        if (state.filter != FileTypeFilter.OTHER && target != null && target.index >= state.files.size && state.hasMore && state.paginationError.isEmpty()) {
            vm.loadMore()
            return@LaunchedEffect
        }
        if (state.displayMode == FileDisplayMode.LIST) {
            listState.scrollToItem(savedList?.index ?: 0, savedList?.offset ?: 0)
        } else {
            gridState.scrollToItem(savedGrid?.index ?: 0, savedGrid?.offset ?: 0)
        }
        restoredFolder = restoreKey
    }
    LaunchedEffect(listState, restoreKey, restoredFolder, state.loading, state.navigationPending) {
        if (state.loading || state.navigationPending || restoredFolder != restoreKey || state.displayMode != FileDisplayMode.LIST) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                BrowseScrollStore.putList(
                    listingId,
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    browseAccount,
                )
            }
    }
    DisposableEffect(listState, restoreKey, restoredFolder, browseAccount) {
        onDispose {
            if (restoredFolder == restoreKey && state.displayMode == FileDisplayMode.LIST) {
                BrowseScrollStore.putList(
                    listingId,
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    browseAccount,
                )
            }
        }
    }
    LaunchedEffect(gridState, restoreKey, restoredFolder, state.loading, state.navigationPending) {
        if (state.loading || state.navigationPending || restoredFolder != restoreKey || state.displayMode != FileDisplayMode.TILE) return@LaunchedEffect
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                BrowseScrollStore.putGrid(
                    listingId,
                    gridState.firstVisibleItemIndex,
                    gridState.firstVisibleItemScrollOffset,
                    browseAccount,
                )
            }
    }
    DisposableEffect(gridState, restoreKey, restoredFolder, browseAccount) {
        onDispose {
            if (restoredFolder == restoreKey && state.displayMode == FileDisplayMode.TILE) {
                BrowseScrollStore.putGrid(
                    listingId,
                    gridState.firstVisibleItemIndex,
                    gridState.firstVisibleItemScrollOffset,
                    browseAccount,
                )
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { vm.exitSelection() }
    }
    LaunchedEffect(topRequest) {
        if (topRequest > 0) {
            if (state.displayMode == FileDisplayMode.LIST) listState.animateScrollToItem(0)
            else gridState.animateScrollToItem(0)
        }
    }
    var sheet by remember { mutableStateOf<FileSheet?>(null) }
    var showAllFilesDialog by remember { mutableStateOf(false) }
    var showDirectFolderPicker by remember { mutableStateOf(false) }
    var pendingFolderPick by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf("") }
    var toastMessage by remember { mutableStateOf("") }
    var directLinkBusy by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var previewFile by remember { mutableStateOf<PanFile?>(null) }
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    var fastlinkTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var transferTo123Targets by remember { mutableStateOf<List<PanFile>?>(null) }
    var transferToGuangyaTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var multiTransferTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var ed2kTargets by remember { mutableStateOf<List<PanFile>?>(null) }
    var safeBoxTarget by remember { mutableStateOf<PanFile?>(null) }
    var safeBoxTargets by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var batchRename by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var batchPrefix by remember { mutableStateOf("") }
    var batchBusy by remember { mutableStateOf(false) }
    var safeBoxBusy by remember { mutableStateOf(false) }
    var safeBoxError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var toastAction by remember { mutableStateOf(false) }
    fun toast(message: String) {
        toastAction = false
        toastMessage = message
    }
    fun toastDownload(message: String) {
        toastAction = true
        toastMessage = message
    }
    fun remoteActionBusy() = batchBusy || directLinkBusy || safeBoxBusy || state.busy
    fun rejectRemoteAction() = toast("已有远端操作进行中，请稍候")

    fun addToMediaLibrary(target: PanFile) {
        val config = OrganizePrefs.load(context)
        if (!config.ready) {
            toast(librarySetupMessage(config))
            return
        }
        sheet = null
        toast("正在匹配 TMDB…")
        scope.launch {
            try {
                val store = AppGraph.mediaLibraryStore
                val existing = withContext(Dispatchers.IO) { store.load() }
                val item = AppGraph.mediaLibrary.resolveOne(config.apiKey, target, existing)
                if (item == null) { toast("未匹配到 TMDB，换个规范片名再试"); return@launch }
                withContext(Dispatchers.IO) {
                    store.update { current -> current.filterNot { it.key == item.key } + item }
                }
                toast("已加入媒体库：${item.title}")
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { toast("媒体库更新失败：${error.message}") }
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            runCatching {
                AppGraph.uploads.requireCapacity(uris.size)
                uris.forEach { AppGraph.uploads.enqueue(it, state.crumbs.lastOrNull()?.id ?: "0") }
            }.onSuccess { toast("已加入 ${uris.size} 个上传任务，进度见传输页") }
                .onFailure { toast(it.message ?: "上传准备失败") }
        }
    }
    val folderUploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) {
            val resolver = context.contentResolver
            runCatching {
                resolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val root = DocumentFile.fromTreeUri(context, tree)
            if (root == null) {
                toast("无法读取所选文件夹")
            } else {
                val parentId = state.crumbs.lastOrNull()?.id ?: "0"
                toast("正在创建目录并加入上传队列…")
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    var folders = 0
                    var files = 0
                    try {
                        val localDirectories = mutableMapOf(root.uri to root)
                        val plan = com.cloud123.app.data.FolderUploadPlanner.scan(
                            com.cloud123.app.data.FolderUploadPlanner.Node(root.uri, root.name ?: "未命名文件夹", true),
                        ) { uri ->
                            val dir = localDirectories[uri] ?: error("无法读取目录")
                            require(dir.canRead()) { "目录无读取权限：${dir.name}" }
                            dir.listFiles().map { child ->
                                require(child.canRead() && (child.isDirectory || child.isFile)) { "无法读取：${child.name}" }
                                if (child.isDirectory) localDirectories[child.uri] = child
                                com.cloud123.app.data.FolderUploadPlanner.Node(child.uri, child.name ?: error("文件名为空"), child.isDirectory)
                            }
                        }
                        withContext(kotlinx.coroutines.Dispatchers.Main) { AppGraph.uploads.requireCapacity(plan.files.size) }
                        val remoteIds = mutableMapOf<List<String>, String>(emptyList<String>() to parentId)
                        suspend fun ensureFolder(remoteParent: String, name: String): String {
                            val same = AppGraph.files.listAll(remoteParent).filter { it.name == name }
                            require(same.size <= 1 && same.none { !it.isFolder }) { "目标位置存在同名冲突：$name" }
                            same.singleOrNull()?.let { return it.id }
                            return AppGraph.files.mkdir(remoteParent, name)
                        }
                        // 先完成所有目录解析，再加入上传队列；创建失败不会伪报整树成功。
                        for (path in plan.folders) {
                            val remoteParent = remoteIds.getValue(path.dropLast(1))
                            remoteIds[path] = ensureFolder(remoteParent, path.last())
                            folders++
                        }
                        for ((path,uri) in plan.files) {
                            withContext(kotlinx.coroutines.Dispatchers.Main) { AppGraph.uploads.enqueue(uri, remoteIds.getValue(path)) }
                            files++
                        }
                        withContext(kotlinx.coroutines.Dispatchers.Main) { toast("已加入上传队列（$folders 个目录 / $files 个文件）") }
                    } catch (error: kotlinx.coroutines.CancellationException) { throw error }
                    catch (error: Exception) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) { toast("目录上传准备停止：${error.message}（已处理 $folders 个目录 / 入队 $files 个文件）") }
                    }
                }
            }
        }
    }
    fun uploadDirectFolder(root: java.io.File) {
        val parentId = state.crumbs.lastOrNull()?.id ?: "0"
        toast("正在创建目录并加入上传队列…")
        scope.launch(Dispatchers.IO) {
            var folders = 0
            var files = 0
            try {
                val plan = com.cloud123.app.data.DirectFolderUpload.scan(root)
                withContext(Dispatchers.Main) { AppGraph.uploads.requireCapacity(plan.files.size) }
                val remoteIds = mutableMapOf<List<String>, String>(emptyList<String>() to parentId)
                suspend fun ensureFolder(remoteParent: String, name: String): String {
                    val same = AppGraph.files.listAll(remoteParent).filter { it.name == name }
                    require(same.size <= 1 && same.none { !it.isFolder }) { "目标位置存在同名冲突：$name" }
                    same.singleOrNull()?.let { return it.id }
                    return AppGraph.files.mkdir(remoteParent, name)
                }
                for (path in plan.folders) {
                    val remoteParent = remoteIds.getValue(path.dropLast(1))
                    remoteIds[path] = ensureFolder(remoteParent, path.last())
                    folders++
                }
                for ((path, source) in plan.files) {
                    withContext(Dispatchers.Main) {
                        AppGraph.uploads.enqueue(
                            Uri.fromFile(java.io.File(source)),
                            remoteIds.getValue(path),
                            allowEphemeralSource = true,
                        )
                    }
                    files++
                }
                withContext(Dispatchers.Main) { toast("已加入上传队列（$folders 个目录 / $files 个文件）") }
            } catch (error: kotlinx.coroutines.CancellationException) { throw error }
            catch (error: Exception) {
                withContext(Dispatchers.Main) { toast("目录上传准备停止：${error.message}（已处理 $folders 个目录 / 入队 $files 个文件）") }
            }
        }
    }
    var pairedImage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var pairedParent by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("0") }
    val pairedVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { video: Uri? ->
        val image = pairedImage
        pairedImage = ""
        if (video != null && image.isNotBlank()) {
            AppGraph.uploads.enqueuePair(Uri.parse(image), video, pairedParent)
                .onSuccess { toast("已加入动态照片上传队列，进度见传输页") }
                .onFailure { toast(it.message ?: "配对上传准备失败") }
        }
    }
    val pairedImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { image: Uri? ->
        if (image != null) {
            pairedImage = image.toString()
            runCatching { context.contentResolver.takePersistableUriPermission(image, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            toast("请选择这张图片对应的短视频（MP4 / MOV）")
            pairedVideoLauncher.launch(arrayOf("video/*"))
        } else pairedImage = ""
    }
    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            runCatching {
                AppGraph.uploads.requireCapacity(uris.size)
                val detectMotion = activeProvider == CloudProvider.CLOUD123
                uris.forEach { AppGraph.uploads.enqueue(it, state.crumbs.lastOrNull()?.id ?: "0", detectMotion = detectMotion) }
            }.onSuccess {
                toast(
                    if (activeProvider == CloudProvider.CLOUD123) "已加入 ${uris.size} 个照片/视频任务；标准动态照片将配对上传，其他格式保留原文件"
                    else "已加入 ${uris.size} 个照片/视频上传任务，进度见传输页",
                )
            }.onFailure { toast(it.message ?: "照片上传准备失败") }
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage.isNotEmpty()) {
            delay(1800)
            toastMessage = ""
        }
    }
    fun openSheet(target: FileSheet) {
        dialogError = ""
        sheet = target
    }

    fun download(file: PanFile) {
        AppGraph.downloads.enqueue(file)
            .onSuccess { toastDownload(if(file.liveSize>0) "已加入原图和配套视频下载；相册动态识别取决于系统" else "已加入下载") }
            .onFailure { toast(it.message ?: "下载失败") }
    }

    fun openFile(file: PanFile) {
        if (!file.isFolder && (fileCategoryOf(file.name) == FileCategory.VIDEO || previewKindOf(file) != PreviewKind.NONE)) com.cloud123.app.ui.storage.RecentFiles.record(file)
        when {
            file.isFolder -> vm.open(file)
            fileCategoryOf(file.name) == FileCategory.IMAGE -> previewFile = file
            fileCategoryOf(file.name) == FileCategory.VIDEO ->
                onPlayMedia(file, file.parentId.takeIf { it.isNotEmpty() } ?: (state.crumbs.lastOrNull()?.id ?: "0"))
            fileCategoryOf(file.name) == FileCategory.AUDIO || com.cloud123.app.data.music.MusicFormats.isAudio(file.name) -> {
                when {
                    com.cloud123.app.data.music.MusicFormats.isEncrypted(file.name) -> toast("该音频受保护或已加密，暂不支持直接播放")
                    !com.cloud123.app.data.music.MusicDeck.openFile(
                        file, state.files, state.crumbs.lastOrNull()?.takeIf { it.id == file.parentId }?.name.orEmpty(),
                    ) -> toast("无法识别此音频格式")
                }
            }
            fileCategoryOf(file.name) == FileCategory.ARCHIVE -> {
                if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.PIKPAK) {
                    onOpenArchive(file)
                } else {
                    toast("${activeProvider.displayName}暂不支持云端压缩包浏览/解压")
                }
            }
            previewKindOf(file) in setOf(PreviewKind.PDF, PreviewKind.TEXT, PreviewKind.OFFICE) -> previewFile = file
            else -> toast("该类型暂不支持内置预览")
        }
    }

    LaunchedEffect(pendingOpenFile?.id) {
        val file = pendingOpenFile ?: return@LaunchedEffect
        openFile(file)
        onPendingOpenFileConsumed()
    }

    BackHandler(
        enabled = sheet == null && (state.selectionMode || state.crumbs.size > 1),
    ) {
        if (state.selectionMode) vm.exitSelection() else vm.back()
    }

    // 距末尾 4 行时提前加载
    LaunchedEffect(listState, gridState, state.displayMode, state.files.size, state.loading, restoredFolder) {
        if (state.loading || restoredFolder != restoreKey) return@LaunchedEffect
        snapshotFlow {
            if (state.displayMode == FileDisplayMode.LIST) {
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            } else {
                gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            }
        }.collect { last ->
            if (last >= vm.state.files.size - 4 && !(activeProvider == CloudProvider.PAN115 && vm.state.filter == FileTypeFilter.OTHER)) vm.loadMore()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        FilesContent(
            state = state,
            contentState = contentState,
            pan115 = activeProvider == CloudProvider.PAN115,
            bottomClearance = bottomClearance,
            showSafeBoxEntry = showSafeBoxEntry,
            onClose = onClose,
            modifier = modifier,
            listState = listState,
            gridState = gridState,
            listGestures = Modifier.dragSelectList(listState, vm, scope, folderId),
            gridGestures = Modifier.dragSelectGrid(gridState, vm, scope, folderId),
            folderListStates = listStates,
            folderGridStates = gridStates,
            listGesturesForFolder = { id, target -> Modifier.dragSelectList(target, vm, scope, id) },
            gridGesturesForFolder = { id, target -> Modifier.dragSelectGrid(target, vm, scope, id) },
            onOpenSafeBox = onOpenSafeBox,
            onOpenSearch = onOpenSearch,
            onCreate = { openSheet(FileSheet.CreateMenu) },
            onOpen = ::openFile,
            onDetail = { openSheet(FileSheet.Detail(it)) },
            onMove = { openSheet(FileSheet.BatchMove) },
            onCopy = { openSheet(FileSheet.BatchCopy) },
            onRename = {
                if (remoteActionBusy()) {
                    rejectRemoteAction()
                } else {
                    val targets = vm.selectedFiles()
                    if (targets.isNotEmpty()) {
                        batchRename = targets
                        batchPrefix = ""
                    }
                }
            },
            onDelete = { openSheet(FileSheet.BatchDelete) },
            onShare = { openSheet(FileSheet.BatchShare(vm.selectedFiles())) },
            onMore = { openSheet(FileSheet.BatchMore(vm.selectedFiles())) },
            onExitSelection = vm::exitSelection,
            onToggleSelectAll = vm::toggleSelectAll,
            onToggleDisplayMode = vm::toggleDisplayMode,
            onSetSort = vm::setSort,
            onSetFilter = vm::setFilter,
            onJumpTo = vm::jumpTo,
            onCopyFolderId = { folderId ->
                clipboard.setText(AnnotatedString(folderId))
                toastAction = false
                toastMessage = "已复制文件夹ID：$folderId"
            },
            onRefresh = vm::refresh,
            onReload = vm::reload,
            onRetryMore = { vm.loadMore(retry = true) },
            onRequestFolderSize = vm::requestFolderSize,
            onToggleSelection = vm::toggleSelection,
            onEnterSelection = vm::enterSelection,
        )

        // 轻提示：浮在 dock 上方，避免系统 Toast 压住底部胶囊。
        AnimatedVisibility(
            visible = toastMessage.isNotEmpty(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomClearance + Space.md),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            PageMessage(
                toastMessage,
                actionLabel = if (toastAction) "查看下载" else null,
                onAction = if (toastAction) ({ toastMessage = ""; onOpenDownloads() }) else null,
            )
        }

        if (batchRename.isNotEmpty()) {
            FullScreenLayer(onClose = { batchRename = emptyList() }) {
                BatchRenameScreen(
                    files = batchRename,
                    folderName = state.crumbs.lastOrNull()?.name.orEmpty(),
                    parentFolderName = state.crumbs.getOrNull(state.crumbs.lastIndex - 1)?.name.orEmpty(),
                    onClose = { batchRename = emptyList() },
                    onDone = { vm.refreshSilently() },
                )
            }
        }

        val panActions = pan115ActionsFor(activeProvider, { sheet = null }, vm::refreshSilently)
        val location = state.crumbs.joinToString(" / ") { it.name }
        when (val current = sheet) {
            is FileSheet.Actions -> FileActionSheet(
                pan115 = panActions(current.file),
                file = current.file,
                onDismiss = { sheet = null },
                onDetail = { openSheet(FileSheet.Detail(current.file)) },
                onRename = { openSheet(FileSheet.Rename(current.file)) },
                onMove = { openSheet(FileSheet.Move(current.file)) },
                onCopy = { openSheet(FileSheet.Copy(current.file)) },
                onDelete = { openSheet(FileSheet.Delete(current.file)) },
                onDownload = {
                    val target = current.file
                    sheet = null
                    download(target)
                },
                onShare = { openSheet(FileSheet.Share(current.file)) },
                onToggleDirectLink = if (current.file.isFolder &&
                    current.file.directLink in 1..3
                ) {
                    { enable ->
                        if (!remoteActionBusy()) {
                            val target = current.file
                            directLinkBusy = true
                            scope.launch {
                                try {
                                    if (enable) AppGraph.files.enableDirectLink(target.id)
                                    else AppGraph.files.disableDirectLink(target.id)
                                    toastMessage = if (enable) "已启用直链空间" else "已关闭直链空间"
                                    sheet = null
                                    vm.refreshSilently()
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (error: Exception) {
                                    toastMessage = (if (enable) "启用直链空间失败：" else "关闭直链空间失败：") +
                                        (error.message ?: "请重试")
                                } finally {
                                    directLinkBusy = false
                                }
                            }
                        }
                    }
                } else null,
                onCopyDirectLink = if (!current.file.isFolder && current.file.directLink == 1) {
                    {
                        if (!remoteActionBusy()) {
                            val target = current.file
                            directLinkBusy = true
                            scope.launch {
                                try {
                                    val url = AppGraph.files.shortDirectLink(target.id)
                                    clipboard.setText(AnnotatedString(if (url.endsWith("#")) url else "$url#"))
                                    toastMessage = "已复制短链"
                                    sheet = null
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (error: Exception) {
                                    toastMessage = "获取短链失败：" + (error.message ?: "请重试")
                                } finally {
                                    directLinkBusy = false
                                }
                            }
                        }
                    }
                } else null,
                onUnzip = if (!current.file.isFolder &&
                    fileCategoryOf(current.file.name) == FileCategory.ARCHIVE &&
                    (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.PIKPAK)
                ) {
                    {
                        val target = current.file
                        sheet = null
                        onOpenArchive(target)
                    }
                } else null,
                onFavorite = {
                    val target = current.file
                    sheet = null
                    if (LocalLibraryStore.isFavorite(target.id)) {
                        LocalLibraryStore.removeFavorite(target.id)
                        toast("已取消收藏")
                    } else {
                        LocalLibraryStore.addFavorite(target)
                        toast("已收藏")
                    }
                },
                isFavorite = LocalLibraryStore.favoriteItem(current.file.id) != null,
                onTags = { openSheet(FileSheet.Tags(current.file)) },
                onNote = { openSheet(FileSheet.Note(current.file)) },
                onAddToLibrary = { addToMediaLibrary(current.file) },
                onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val target = current.file
                        sheet = null
                        transferTo123Targets = listOf(target)
                    }
                } else null,
                onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                    {
                        val target = current.file
                        sheet = null
                        transferToGuangyaTargets = listOf(target)
                    }
                } else null,
                onMultiTransfer = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val target = current.file
                        sheet = null
                        multiTransferTargets = listOf(target)
                    }
                } else null,
                onGenerateEd2k = if (activeProvider == CloudProvider.PAN115 && !current.file.isFolder) {
                    {
                        val target = current.file
                        sheet = null
                        ed2kTargets = listOf(target)
                    }
                } else null,
                onMoveToSafeBox = if (showSafeBoxEntry) {
                    {
                        if (remoteActionBusy()) {
                            rejectRemoteAction()
                        } else {
                            val target = current.file
                            sheet = null
                            if (SafeBoxSession.unlocked) {
                                vm.move(target, SafeBoxSession.fileId.toString()) { result ->
                                    result.onSuccess { toast("已移入保险箱") }
                                        .onFailure { toast(it.message ?: "移入失败") }
                                }
                            } else {
                                safeBoxError = ""
                                safeBoxTarget = target
                            }
                        }
                    }
                } else null,
            )
            is FileSheet.Tags -> TagPickerSheet(listOf(current.file), onDismiss = { sheet = null })
            is FileSheet.Note -> FileNoteSheet(current.file, onDismiss = { sheet = null })
            is FileSheet.Detail -> FileDetailSheet(
                pan115 = panActions(current.file),
                file = current.file,
                location = location,
                onDismiss = { sheet = null },
                onDownload = {
                    val target = current.file
                    sheet = null
                    download(target)
                },
                onShare = { openSheet(FileSheet.Share(current.file)) },
                onRename = { openSheet(FileSheet.Rename(current.file)) },
                onMove = { openSheet(FileSheet.Move(current.file)) },
                onCopy = { openSheet(FileSheet.Copy(current.file)) },
                onOrganize = {
                    sheet = null
                    onOpenOrganize(listOf(current.file))
                },
                onMore = { openSheet(FileSheet.Actions(current.file)) },
                onDelete = { openSheet(FileSheet.Delete(current.file)) },
                onFastlink = if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA) {
                    {
                        val target = current.file
                        sheet = null
                        fastlinkTargets = listOf(target)
                    }
                } else null,
                onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val target = current.file
                        sheet = null
                        transferTo123Targets = listOf(target)
                    }
                } else null,
                onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                    {
                        val target = current.file
                        sheet = null
                        transferToGuangyaTargets = listOf(target)
                    }
                } else null,
                onMultiTransfer = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val target = current.file
                        sheet = null
                        multiTransferTargets = listOf(target)
                    }
                } else null,
                onGenerateEd2k = if (activeProvider == CloudProvider.PAN115 && !current.file.isFolder) {
                    {
                        val target = current.file
                        sheet = null
                        ed2kTargets = listOf(target)
                    }
                } else null,
                onOpenLocation = {
                    val target = current.file
                    val index = state.crumbs.indexOfFirst { it.id == target.parentId }
                    sheet = null
                    if (index >= 0) {
                        vm.jumpTo(index)
                    } else {
                        vm.openFolderById(FolderNavigationTarget(folderId = target.parentId.ifBlank { "0" }))
                    }
                },
                onOpenDirectory = { target ->
                    sheet = null
                    vm.openFolderById(target)
                },
                onFilesChanged = { vm.refreshSilently() },
                directLinkBusy = directLinkBusy,
                onToggleDirectLink = { target, enable ->
                    if (!remoteActionBusy()) {
                        directLinkBusy = true
                        scope.launch {
                            try {
                                if (enable) AppGraph.files.enableDirectLink(target.id)
                                else AppGraph.files.disableDirectLink(target.id)
                                toastMessage = if (enable) "已启用直链空间" else "已关闭直链空间"
                                sheet = null
                                vm.refreshSilently()
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (error: Exception) {
                                toastMessage = (if (enable) "启用直链空间失败：" else "关闭直链空间失败：") +
                                    (error.message ?: "请重试")
                            } finally {
                                directLinkBusy = false
                            }
                        }
                    }
                },
                onCopyDirectLink = { target ->
                    if (!remoteActionBusy()) {
                        directLinkBusy = true
                        scope.launch {
                            try {
                                val url = AppGraph.files.shortDirectLink(target.id)
                                clipboard.setText(AnnotatedString(if (url.endsWith("#")) url else "$url#"))
                                toastMessage = "已复制短链"
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (error: Exception) {
                                toastMessage = "获取短链失败：" + (error.message ?: "请重试")
                            } finally {
                                directLinkBusy = false
                            }
                        }
                    }
                },
            )
            is FileSheet.Rename -> NameInputSheet(
                title = "重命名",
                initial = current.file.name,
                placeholder = "输入新的名称",
                confirmText = "保存",
                busy = state.busy,
                serverError = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onConfirm = { name ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@NameInputSheet
                    }
                    dialogError = ""
                    vm.rename(current.file, name) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已重命名")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "重命名失败"
                        }
                    }
                },
            )
            is FileSheet.Delete -> DeleteConfirmSheet(
                file = current.file,
                busy = state.busy,
                error = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onConfirm = {
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@DeleteConfirmSheet
                    }
                    dialogError = ""
                    vm.trash(current.file) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已移入回收站")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "删除失败"
                        }
                    }
                },
            )
            is FileSheet.Share -> ShareSheet(
                files = listOf(current.file),
                onDismiss = { sheet = null },
            )
            is FileSheet.Move -> MovePickerSheet(
                fileName = current.file.name,
                excludeIds = setOf(current.file.id),
                sourceParentId = current.file.parentId,
                startCrumbs = state.crumbs,
                busy = state.busy,
                serverError = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onMove = { targetId ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@MovePickerSheet
                    }
                    dialogError = ""
                    vm.move(current.file, targetId) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已移动")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "移动失败"
                        }
                    }
                },
            )
            is FileSheet.Copy -> MovePickerSheet(
                fileName = current.file.name,
                title = "复制到",
                confirmText = "复制到这里",
                startCrumbs = state.crumbs,
                busy = state.busy,
                serverError = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onMove = { targetId ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@MovePickerSheet
                    }
                    dialogError = ""
                    vm.copy(current.file, targetId) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已复制")
                        }.onFailure {
                            if (it is com.cloud123.app.data.CopyResultPending) {
                                sheet = null
                                toast(it.message.orEmpty())
                                vm.refreshSilently()
                            } else dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "复制失败"
                        }
                    }
                },
            )
            FileSheet.BatchMove -> MovePickerSheet(
                fileName = "${state.selectedIds.size} 个文件",
                excludeIds = state.selectedIds,
                sourceParentId = null,
                startCrumbs = state.crumbs,
                busy = state.busy,
                serverError = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onMove = { targetId ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@MovePickerSheet
                    }
                    dialogError = ""
                    vm.moveSelected(targetId) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已移动")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "移动失败"
                        }
                    }
                },
            )
            FileSheet.BatchCopy -> MovePickerSheet(
                fileName = "${state.selectedIds.size} 个文件",
                excludeIds = state.selectedIds,
                sourceParentId = null,
                startCrumbs = state.crumbs,
                busy = state.busy,
                serverError = dialogError,
                title = "复制到",
                confirmText = "复制到这里",
                onDismiss = { if (!state.busy) sheet = null },
                onMove = { targetId ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@MovePickerSheet
                    }
                    dialogError = ""
                    vm.copyMany(vm.selectedFiles(), targetId) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已复制")
                        }.onFailure {
                            if (it is com.cloud123.app.data.CopyResultPending) {
                                sheet = null
                                toast(it.message.orEmpty())
                                vm.refreshSilently()
                            } else dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "复制失败"
                        }
                    }
                },
            )
            is FileSheet.BatchShare -> ShareSheet(files = current.files, onDismiss = { sheet = null })
            is FileSheet.BatchTags -> TagPickerSheet(current.files, onDismiss = { sheet = null })
            is FileSheet.BatchMore -> BatchMoreSheet(
                files = current.files,
                onDismiss = { sheet = null },
                onAddToLibrary = {
                    val config = OrganizePrefs.load(context)
                    val targets = current.files
                    sheet = null
                    if (!config.ready) {
                        toast(librarySetupMessage(config))
                    } else {
                        toast("正在匹配 ${targets.size} 项 TMDB…")
                        scope.launch {
                            try {
                                val matched = mutableListOf<com.cloud123.app.data.LibraryItem>()
                                var failed = 0
                                val store = AppGraph.mediaLibraryStore
                                val baseline = withContext(Dispatchers.IO) { store.load() }
                                for (target in targets) {
                                    try {
                                        AppGraph.mediaLibrary.resolveOne(config.apiKey, target, baseline)?.let { matched += it } ?: run { failed++ }
                                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                                    catch (_: Exception) { failed++ }
                                }
                                if (matched.isNotEmpty()) withContext(Dispatchers.IO) {
                                    val keys = matched.map { it.key }.toSet()
                                    store.update { latest -> latest.filterNot { it.key in keys } + matched }
                                }
                                toast("已加入媒体库 ${matched.size} 项，未匹配或失败 $failed 项")
                            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (error: Exception) { toast("媒体库保存失败：${error.message}") }
                        }
                    }
                },
                onDownload = {
                    var ok = 0
                    var fail = 0
                    current.files.forEach { file ->
                        AppGraph.downloads.enqueue(file).onSuccess { ok++ }.onFailure { fail++ }
                    }
                    sheet = null
                    if (ok > 0) toastDownload(if (fail == 0) "已加入下载 $ok 项" else "已加入 $ok 项，$fail 项失败")
                    else toast("没有可下载的文件")
                },
                onUnfavorite = {
                    LocalLibraryStore.removeFavorites(current.files.map { it.id })
                    sheet = null
                    toast("已取消收藏 ${current.files.size} 项")
                },
                onFavorite = {
                    val result = LocalLibraryStore.addFavorites(current.files)
                    sheet = null
                    toast(
                        when {
                            result.added > 0 -> "已收藏 ${result.added} 项"
                            result.moved > 0 -> "已更新 ${result.moved} 项收藏分组"
                            else -> "所选文件都已在收藏中"
                        },
                    )
                },
                onRename = {
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                    } else {
                        sheet = null
                        batchRename = current.files
                        batchPrefix = ""
                    }
                },
                onEnableDirectLink = {
                    val targets = current.files.filter { it.directLink == 2 || it.directLink == 3 }
                    sheet = null
                    if (targets.isEmpty()) {
                        toast("所选项目不支持直链空间")
                    } else if (remoteActionBusy()) {
                        toast("批量操作正在进行，请稍候")
                    } else {
                        batchBusy = true
                        scope.launch {
                            try {
                                var ok = 0
                                var fail = 0
                                targets.forEach { target ->
                                    try {
                                        AppGraph.files.enableDirectLink(target.id)
                                        ok++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (_: Exception) {
                                        fail++
                                    }
                                }
                                vm.refreshSilently()
                                toast(if (fail == 0) "已开启 $ok 项直链空间" else "开启 $ok 项，失败 $fail 项")
                            } finally {
                                batchBusy = false
                            }
                        }
                    }
                },
                onDisableDirectLink = {
                    val targets = current.files.filter { it.directLink == 1 }
                    sheet = null
                    if (targets.isEmpty()) {
                        toast("所选项目没有已开启的直链")
                    } else if (remoteActionBusy()) {
                        toast("批量操作正在进行，请稍候")
                    } else {
                        batchBusy = true
                        scope.launch {
                            try {
                                var ok = 0
                                var fail = 0
                                targets.forEach { target ->
                                    try {
                                        AppGraph.files.disableDirectLink(target.id)
                                        ok++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (_: Exception) {
                                        fail++
                                    }
                                }
                                vm.refreshSilently()
                                toast(if (fail == 0) "已关闭 $ok 项直链空间" else "关闭 $ok 项，失败 $fail 项")
                            } finally {
                                batchBusy = false
                            }
                        }
                    }
                },
                onOrganize = {
                    val targets = current.files
                    sheet = null
                    onOpenOrganize(targets)
                },
                onFastlink = if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA) {
                    {
                        val targets = current.files
                        sheet = null
                        fastlinkTargets = targets
                    }
                } else null,
                onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val targets = current.files
                        sheet = null
                        transferTo123Targets = targets
                    }
                } else null,
                onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) {
                    {
                        val targets = current.files
                        sheet = null
                        transferToGuangyaTargets = targets
                    }
                } else null,
                onMultiTransfer = if (activeProvider == CloudProvider.GUANGYA) {
                    {
                        val targets = current.files
                        sheet = null
                        multiTransferTargets = targets
                    }
                } else null,
                onGenerateEd2k = if (activeProvider == CloudProvider.PAN115 && current.files.any { !it.isFolder }) {
                    {
                        val targets = current.files.filter { !it.isFolder }
                        sheet = null
                        ed2kTargets = targets
                    }
                } else null,
                onWrapFolder = {
                    val targets = current.files.filter { !it.isFolder }
                    sheet = null
                    if (targets.isEmpty()) {
                        toast("所选都是文件夹，无需套文件夹")
                    } else if (remoteActionBusy()) {
                        toast("批量操作正在进行，请稍候")
                    } else {
                        batchBusy = true
                        scope.launch {
                            try {
                                var ok = 0
                                var fail = 0
                                for (target in targets) {
                                    try {
                                        val base = target.name.substringBeforeLast('.', target.name).ifBlank { target.name }
                                        val folderId = try {
                                            AppGraph.files.mkdir(target.parentId, base)
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (err: Exception) {
                                            AppGraph.files.listAll(target.parentId)
                                                .firstOrNull { it.isFolder && it.name == base }?.id
                                                ?: throw err
                                        }
                                        AppGraph.files.move(listOf(target.id), folderId)
                                        ok++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (_: Exception) {
                                        fail++
                                    }
                                }
                                vm.refreshSilently()
                                toast(if (fail == 0) "已套同名文件夹 $ok 项" else "套文件夹成功 $ok 项，失败 $fail 项")
                            } finally {
                                batchBusy = false
                            }
                        }
                    }
                },
                onCopy = {
                    openSheet(FileSheet.BatchCopy)
                },
                onTags = {
                    openSheet(FileSheet.BatchTags(current.files))
                },
                onDelete = {
                    openSheet(FileSheet.BatchDelete)
                },
                onMoveToSafeBox = if (showSafeBoxEntry) {
                    {
                        if (remoteActionBusy()) {
                            rejectRemoteAction()
                        } else {
                            val targets = current.files
                            sheet = null
                            if (SafeBoxSession.unlocked) {
                                vm.moveMany(targets, SafeBoxSession.fileId.toString()) { result ->
                                    result.onSuccess { toast("已移入保险箱") }
                                        .onFailure { toast(it.message ?: "移入失败") }
                                }
                            } else {
                                safeBoxError = ""
                                safeBoxTargets = targets
                            }
                        }
                    }
                } else null,
            )
            FileSheet.Cleanup -> CleanupSheet(
                rootId = state.crumbs.lastOrNull()?.id ?: "0",
                folderName = state.crumbs.lastOrNull()?.name ?: "全部文件",
                onDismiss = { sheet = null },
                onDone = { message -> toast(message); vm.refreshSilently() },
            )
            FileSheet.BatchDelete -> BatchDeleteSheet(
                count = state.selectedIds.size,
                busy = state.busy,
                error = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onConfirm = {
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@BatchDeleteSheet
                    }
                    dialogError = ""
                    vm.trashSelected { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已移入回收站")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "删除失败"
                        }
                    }
                },
            )
            else -> Unit
        }
        if (showAllFilesDialog) {
            com.cloud123.app.ui.components.AllFilesAccessDialog(
                reason = "上传整个文件夹",
                onDismiss = { showAllFilesDialog = false },
                onAuthorize = { pendingFolderPick = true },
                onContinueWithout = { pendingFolderPick = false; folderUploadLauncher.launch(null) },
            )
        }
        if (showDirectFolderPicker) {
            DirectFolderPicker(
                title = "选择要上传的文件夹",
                onDismiss = { showDirectFolderPicker = false },
                onSelect = { directory ->
                    showDirectFolderPicker = false
                    uploadDirectFolder(directory)
                },
            )
        }
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && pendingFolderPick &&
                    com.cloud123.app.data.PublicDownloads.hasDirectFilesystemAccess()
                ) {
                    pendingFolderPick = false
                    showDirectFolderPicker = true
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        when (sheet) {
            FileSheet.CreateMenu -> CreateMenuSheet(
                folderName = state.crumbs.last().name,
                onDismiss = { sheet = null },
                onCreateFolder = { openSheet(FileSheet.CreateFolder) },
                onPickUpload = {
                    sheet = null
                    uploadLauncher.launch(arrayOf("*/*"))
                },
                onPickFolder = {
                    sheet = null
                    if (com.cloud123.app.data.PublicDownloads.hasDirectFilesystemAccess()) showDirectFolderPicker = true
                    else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) showAllFilesDialog = true
                    else folderUploadLauncher.launch(null)
                },
                onPickPhoto = {
                    sheet = null
                    photoLauncher.launch(arrayOf("image/*", "video/*"))
                },
                onPickLivePair = {
                    sheet = null
                    pairedParent = state.crumbs.lastOrNull()?.id ?: "0"
                    pairedImage = ""
                    pairedImageLauncher.launch(arrayOf("image/*"))
                },
                onOpenOffline = {
                    sheet = null
                    onOpenOffline()
                },
                onOpenCleanup = {
                    if (remoteActionBusy()) rejectRemoteAction()
                    else openSheet(FileSheet.Cleanup)
                },
                onUnavailable = { message ->
                    sheet = null
                    toast(message)
                },
            )
            FileSheet.CreateFolder -> NameInputSheet(
                title = "新建文件夹",
                initial = "",
                placeholder = "文件夹名称",
                confirmText = "创建",
                busy = state.busy,
                serverError = dialogError,
                onDismiss = { if (!state.busy) sheet = null },
                onConfirm = { name ->
                    dialogError = ""
                    vm.createFolder(name) { result ->
                        result.onSuccess {
                            sheet = null
                            toast("已创建文件夹")
                        }.onFailure {
                            dialogError = it.message?.takeIf { message -> message.isNotBlank() } ?: "创建失败"
                        }
                    }
                },
            )
            else -> Unit
        }

        fastlinkTargets?.let { targets ->
            FastlinkSheet(
                files = targets,
                onDismiss = { fastlinkTargets = null },
                onToast = { toast(it) },
            )
        }

        transferTo123Targets?.let { targets ->
            GuangyaTo123Sheet(
                files = targets,
                onDismiss = { transferTo123Targets = null },
                onToast = { toast(it) },
            )
        }

        transferToGuangyaTargets?.let { targets ->
            PikPakToGuangyaSheet(
                files = targets,
                onDismiss = { transferToGuangyaTargets = null },
                onToast = { toast(it) },
            )
        }

        multiTransferTargets?.let { targets ->
            GuangyaMultiTransferSheet(
                files = targets,
                onDismiss = { multiTransferTargets = null },
                onOpenConfig = { tab ->
                    multiTransferTargets = null
                    onOpenGuangyaMultiTransfer(tab)
                },
                onToast = { toast(it) },
            )
        }

        ed2kTargets?.let { targets ->
            Ed2kSheet(
                files = targets,
                onDismiss = { ed2kTargets = null },
                onToast = { toast(it) },
                onSendToPan115Chat = if (activeProvider == CloudProvider.PAN115) onOpenPan115Chat else null,
            )
        }

        val pendingSafeBoxFiles = remember(safeBoxTarget, safeBoxTargets) {
            when {
                safeBoxTarget != null -> listOf(safeBoxTarget!!)
                safeBoxTargets.isNotEmpty() -> safeBoxTargets
                else -> emptyList()
            }
        }
        if (pendingSafeBoxFiles.isNotEmpty()) {
            SafeBoxMoveSheet(
                fileName = if (pendingSafeBoxFiles.size == 1) pendingSafeBoxFiles.first().name else "${pendingSafeBoxFiles.size} 项",
                busy = safeBoxBusy,
                error = safeBoxError,
                onDismiss = {
                    if (!safeBoxBusy) {
                        safeBoxTarget = null
                        safeBoxTargets = emptyList()
                        safeBoxError = ""
                    }
                },
                onConfirm = { password ->
                    if (remoteActionBusy()) {
                        rejectRemoteAction()
                        return@SafeBoxMoveSheet
                    }
                    val targets = pendingSafeBoxFiles
                    safeBoxBusy = true
                    batchBusy = true
                    safeBoxError = ""
                    scope.launch {
                        try {
                            val boxId = if (SafeBoxSession.unlocked) {
                                SafeBoxSession.fileId
                            } else {
                                AppGraph.safeBox.unlock(password).also { SafeBoxSession.fileId = it }
                            }
                            AppGraph.files.move(targets.map { it.id }, boxId.toString())
                            safeBoxTarget = null
                            safeBoxTargets = emptyList()
                            vm.exitSelection()
                            vm.refreshSilently()
                            toast(if (targets.size == 1) "已移入保险箱" else "已移入保险箱 ${targets.size} 项")
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            safeBoxError = error.message?.takeIf { it.isNotBlank() } ?: "移入保险箱失败"
                        } finally {
                            safeBoxBusy = false
                            batchBusy = false
                        }
                    }
                },
            )
        }

        previewFile?.let { file ->
            val close = { previewFile = null }
            when (previewKindOf(file)) {
                PreviewKind.IMAGE -> ImagePreviewDialog(
                    file = file,
                    siblings = state.files,
                    onClose = close,
                    onDownload = { download(it) },
                )

                PreviewKind.AUDIO -> AudioPreviewDialog(
                    file = file,
                    onClose = close,
                    onDownload = { download(file) },
                )
                PreviewKind.PDF -> PdfPreviewDialog(file = file, onClose = close, onDownload = { download(file) })
                PreviewKind.TEXT -> TextPreviewDialog(file = file, onClose = close, onDownload = { download(file) })
                PreviewKind.OFFICE -> OfficePreviewDialog(file = file, onClose = close, onDownload = { download(file) })
                else -> Unit
            }
        }
    }
}

@Composable
internal fun FileToolbar(
    sortKey: SortKey,
    ascending: Boolean,
    filter: FileTypeFilter?,
    onSort: (SortKey, Boolean) -> Unit,
    onFilter: (FileTypeFilter?) -> Unit,
) {
    var sortOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }

    // 单行紧凑工具栏：搜索/视图/新建已上移至顶栏操作区，尽量把垂直空间留给文件列表。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Space.md, end = Space.sm, top = 2.dp, bottom = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.button))
                        .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f))
                        .clickable(role = Role.Button) { sortOpen = true }
                        .heightIn(min = 34.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sortKey.label,
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.width(Space.xxs))
                    Icon(
                        MiuixSymbols.chevronForward, if (ascending) "升序" else "降序",
                        Modifier.size(16.dp).rotate(if (ascending) -90f else 90f),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
                if (sortOpen) {
                    OverlayListPopup(
                        show = true,
                        onDismissRequest = { sortOpen = false },
                        popupModifier = Modifier.width(240.dp),
                    ) {
                        ListPopupColumn {
                            SortMenuPanel(
                                sortKey = sortKey,
                                ascending = ascending,
                                onPick = { key, asc ->
                                    sortOpen = false
                                    onSort(key, asc)
                                },
                            )
                        }
                    }
                }
            }
            if (filter != null) {
                Button(
                    onClick = { onFilter(null) },
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("类型 · ${filter.label}", color = MiuixTheme.colorScheme.primary, fontSize = FontSize.caption)
                    Spacer(Modifier.width(Space.xxs))
                    Icon(MiuixSymbols.close1, "清除类型筛选", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                }
            }
        }
        Box {
            IconButton(onClick = { filterOpen = true }) {
                Icon(
                    MiuixSymbols.filter,
                    "筛选类型",
                    Modifier.size(21.dp),
                    tint = if (filter != null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                )
            }
            if (filterOpen) {
                OverlayListPopup(show = true, onDismissRequest = { filterOpen = false }) {
                    ListPopupColumn {
                        FilterMenuPanel(filter) { type ->
                            filterOpen = false
                            onFilter(type.takeUnless { it == filter })
                        }
                    }
                }
            }
        }
    }
}

/** 列表拖动框选：长按后上下拖动，经过的行自动加选；接近上下边缘时自动滚动。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.dragSelectList(
    listState: androidx.compose.foundation.lazy.LazyListState,
    vm: FilesViewModel,
    scope: CoroutineScope,
    folderId: String,
): Modifier = pointerInput(listState, vm, folderId) {
    var anchor = -1
    detectDragGesturesAfterLongPress(
        onDragStart = { position ->
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                position.y.toInt() in it.offset..(it.offset + it.size)
            }
            val file = vm.state.files.firstOrNull { it.id == info?.key }
            if (file != null) {
                anchor = vm.state.files.indexOf(file)
                if (vm.state.selectionMode) vm.select(file) else vm.enterSelection(file)
            }
        },
        onDrag = { change, _ ->
            change.consume()
            val y = change.position.y
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                y.toInt() in it.offset..(it.offset + it.size)
            }
            val file = vm.state.files.firstOrNull { it.id == info?.key }
            if (file != null && anchor >= 0) {
                val index = vm.state.files.indexOf(file)
                val range = if (anchor <= index) anchor..index else index..anchor
                range.forEach { position -> vm.state.files.getOrNull(position)?.let(vm::select) }
            }
            if (y < 90f) scope.launch { listState.scrollBy(-48f) }
            else if (y > size.height - 90f) scope.launch { listState.scrollBy(48f) }
        },
        onDragEnd = { anchor = -1 },
        onDragCancel = { anchor = -1 },
    )
}

/** 平铺拖动框选：命中瓦片 key 后按文件顺序成段加选。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.dragSelectGrid(
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    vm: FilesViewModel,
    scope: CoroutineScope,
    folderId: String,
): Modifier = pointerInput(gridState, vm, folderId) {
    var anchor = -1
    detectDragGesturesAfterLongPress(
        onDragStart = { position ->
            val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                position.x >= it.offset.x && position.x < it.offset.x + it.size.width &&
                    position.y >= it.offset.y && position.y < it.offset.y + it.size.height
            }
            val file = vm.state.files.firstOrNull { it.id == info?.key }
            if (file != null) {
                anchor = vm.state.files.indexOf(file)
                if (vm.state.selectionMode) vm.select(file) else vm.enterSelection(file)
            }
        },
        onDrag = { change, _ ->
            change.consume()
            val y = change.position.y
            val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                change.position.x >= it.offset.x && change.position.x < it.offset.x + it.size.width &&
                    y >= it.offset.y && y < it.offset.y + it.size.height
            }
            val file = vm.state.files.firstOrNull { it.id == info?.key }
            if (file != null && anchor >= 0) {
                val index = vm.state.files.indexOf(file)
                val range = if (anchor <= index) anchor..index else index..anchor
                range.forEach { position -> vm.state.files.getOrNull(position)?.let(vm::select) }
            }
            if (y < 90f) scope.launch { gridState.scrollBy(-48f) }
            else if (y > size.height - 90f) scope.launch { gridState.scrollBy(48f) }
        },
        onDragEnd = { anchor = -1 },
        onDragCancel = { anchor = -1 },
    )
}

/**
 * 平铺瓦片：16:9 圆角封面（媒体裁切铺满，文件夹与普通文件在卡内居中显示类型图标），
 * 卡下名称最多两行居中、日期贴底，右下角竖排三点。尺寸与鸿蒙 FileTile 同口径：
 * 封面圆角 12、封面与文字间距 4、文字块高 57（两行 14sp 名称 + 12sp 日期）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileTile(
    file: PanFile,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverWidth = maxWidth
        val coverHeight = coverWidth * 9f / 16f
        val iconSize = coverHeight * 0.8f
        // 文件夹封面宽：min(0.64w, 0.76h / 0.75, 144)
        val folderWidth = minOf(coverWidth * 0.64f, coverHeight * 0.76f / 0.75f, 144.dp)

        Card(
            modifier = Modifier.fillMaxWidth() ,
            colors = CardDefaults.defaultColors(color = Color.Transparent),
            showIndication = true,
            onClick = onClick,
            onLongPress = onLongClick,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.background)
                    .then(
                        if (selected) Modifier.border(2.dp, MiuixTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                        else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (file.isFolder) {
                    FolderIcon(width = folderWidth)
                } else {
                    FileCoverVisual(file = file, iconSize = iconSize, folderWidth = folderWidth)
                }
                Pan115Badges(file, Modifier.align(Alignment.TopStart).padding(5.dp)
                    .background(MiuixTheme.colorScheme.background.copy(alpha = .92f), RoundedCornerShape(8.dp)).padding(3.dp))
                if (selectionMode) {
                    SelectionCheck(
                        selected = selected,
                        onClick = { onClick() },
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    )
                }
            }
            Spacer(Modifier.height(Space.xxs))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = Control.touch),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(start = Space.xxs)) {
                    Text(
                        file.name, fontSize = FontSize.sub, lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        formatShortDateTime(file.modifiedAt), fontSize = FontSize.caption, lineHeight = 17.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!selectionMode) {
                    IconButton(onClick = onMore, modifier = Modifier.size(Control.touch)) {
                        Icon(MiuixSymbols.more, "更多操作", Modifier.size(Control.iconMd), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }
        }
    }
}

@Composable
private fun FooterHint(
    loadingMore: Boolean,
    hasMore: Boolean,
    paginationError: String = "",
    onRetry: () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.md),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, size = 20.dp)
            paginationError.isNotEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("加载更多失败：$paginationError", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                TextButton(
                    text = "重试加载", onClick = onRetry,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                )
            }
            hasMore -> TextButton(text = "继续加载", onClick = onRetry)
            else -> Text("- 已加载全部内容 -", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun CenteredLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = MiuixSymbols.folder,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
            Spacer(Modifier.height(Space.sm))
            Text("这个文件夹是空的", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(Space.xl)) {
            Text(message, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(Space.md))
            TextButton(
                text = "重试",
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.xl, vertical = Space.xs),
                minWidth = 0.dp,
            )
        }
    }
}

/** 官方 15 类筛选（顺序与鸿蒙 FileFilterMenu 一致），不设「全部」项。 */
private data class FilterOption(val value: FileTypeFilter, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val FILTER_OPTIONS = listOf(
    FilterOption(FileTypeFilter.FOLDER, "文件夹", MiuixSymbols.folder),
    FilterOption(FileTypeFilter.DOCUMENT, "文档", MiuixSymbols.document),
    FilterOption(FileTypeFilter.IMAGE, "图片", MiuixSymbols.image),
    FilterOption(FileTypeFilter.VIDEO, "视频", MiuixSymbols.play),
    FilterOption(FileTypeFilter.AUDIO, "音频", MiuixSymbols.music1),
    FilterOption(FileTypeFilter.APPLICATION, "程序", MiuixSymbols.appData),
    FilterOption(FileTypeFilter.ARCHIVE, "压缩包", MiuixSymbols.compress),
    FilterOption(FileTypeFilter.DISC, "光盘", MiuixSymbols.album1),
    FilterOption(FileTypeFilter.TORRENT, "种子", MiuixSymbols.sort2),
    FilterOption(FileTypeFilter.SUBTITLE, "字幕", MiuixSymbols.editSubtitle),
    FilterOption(FileTypeFilter.GAME, "游戏", MiuixSymbols.gameConsole),
    FilterOption(FileTypeFilter.DESIGN, "设计", MiuixSymbols.doodlePen),
    FilterOption(FileTypeFilter.SYSTEM, "系统", MiuixSymbols.settings),
    FilterOption(FileTypeFilter.CODE, "代码", MiuixSymbols.htmlViewer),
    FilterOption(FileTypeFilter.OTHER, "其他", MiuixSymbols.more),
)

private val PAN115_OPTIONS = com.cloud123.app.data.pan115.Pan115Category.entries.map { category ->
    val icon = FILTER_OPTIONS.firstOrNull { it.value == category.filter }?.icon ?: MiuixSymbols.bookmark
    FilterOption(category.filter, category.title, icon)
} + FilterOption(FileTypeFilter.STARRED, "星标文件", MiuixSymbols.starFill)


/**
 * 类型筛选弹窗：300dp 量级的浅色面板，标题 + 类型 chip 网格。
 * 三列排布给长标签和图标留出空间。
 */
@Composable
internal fun FilterMenuPanel(selected: FileTypeFilter?, pan115: Boolean = false, onSelect: (FileTypeFilter) -> Unit) {
    Column(
        modifier = Modifier
            .width(340.dp)
            .padding(Space.sm),
    ) {
        Text(
            text = "筛选类型",
            fontSize = FontSize.caption,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        val rows = (if (pan115) PAN115_OPTIONS else FILTER_OPTIONS).chunked(3)
        rows.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                row.forEach { option ->
                    FilterChip(
                        option = option,
                        selected = selected == option.value,
                        onClick = { onSelect(option.value) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (rowIndex != rows.lastIndex) {
                Spacer(Modifier.height(Space.xs))
            }
        }
    }
}

@Composable
private fun FilterChip(
    option: FilterOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Control.touch),
        colors = ButtonDefaults.buttonColors(color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer),
        insideMargin = PaddingValues(horizontal = 6.dp),
        minWidth = 0.dp,
        minHeight = 32.dp,
    ) {
        Icon(
            imageVector = option.icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = option.label,
            fontSize = 12.sp,
            maxLines = 2,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        )
    }
}

/** 排序维度顺序与默认方向对齐官方：名称升序，创建 / 修改时间与大小默认降序。 */
private data class SortDimension(val key: SortKey, val defaultAscending: Boolean)

private val SORT_DIMENSIONS = listOf(
    SortDimension(SortKey.NAME, true),
    SortDimension(SortKey.CREATED, false),
    SortDimension(SortKey.MODIFIED, false),
    SortDimension(SortKey.SIZE, false),
)

/** 排序弹窗：行式菜单，当前维度显示方向箭头与 ✓，行间发丝线。 */
@Composable
internal fun SortMenuPanel(sortKey: SortKey, ascending: Boolean, onPick: (SortKey, Boolean) -> Unit) {
    Column(
        modifier = Modifier
            .width(240.dp),
    ) {
        SORT_DIMENSIONS.forEachIndexed { index, dimension ->
            BasicComponent(
                title = dimension.key.label + if (sortKey == dimension.key) { if (ascending) " ↑" else " ↓" } else "",
                endActions = { if (sortKey == dimension.key) Icon(MiuixSymbols.ok, "已选择", tint = MiuixTheme.colorScheme.primary) },
                onClick = {
                    if (sortKey == dimension.key) {
                        onPick(dimension.key, !ascending)
                    } else {
                        onPick(dimension.key, dimension.defaultAscending)
                    }
                },
                titleColor = BasicComponentDefaults.titleColor(if (sortKey == dimension.key) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface),
            )
        }
    }
}

@Composable
fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit,
) {
    val title = "已选择 $count 项"
    val navigation: @Composable () -> Unit = {
        PageIconButton(onClick = onClose) { Icon(MiuixSymbols.close1, "退出多选") }
    }
    val actions: @Composable RowScope.() -> Unit = {
        TextButton(
            text = if (allSelected) "取消全选" else "全选",
            onClick = onToggleAll,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
            ),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            minWidth = 0.dp,
        )
    }
    if (LocalAppearance.current.header == HeaderStyle.GLASS) {
        GlassTopAppBar(
            title = title,
            expandable = false,
            defaultWindowInsetsPadding = false,
            navigationIcon = navigation,
            actions = actions,
        )
    } else {
        SmallTopAppBar(
            title = title,
            titlePadding = 12.dp,
            defaultWindowInsetsPadding = false,
            navigationIcon = navigation,
            actions = actions,
        )
    }
}

@Composable
fun SelectionBottomBar(
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onCopy: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onOrganize: (() -> Unit)? = null,
    onFastlink: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onTags: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val count = 2 + listOfNotNull(onShare, onCopy, onRename, onTags, onOrganize, onFastlink).size
    // The parent owns alignment and bottom clearance. Constrain the whole toolbar first,
    // then share the available width evenly so the last action stays reachable.
    Box(modifier.padding(horizontal = 12.dp)) {
        FloatingToolbar(
            outSidePadding = PaddingValues(0.dp),
            showDivider = true,
        ) {
            Row(
                modifier = Modifier.width((count * 68 + 12).dp).height(56.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onShare != null) SelectionBarAction(MiuixSymbols.share, "分享", onClick = onShare)
                SelectionBarAction(MiuixSymbols.moveFile, "移动", onClick = onMove)
                if (onCopy != null) SelectionBarAction(MiuixSymbols.copy, "复制", onClick = onCopy)
                if (onRename != null) SelectionBarAction(MiuixSymbols.edit, "重命名", onClick = onRename)
                if (onTags != null) SelectionBarAction(MiuixSymbols.tags, "标签", onClick = onTags)
                if (onOrganize != null) SelectionBarAction(MiuixSymbols.ai, "整理", onClick = onOrganize)
                if (onFastlink != null) SelectionBarAction(MiuixSymbols.rocket, "秒传", onClick = onFastlink)
                if (onMore != null) SelectionBarAction(MiuixSymbols.more, "更多", onClick = onMore)
                else SelectionBarAction(MiuixSymbols.delete, "删除", danger = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun RowScope.SelectionBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    IconButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).height(48.dp),
        minWidth = 0.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = color)
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = FontSize.caption, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun BatchDeleteSheet(
    count: Int,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        Text(
            text = "移入回收站",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = Space.xs),
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "已选择的 $count 项将被移入回收站，可在回收站中还原。",
            fontSize = FontSize.body,
            lineHeight = 22.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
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
                    Text("移入回收站", fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
private fun SafeBoxFolder(dimension: Dp) {
    Box(modifier = Modifier.size(dimension), contentAlignment = Alignment.Center) {
        FolderIcon(width = dimension)
        Icon(
            imageVector = MiuixSymbols.lock,
            contentDescription = null,
            modifier = Modifier.size(dimension * 0.52f).padding(top = dimension * 0.07f),
            tint = MiuixTheme.colorScheme.onPrimary,
        )
    }
}

/** 保险箱列表首项：官方蓝色文件夹 + 白色锁 +「系统」徽标，与鸿蒙 SafeBoxEntryRow 同形。 */
@Composable
private fun SafeBoxEntryRow(onClick: () -> Unit) {
    BasicComponent(
        title = "保险箱",
        startAction = { SafeBoxFolder(Control.listFileIcon); Spacer(Modifier.width(Space.sm)) },
        endActions = { BadgeChip("系统") },
        onClick = onClick,
    )
}

/** 保险箱平铺首项：16:9 封面 + 蓝色文件夹锁 + 名称与「系统」徽标，占一个网格位。 */
@Composable
private fun SafeBoxTile(onClick: () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverWidth = maxWidth
        val coverHeight = coverWidth * 9f / 16f
        val folderWidth = minOf(coverWidth * 0.64f, coverHeight * 0.76f / 0.75f, 144.dp)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = Color.Transparent),
            onClick = onClick,
            showIndication = true,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                SafeBoxFolder(folderWidth)
            }
            Spacer(Modifier.height(Space.xxs))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = Control.touch).padding(start = Space.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "保险箱",
                    fontSize = FontSize.sub,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(Space.xs))
                BadgeChip("系统")
            }
        }
    }
}

@Composable
internal fun BoxScope.FilesContent(
    state: FilesUiState,
    contentState: FilesUiState = state,
    pan115: Boolean = false,
    bottomClearance: Dp,
    showSafeBoxEntry: Boolean,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    gridState: LazyGridState = rememberLazyGridState(),
    folderListStates: Map<String, LazyListState> = emptyMap(),
    folderGridStates: Map<String, LazyGridState> = emptyMap(),
    listGestures: Modifier = Modifier,
    gridGestures: Modifier = Modifier,
    listGesturesForFolder: (String, LazyListState) -> Modifier = { _, _ -> listGestures },
    gridGesturesForFolder: (String, LazyGridState) -> Modifier = { _, _ -> gridGestures },
    onOpenSafeBox: () -> Unit,
    onOpenSearch: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (PanFile) -> Unit,
    onDetail: (PanFile) -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
    onExitSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onToggleDisplayMode: () -> Unit,
    onSetSort: (SortKey, Boolean) -> Unit,
    onSetFilter: (FileTypeFilter?) -> Unit,
    onJumpTo: (Int) -> Unit,
    onCopyFolderId: (String) -> Unit = {},
    onRefresh: () -> Unit,
    onReload: () -> Unit,
    onRetryMore: () -> Unit,
    onRequestFolderSize: (PanFile) -> Unit,
    onToggleSelection: (PanFile) -> Unit,
    onEnterSelection: (PanFile) -> Unit,
) {
    var sortMenuOpen by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }

    PageScaffold(
        title = "文件",
        onBack = onClose,
        modifier = modifier,
        showTitle = !contentState.selectionMode,
        compact = true,
        actions = {
            if (!contentState.selectionMode) {
                com.cloud123.app.ui.components.TopBarProviderSwitcher()
                Spacer(Modifier.width(2.dp))
                PageIconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(MiuixSymbols.search, "搜索文件", Modifier.size(21.dp))
                }
                Box {
                    PageIconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            MiuixSymbols.sort1,
                            "排序方式：${contentState.sortKey.label}${if (contentState.ascending) "升序" else "降序"}",
                            Modifier.size(21.dp),
                        )
                    }
                    if (sortMenuOpen) {
                        OverlayListPopup(
                            show = true,
                            onDismissRequest = { sortMenuOpen = false },
                            popupModifier = Modifier.width(240.dp),
                        ) {
                            ListPopupColumn {
                                SortMenuPanel(
                                    sortKey = contentState.sortKey,
                                    ascending = contentState.ascending,
                                    onPick = { key, asc ->
                                        sortMenuOpen = false
                                        onSetSort(key, asc)
                                    },
                                )
                            }
                        }
                    }
                }
                Box {
                    PageIconButton(
                        onClick = { filterMenuOpen = true },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            MiuixSymbols.filter,
                            "筛选类型",
                            Modifier.size(20.dp),
                            tint = if (contentState.filter != null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        )
                    }
                    if (filterMenuOpen) {
                        OverlayListPopup(show = true, onDismissRequest = { filterMenuOpen = false }) {
                            ListPopupColumn {
                                FilterMenuPanel(contentState.filter, pan115) { type ->
                                    filterMenuOpen = false
                                    onSetFilter(type.takeUnless { it == contentState.filter })
                                }
                            }
                        }
                    }
                }
                PageIconButton(
                    onClick = onToggleDisplayMode,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        if (contentState.displayMode == FileDisplayMode.LIST) MiuixSymbols.gridView else MiuixSymbols.listView,
                        if (contentState.displayMode == FileDisplayMode.LIST) "切换为平铺视图" else "切换为列表视图",
                        Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
        },
    ) {
        if (contentState.selectionMode) {
            SelectionTopBar(
                count = contentState.selectedIds.size,
                allSelected = contentState.files.isNotEmpty() && contentState.selectedIds.size == contentState.files.size,
                onClose = onExitSelection,
                onToggleAll = onToggleSelectAll,
            )
        } else {
            val activeFilter = contentState.filter
            if (activeFilter != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Space.md, end = Space.md, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable(role = Role.Button) { onSetFilter(null) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(if (activeFilter == FileTypeFilter.STARRED) "星标文件" else "类型 · ${if (pan115 && activeFilter == FileTypeFilter.APPLICATION) "软件" else activeFilter.label}", color = MiuixTheme.colorScheme.primary, fontSize = FontSize.caption)
                        Icon(MiuixSymbols.close1, "清除类型筛选", Modifier.size(14.dp), tint = MiuixTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (contentState.crumbs.size > 1 && !contentState.selectionMode) {
            val currentFolderId = contentState.crumbs.lastOrNull()?.id.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.md, end = Space.md, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                BreadcrumbBar(
                    items = contentState.crumbs.map { BreadcrumbItem(path = it.id, text = it.name) },
                    onItemClick = onJumpTo,
                    modifier = Modifier.weight(1f),
                )
                if (currentFolderId.isNotBlank() && currentFolderId != "0") {
                    FolderIdCopyChip(
                        folderId = currentFolderId,
                        onClick = { onCopyFolderId(currentFolderId) },
                    )
                }
            }
        }

        FolderSlideContent(
            folderId = contentState.crumbs.lastOrNull()?.id ?: "0",
            direction = contentState.navigationDirection,
            modifier = Modifier.weight(1f),
        ) {
            val page = contentState
            val baseId = page.crumbs.lastOrNull()?.id ?: "0"
            val pageFolderId = if (pan115 && page.filter != null) "$baseId#${page.filter.name}" else baseId
            val pageListState = folderListStates[pageFolderId] ?: listState
            val pageGridState = folderGridStates[pageFolderId] ?: gridState
            PullToRefresh(
                isRefreshing = page.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    page.loading -> CenteredLoading()
                    page.files.isEmpty() && page.error.isNotEmpty() -> ErrorState(
                        message = page.error,
                        onRetry = onReload,
                    )
                    page.files.isEmpty() && page.hasMore -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        FooterHint(page.loadingMore, true, page.paginationError, onRetryMore)
                    }
                    page.files.isEmpty() -> EmptyState()
                    page.displayMode == FileDisplayMode.LIST -> LazyColumn(
                        state = pageListState,
                        modifier = Modifier.fillMaxSize()
                            .then(listGesturesForFolder(pageFolderId, pageListState)),
                        contentPadding = PaddingValues(bottom = bottomClearance + 84.dp),
                    ) {
                        if (page.crumbs.size == 1 && showSafeBoxEntry && !page.selectionMode) {
                            item(key = "safe_box_entry", contentType = "safe_box_entry") {
                                SafeBoxEntryRow(onClick = onOpenSafeBox)
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = Space.md + Control.listFileIcon + Space.sm, end = Space.md),
                                    thickness = Control.hairline,
                                    color = MiuixTheme.colorScheme.dividerLine,
                                )
                            }
                        }
                        items(page.files, key = { it.id }, contentType = { if (it.isFolder) "folder" else "file" }) { file ->
                            LaunchedEffect(file.id, file.folderSize, file.folderFileCount) {
                                if (file.isFolder) onRequestFolderSize(file)
                            }
                            FileListRow(
                                file = file,
                                onClick = {
                                    if (page.selectionMode) onToggleSelection(file) else onOpen(file)
                                },
                                onMore = if (page.selectionMode) null else ({ onDetail(file) }),
                                onLongClick = {
                                    if (page.selectionMode) onToggleSelection(file) else onEnterSelection(file)
                                },
                                selected = if (page.selectionMode) file.id in page.selectedIds else null,
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = Space.md + Control.listFileIcon + Space.sm, end = Space.md),
                                thickness = Control.hairline,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                        item(key = "footer", contentType = "footer") {
                            FooterHint(page.loadingMore, page.hasMore, page.paginationError, onRetryMore)
                        }
                    }
                    else -> LazyVerticalGrid(
                        state = pageGridState,
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize()
                            .then(gridGesturesForFolder(pageFolderId, pageGridState)),
                        contentPadding = PaddingValues(
                            start = Space.md,
                            end = Space.md,
                            top = Space.xs,
                            bottom = bottomClearance + 84.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        if (page.crumbs.size == 1 && showSafeBoxEntry && !page.selectionMode) {
                            item(key = "safe_box_entry", contentType = "safe_box_entry") { SafeBoxTile(onClick = onOpenSafeBox) }
                        }
                        items(page.files, key = { it.id }, contentType = { if (it.isFolder) "folder" else "file" }) { file ->
                            LaunchedEffect(file.id, file.folderSize, file.folderFileCount) {
                                if (file.isFolder) onRequestFolderSize(file)
                            }
                            FileTile(
                                file = file,
                                onClick = {
                                    if (page.selectionMode) onToggleSelection(file) else onOpen(file)
                                },
                                onMore = { onDetail(file) },
                                onLongClick = null,
                                selectionMode = page.selectionMode,
                                selected = file.id in page.selectedIds,
                            )
                        }
                        item(key = "footer", contentType = "footer", span = { GridItemSpan(maxLineSpan) }) {
                            FooterHint(page.loadingMore, page.hasMore, page.paginationError, onRetryMore)
                        }
                    }
                }
            }
        }
    }

    if (!contentState.selectionMode) {
        FloatingAddButton(
            onClick = onCreate,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = bottomClearance + 14.dp),
        )
    }

    if (contentState.selectionMode) {
        SelectionBottomBar(
            onMove = onMove,
            onCopy = onCopy,
            onRename = onRename,
            onDelete = onDelete,
            onShare = onShare,
            onMore = onMore,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .dockScrim()
                .padding(bottom = bottomClearance),
        )
    }

    if (state.navigationPending) {
        Box(
            modifier = Modifier.fillMaxSize().zIndex(2f).pointerInput(true) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
            contentAlignment = Alignment.TopCenter,
        ) {
            Row(
                modifier = Modifier.padding(top = Space.md).clip(RoundedCornerShape(24.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(horizontal = Space.md, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, size = 16.dp)
                Spacer(Modifier.width(Space.xs))
                Text("正在打开文件夹", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

/** 文件页右下角悬空新建按钮（蓝色圆形悬浮加号）。 */
@Composable
private fun FloatingAddButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(54.dp)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = primary.copy(alpha = 0.35f),
                spotColor = primary.copy(alpha = 0.35f),
            )
            .clip(CircleShape)
            .background(primary)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MiuixSymbols.add,
            contentDescription = "新建",
            tint = MiuixTheme.colorScheme.onPrimary,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
internal fun FolderIdCopyChip(
    folderId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            MiuixSymbols.copy,
            contentDescription = "复制文件夹ID $folderId",
            modifier = Modifier.size(11.5.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = "ID",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}
