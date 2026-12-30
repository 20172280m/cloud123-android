package com.cloud123.app.ui.files

import com.cloud123.app.core.supportsCloudOffline
import com.cloud123.app.ui.userMessage
import com.cloud123.app.data.TagRecord
import com.cloud123.app.AppGraph
import com.cloud123.app.ui.dockScrim
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.Crumb
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaMetaRepository
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.FolderIcon
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.ui.cleanup.FileDuplicateCheckDialog
import com.cloud123.app.ui.cleanup.StorageCleanupScreen
import com.cloud123.app.ui.library.FileFavoriteCard
import com.cloud123.app.ui.library.FileNoteSheet
import com.cloud123.app.ui.library.NoteMarkdownContent
import com.cloud123.app.ui.library.TagPickerSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/** 文件类型的中文描述：文件夹 / 「MP4 · 视频」。 */
fun fileTypeLabel(file: PanFile): String {
    if (file.isFolder) return "文件夹"
    val category = fileCategoryOf(file.name).label
    val ext = fileExtOf(file.name)
    return if (ext.isEmpty()) category else "${ext.uppercase()} · $category"
}

@Composable
fun AppSheet(
    onDismiss: () -> Unit,
    scrollable: Boolean = false,
    allowDismiss: Boolean = true,
    show: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (show) {
            closing = false
            visible = true
        } else {
            visible = false
        }
    }
    fun dismissAnimated() {
        if (!allowDismiss || closing) return
        closing = true
        visible = false
        scope.launch {
            delay(220)
            onDismiss()
        }
    }
    OverlayBottomSheet(
        show = visible,
        allowDismiss = allowDismiss,
        onDismissRequest = ::dismissAnimated,
        insideMargin = DpSize(16.dp, 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it },
            content = content,
        )
    }
}

/** 三点菜单：详情 / 重命名 / 移动到 / 删除。 */
@Composable
fun FileActionSheet(
    file: PanFile,
    onDismiss: () -> Unit,
    onDetail: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onMoveToSafeBox: (() -> Unit)? = null,
    onUnzip: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onTags: (() -> Unit)? = null,
    onNote: (() -> Unit)? = null,
    onAddToLibrary: (() -> Unit)? = null,
    onToggleDirectLink: ((Boolean) -> Unit)? = null,
    onCopyDirectLink: (() -> Unit)? = null,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
    onMultiTransfer: (() -> Unit)? = null,
    onGenerateEd2k: (() -> Unit)? = null,
    moveLabel: String = "移动到",
    pan115: Pan115Actions? = null,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        FileActionsContent(
            file = file,
            onDismiss = onDismiss,
            onDetail = onDetail,
            onRename = onRename,
            onMove = onMove,
            onCopy = onCopy,
            onDelete = onDelete,
            onDownload = onDownload,
            onShare = onShare,
            onMoveToSafeBox = onMoveToSafeBox,
            onUnzip = onUnzip,
            onFavorite = onFavorite,
            isFavorite = isFavorite,
            onTags = onTags,
            onNote = onNote,
            onAddToLibrary = onAddToLibrary,
            onToggleDirectLink = onToggleDirectLink,
            onCopyDirectLink = onCopyDirectLink,
            onTransferTo123 = onTransferTo123,
            onTransferToGuangya = onTransferToGuangya,
            onMultiTransfer = onMultiTransfer,
            onGenerateEd2k = onGenerateEd2k,
            moveLabel = moveLabel,
            pan115 = pan115,
        )
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val color = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    BasicComponent(
        title = label,
        titleColor = BasicComponentDefaults.titleColor(color),
        startAction = { Icon(icon, null, Modifier.padding(end = Space.sm).size(22.dp), tint = color) },
        onClick = onClick,
        // 更紧凑的分组行让长列表也能露出取消按钮，操作入口仍保留清晰的点击区域。
        insideMargin = PaddingValues(horizontal = Space.xs, vertical = 3.dp),
    )
}

/** 新建面板：四项与鸿蒙 CreateSheet 一致，先接通新建文件夹。 */
@Composable
fun CreateMenuSheet(
    folderName: String,
    onDismiss: () -> Unit,
    onCreateFolder: () -> Unit,
    onPickUpload: () -> Unit = {},
    onPickFolder: () -> Unit = {},
    onPickPhoto: () -> Unit = {},
    onPickLivePair: () -> Unit = {},
    onOpenOffline: () -> Unit = {},
    onOpenCleanup: () -> Unit = {},
    onUnavailable: (String) -> Unit,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        FileCreateContent(
            folderName = folderName,
            onDismiss = onDismiss,
            onCreateFolder = onCreateFolder,
            onPickUpload = onPickUpload,
            onPickFolder = onPickFolder,
            onPickPhoto = onPickPhoto,
            onPickLivePair = onPickLivePair,
            onOpenOffline = onOpenOffline,
            onOpenCleanup = onOpenCleanup,
            onUnavailable = onUnavailable,
        )
    }
}

@Composable
private fun CreateOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onPickFolder: (() -> Unit)? = null,
    badge: String = "",
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = title,
            summary = subtitle,
            startAction = { Icon(icon, null, Modifier.padding(end = Space.sm).size(24.dp), tint = MiuixTheme.colorScheme.onSurface) },
            endActions = {
                if (badge.isNotEmpty()) Text(badge, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
                if (onPickFolder != null) IconButton(onClick = onPickFolder) {
                    Icon(MiuixSymbols.folder, "选择文件夹", tint = MiuixTheme.colorScheme.onSurface)
                }
            },
            onClick = onClick,
        )
    }
}

/** 名称输入（新建文件夹 / 重命名共用）。 */
@Composable
fun NameInputSheet(
    title: String,
    initial: String,
    placeholder: String,
    confirmText: String,
    busy: Boolean,
    serverError: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    var localError by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    var fieldLaidOut by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    fun submit() {
        val name = text.trim()
        localError = when {
            name.isEmpty() -> "请输入名称"
            name.contains("/") -> "名称不能包含 /"
            else -> ""
        }
        if (localError.isEmpty() && !busy) {
            keyboard?.hide()
            focusManager.clearFocus()
            onConfirm(name)
        }
    }

    // 底部面板在独立窗口里时，组合阶段焦点节点可能尚未挂载；布局完成后再请求，避免崩溃。
    LaunchedEffect(fieldLaidOut) {
        if (!fieldLaidOut) return@LaunchedEffect
        focusRequester.requestFocus()
        keyboard?.show()
    }

    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        NameInputContent(
            title = title,
            placeholder = placeholder,
            confirmText = confirmText,
            busy = busy,
            serverError = serverError,
            onDismiss = onDismiss,
            text = text,
            localError = localError,
            focusRequester = focusRequester,
            onLayout = { fieldLaidOut = true },
            onText = { text = it; localError = "" },
            submit = ::submit,
        )
    }
}

/** 删除确认：移入回收站。 */
@Composable
fun DeleteConfirmSheet(
    file: PanFile,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        FileDeleteContent(
            file = file,
            busy = busy,
            error = error,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

/** 文件详情：与鸿蒙版 同版整页布局（页头 / 资料卡 / 文件信息 / 标签 / 备注 / 底部动作宫格）。 */
@Composable
fun FileDetailSheet(
    file: PanFile,
    location: String,
    onDismiss: () -> Unit,
    onToggleDirectLink: ((PanFile, Boolean) -> Unit)? = null,
    onCopyDirectLink: ((PanFile) -> Unit)? = null,
    directLinkBusy: Boolean = false,
    onDownload: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onOrganize: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onFastlink: (() -> Unit)? = null,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
    onMultiTransfer: (() -> Unit)? = null,
    onGenerateEd2k: (() -> Unit)? = null,
    onOpenLocation: (() -> Unit)? = null,
    onOpenDirectory: ((com.cloud123.app.model.FolderNavigationTarget) -> Unit)? = null,
    pan115: Pan115Actions? = null,
    enableDuplicateCheck: Boolean = true,
    onFilesChanged: (() -> Unit)? = null,
) {
    var showTags by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showDuplicateCheck by remember { mutableStateOf(false) }
    var deepScanTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var favoriteRevision by remember { mutableStateOf(0) }
    var detailFile by remember(file.id) { mutableStateOf(file) }
    LaunchedEffect(file) { detailFile = file }
    var mediaMeta by remember(file.id) { mutableStateOf(MediaMetaRepository.peekCached(file)) }
    var metaLoading by remember(file.id) { mutableStateOf(false) }
    var metaError by remember(file.id) { mutableStateOf("") }
    var metaProbeAttempt by remember(file.id) { mutableStateOf(0) }

    // 仅在打开当前文件详情页时按需探测单个文件的媒体信息与内封轨道，命中缓存直接复用，不给网盘列表增加额外负担。
    LaunchedEffect(file.id, metaProbeAttempt) {
        if (file.isFolder) return@LaunchedEffect
        if (mediaMeta != null) return@LaunchedEffect
        val category = fileCategoryOf(file.name)
        if (category != FileCategory.IMAGE && category != FileCategory.VIDEO && category != FileCategory.AUDIO) {
            return@LaunchedEffect
        }
        metaLoading = true
        metaError = ""
        runCatching { MediaMetaRepository.probe(file) }
            .onSuccess { meta ->
                mediaMeta = meta
                if (meta == null) metaError = "无法读取媒体信息（点击重试）"
            }
            .onFailure { metaError = "无法读取媒体信息，点击重试" }
        metaLoading = false
    }

    val favorite = LocalLibraryStore.favoriteItem(file.id) != null
    val note = LocalLibraryStore.note(file.id)
    val tags = LocalLibraryStore.tagsOf(file.id)
    val sizeText = when {
        !detailFile.isFolder -> formatSize(detailFile.size)
        detailFile.folderSize != null -> formatSize(detailFile.folderSize ?: detailFile.size)
        detailFile.size > 0 -> formatSize(detailFile.size)
        else -> "—"
    }
    val detailType = if (file.isFolder) "文件夹" else {
        val ext = fileExtOf(file.name)
        val category = fileCategoryOf(file.name).label
        if (ext.isEmpty()) category else "$category（${ext.uppercase()}）"
    }
    val directState = detailFile.directLink
    val actions = buildList {
        if (pan115 != null) {
            add(DetailAction(if (file.cloudStarred) "取消星标" else "加星标", MiuixSymbols.starFill, false, pan115.star))
            if (file.isFolder || file.cloudPinned) add(DetailAction(if (file.cloudPinned) "取消置顶" else "置顶", MiuixSymbols.pin, false, pan115.pin))
        }
        if (onDownload != null) add(DetailAction("下载", MiuixSymbols.download, false, onDownload))
        if (onMove != null) add(DetailAction("移动", MiuixSymbols.moveFile, false, onMove))
        if (onCopy != null) add(DetailAction("复制", MiuixSymbols.copy, false, onCopy))
        if (onOrganize != null) add(DetailAction("整理", MiuixSymbols.ai, false, onOrganize))
        if (onShare != null) add(DetailAction("分享", MiuixSymbols.share, false, onShare))
        if (onDelete != null) add(DetailAction("删除", MiuixSymbols.delete, true, onDelete))
        if (onFastlink != null) add(DetailAction("秒传", MiuixSymbols.rocket, false, onFastlink))
        if (enableDuplicateCheck) {
            add(
                DetailAction("文件查重", MiuixSymbols.clear, false) {
                    if (file.isFolder) {
                        deepScanTarget = file.id to file.name
                    } else {
                        showDuplicateCheck = true
                    }
                },
            )
        }
        if (onTransferTo123 != null) add(DetailAction("秒传到 123", MiuixSymbols.uploadCloud, false, onTransferTo123))
        if (onTransferToGuangya != null) add(DetailAction("秒传到光鸭", MiuixSymbols.uploadCloud, false, onTransferToGuangya))
        if (onMultiTransfer != null) add(DetailAction("秒传到小号", MiuixSymbols.transfer, false, onMultiTransfer))
        if (onGenerateEd2k != null && !file.isFolder) add(DetailAction("ED2K", MiuixSymbols.link, false, onGenerateEd2k))
        if (file.isFolder && (directState == 1 || directState == 2 || directState == 3) && onToggleDirectLink != null) {
            add(
                DetailAction(
                    if (directState == 1) "关闭直链" else "启用直链",
                    if (directState == 1) MiuixSymbols.prohibit else MiuixSymbols.link,
                    false,
                ) { if (!directLinkBusy) onToggleDirectLink(file, directState != 1) },
            )
        }
        if (!file.isFolder && directState == 1 && onCopyDirectLink != null) {
            add(DetailAction("复制直链", MiuixSymbols.link, false) {
                if (!directLinkBusy) onCopyDirectLink(file)
            })
        }
        add(
            DetailAction(
                if (favorite) "取消收藏" else "收藏",
                if (favorite) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                false,
            ) {
                if (favorite) LocalLibraryStore.removeFavorite(file.id) else LocalLibraryStore.addFavorite(file)
                favoriteRevision += 1
            },
        )
    }
    val inline = actions.take(7)
    val overflow = actions.drop(7)

    FullScreenLayer(onClose = onDismiss) {
        FileDetailContent(
            file = detailFile,
            location = location,
            onDismiss = onDismiss,
            onRename = onRename,
            onOpenLocation = onOpenLocation,
            onMore = onMore,
            sizeText = sizeText,
            detailType = detailType,
            directState = directState,
            favorite = favorite,
            metaLoading = metaLoading,
            metaError = metaError,
            mediaMeta = mediaMeta,
            onRetryMediaMeta = {
                mediaMeta = null
                metaError = ""
                metaProbeAttempt += 1
            },
            tags = tags,
            note = note,
            inline = inline,
            overflow = overflow,
            showOverflow = showOverflow,
            onOverflow = { showOverflow = it },
            onTags = { showTags = true },
            onNote = { showNote = true },
            onDuplicateCheck = if (enableDuplicateCheck) {
                {
                    if (file.isFolder) {
                        deepScanTarget = file.id to file.name
                    } else {
                        showDuplicateCheck = true
                    }
                }
            } else null,
            favoriteCard = { FileFavoriteCard(detailFile) },
        )
    }

    if (showTags) {
        TagPickerSheet(listOf(file), onDismiss = { showTags = false })
    }
    if (showNote) {
        FileNoteSheet(file, onDismiss = { showNote = false })
    }
    if (showDuplicateCheck) {
        FileDuplicateCheckDialog(
            target = detailFile,
            currentLocation = location,
            onDismiss = { showDuplicateCheck = false },
            onOpenDeepScan = { rootId, rootName ->
                showDuplicateCheck = false
                deepScanTarget = rootId to rootName
            },
            onOpenDirectory = onOpenDirectory?.let { openDir ->
                { folderTarget ->
                    showDuplicateCheck = false
                    openDir(folderTarget)
                }
            },
            onFilesChanged = { onFilesChanged?.invoke() },
        )
    }
    deepScanTarget?.let { (rootId, rootName) ->
        FullScreenLayer(onClose = { deepScanTarget = null }) {
            StorageCleanupScreen(
                onClose = { deepScanTarget = null },
                onFilesChanged = { onFilesChanged?.invoke() },
                onOpenDirectory = onOpenDirectory?.let { openDir ->
                    { folderTarget ->
                        deepScanTarget = null
                        openDir(folderTarget)
                    }
                },
                initialRootId = rootId,
                initialRootName = rootName,
                autoStart = true,
            )
        }
    }
    // 读取 revision，保证收藏/标签/备注变更后立即重组。
    @Suppress("UNUSED_VARIABLE")
    val revision = LocalLibraryStore.revision + favoriteRevision
}

internal data class DetailAction(
    val label: String,
    val icon: ImageVector,
    val danger: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun DetailActionRow(
    actions: List<DetailAction>,
    more: (() -> Unit)? = null,
    moreMenu: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth()) {
        actions.forEach { action ->
            Button(
                onClick = action.onClick,
                modifier = Modifier.weight(1f).height(62.dp),
                colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                insideMargin = PaddingValues(0.dp),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        action.icon,
                        null,
                        modifier = Modifier.size(26.dp),
                        tint = if (action.danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        action.label,
                        fontSize = FontSize.callout,
                        color = if (action.danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
        val blanks = 4 - actions.size - (if (more != null) 1 else 0)
        repeat(blanks.coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        if (more != null) {
            Box(Modifier.weight(1f)) {
                Button(
                    onClick = more,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp),
                    colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                    insideMargin = PaddingValues(0.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(MiuixSymbols.more, null, modifier = Modifier.size(26.dp), tint = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text("更多", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                moreMenu()
            }
        }
    }
}

@Composable
private fun DetailInfoLine(
    label: String,
    value: String,
    highlight: Boolean = false,
    chevron: Boolean = false,
    trailingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(64.dp),
            maxLines = 1,
        )
        Text(
            text = value,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
            color = if (highlight) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null) {
            Icon(
                trailingIcon,
                contentDescription = "复制",
                tint = if (highlight) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(15.dp),
            )
        }
        if (chevron) {
            Icon(
                MiuixSymbols.chevronForward,
                contentDescription = null,
                tint = if (highlight) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 两列横排信息单元：在一行内并排显示两组「标签 + 值」，兼顾舒展呼吸感与一屏完整展示。 */
@Composable
private fun DetailInfoPairRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = Space.sm),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = leftLabel,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
            Text(
                text = leftValue,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .width(Control.hairline)
                .height(30.dp)
                .background(MiuixTheme.colorScheme.dividerLine),
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = Space.md),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = rightLabel,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
            Text(
                text = rightValue,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailInfoDivider() {
    Box(Modifier.fillMaxWidth().height(Control.hairline).background(MiuixTheme.colorScheme.dividerLine))
}

@Composable
private fun DetailCompactActionCard(
    title: String,
    actionIcon: ImageVector,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.surface)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .clickable(onClick = onAction)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(actionIcon, null, modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Icon(
                MiuixSymbols.chevronForward,
                null,
                modifier = Modifier.size(15.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        content()
    }
}

private fun detailCount(value: Long): String = java.text.NumberFormat.getIntegerInstance().format(value)

private fun detailDateTime(timestamp: Long): String {
    if (timestamp <= 0) return "时间未知"
    return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestamp))
}

@Composable
private fun DetailQuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
        insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xs),
        minWidth = 0.dp,
        minHeight = 32.dp,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun DetailRow(label: String, value: String, maxLines: Int = 1) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            fontSize = FontSize.sub,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            fontSize = FontSize.sub,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 移动目标选择：面包屑 + 只展示文件夹，当前目录与源目录相同则不可提交。 */
@Composable
fun MovePickerSheet(
    fileName: String,
    startCrumbs: List<Crumb>,
    busy: Boolean,
    serverError: String,
    onDismiss: () -> Unit,
    onMove: (String) -> Unit,
    excludeIds: Set<String> = emptySet(),
    sourceParentId: String? = null,
    title: String = "移动到",
    confirmText: String = "移动到这里",
) {
    var crumbs by remember { mutableStateOf(startCrumbs) }
    var folders by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var reloadToken by remember { mutableStateOf(0) }

    val current = crumbs.last()
    LaunchedEffect(current.id, reloadToken) {
        loading = true
        error = ""
        runCatching {
            // 目录选择只要当前层的子文件夹：服务端带 fileTypes[] 会跨层返回，必须取普通列表再本地过滤。
            com.cloud123.app.AppGraph.files.listAll(current.id)
                .filter { it.isFolder && it.id !in excludeIds }
                .sortedBy { it.name }
        }.onSuccess { list ->
            folders = list
            loading = false
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            error = it.userMessage("加载失败")
            loading = false
        }
    }

    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        MovePickerContent(
            fileName = fileName,
            busy = busy,
            serverError = serverError,
            onMove = onMove,
            sourceParentId = sourceParentId,
            title = title,
            confirmText = confirmText,
            crumbs = crumbs,
            folders = folders,
            loading = loading,
            error = error,
            onCrumbs = { crumbs = it },
            onReload = { reloadToken += 1 },
        )
    }
}

/** 移入保险箱前的密码确认：已解锁会话由调用方直接移动，不再弹本面板。 */
@Composable
fun SafeBoxMoveSheet(
    fileName: String,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        FileSafeMoveContent(
            fileName = fileName,
            busy = busy,
            error = error,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
            password = password,
            onPassword = { password = it },
        )
    }
}

@Composable
fun BatchMoreSheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onMoveToSafeBox: (() -> Unit)? = null,
    onUnfavorite: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onTags: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onAddToLibrary: (() -> Unit)? = null,
    onEnableDirectLink: (() -> Unit)? = null,
    onDisableDirectLink: (() -> Unit)? = null,
    onOrganize: (() -> Unit)? = null,
    onFastlink: (() -> Unit)? = null,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
    onMultiTransfer: (() -> Unit)? = null,
    onGenerateEd2k: (() -> Unit)? = null,
    onWrapFolder: (() -> Unit)? = null,
) {
    // 收藏状态和直链开关都按当前勾选集实时推导，与鸿蒙 FilesSelectionBar 的“全部已收藏才显示取消收藏”一致。
    val allStarred = files.isNotEmpty() && files.all { LocalLibraryStore.favoriteItem(it.id) != null }
    val linkTargets = files.filter { it.directLink != 0 }
    val allLinkOn = linkTargets.isNotEmpty() && linkTargets.all { it.directLink == 1 }
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        FileBatchActionsContent(
            count = files.size,
            selectedFile = files.singleOrNull(),
            onDismiss = onDismiss,
            allStarred = allStarred,
            hasLinkTargets = linkTargets.isNotEmpty(),
            allLinkOn = allLinkOn,
            onDownload = onDownload,
            onFavorite = onFavorite,
            onRename = onRename,
            onMoveToSafeBox = onMoveToSafeBox,
            onUnfavorite = onUnfavorite,
            onCopy = onCopy,
            onTags = onTags,
            onDelete = onDelete,
            onAddToLibrary = onAddToLibrary,
            onEnableDirectLink = onEnableDirectLink,
            onDisableDirectLink = onDisableDirectLink,
            onOrganize = onOrganize,
            onFastlink = onFastlink,
            onTransferTo123 = onTransferTo123,
            onTransferToGuangya = onTransferToGuangya,
            onMultiTransfer = onMultiTransfer,
            onGenerateEd2k = onGenerateEd2k,
            onWrapFolder = onWrapFolder,
        )
    }
}

@Composable
fun BatchRenameSheet(
    count: Int,
    prefix: String,
    onPrefixChange: (String) -> Unit,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        FileBatchRenameContent(
            count = count,
            prefix = prefix,
            onPrefixChange = onPrefixChange,
            busy = busy,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

private fun metaRows(meta: MediaMeta, size: Long): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    when (meta.kind) {
        MediaMeta.Kind.IMAGE -> {
            if (meta.width > 0) rows += "宽度" to "${meta.width} px"
            if (meta.height > 0) rows += "高度" to "${meta.height} px"
            if (meta.width > 0) rows += "方向" to imageOrientationText(meta.width, meta.height, meta.orientation)
            if (meta.container.isNotEmpty()) rows += "图片格式" to meta.container
            if (meta.capturedAt.isNotEmpty()) rows += "拍摄时间" to meta.capturedAt
            if (meta.camera.isNotEmpty()) rows += "相机" to meta.camera
            if (meta.lens.isNotEmpty()) rows += "镜头" to meta.lens
            val shot = buildList {
                if (meta.aperture.isNotEmpty()) add(meta.aperture)
                if (meta.exposure.isNotEmpty()) add(meta.exposure)
                if (meta.iso > 0) add("ISO ${meta.iso}")
                if (meta.focalLength.isNotEmpty()) add(meta.focalLength)
            }.joinToString(" · ")
            if (shot.isNotEmpty()) rows += "拍摄参数" to shot
        }
        MediaMeta.Kind.VIDEO -> {
            if (meta.durationMs > 0) rows += "时长" to metaDuration(meta.durationMs)
            if (meta.width > 0 && meta.height > 0) rows += "分辨率" to "${meta.width} × ${meta.height}"
            if (meta.videoCodec.isNotEmpty()) rows += "视频编码" to meta.videoCodec
            if (meta.audioCodec.isNotEmpty()) rows += "音频编码" to meta.audioCodec
            if (meta.frameRate > 0f) rows += "帧率" to String.format(java.util.Locale.US, "%.2f fps", meta.frameRate)
            if (meta.durationMs > 0 && size > 0) {
                val kbps = size * 8.0 / (meta.durationMs / 1000.0) / 1000.0
                rows += "码率" to if (kbps >= 1000) String.format(java.util.Locale.US, "%.2f Mbps", kbps / 1000) else String.format(java.util.Locale.US, "%.0f kbps", kbps)
            }
            rows += "音轨数量" to "${meta.audioTracks} 条"
            rows += "字幕数量" to "${meta.subtitleTracks} 条"
            if (meta.hdr.isNotEmpty()) rows += "HDR 类型" to meta.hdr
            if (meta.container.isNotEmpty()) rows += "封装格式" to meta.container
            if (meta.colorInfo.isNotEmpty()) rows += "色彩信息" to meta.colorInfo
        }
        MediaMeta.Kind.AUDIO -> {
            if (meta.durationMs > 0) rows += "时长" to metaDuration(meta.durationMs)
            if (meta.audioCodec.isNotEmpty()) rows += "音频编码" to meta.audioCodec
            if (meta.sampleRate > 0) rows += "采样率" to sampleRateText(meta.sampleRate)
            if (meta.channels > 0) rows += "声道数" to "${meta.channels} 声道"
            if (meta.audioTracks > 0) rows += "音轨数量" to "${meta.audioTracks} 条"
        }
    }
    return rows
}

private fun imageOrientationText(width: Int, height: Int, orientation: Int): String {
    val portrait = height > width
    return when (orientation) {
        2 -> if (width >= height) "横向（水平翻转）" else "竖向（水平翻转）"
        3 -> "旋转 180°"
        4 -> "旋转 180°（垂直翻转）"
        5 -> "顺时针旋转 90°（镜像）"
        6 -> "顺时针旋转 90°（竖向）"
        7 -> "逆时针旋转 90°（镜像）"
        8 -> "逆时针旋转 90°（竖向）"
        else -> if (portrait) "竖向" else "横向"
    }
}

private fun metaDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
}

private fun sampleRateText(hz: Int): String {
    if (hz <= 0) return ""
    return if (hz >= 1000) {
        val text = String.format(java.util.Locale.US, "%.1f", hz / 1000.0).removeSuffix(".0")
        "$text kHz"
    } else "$hz Hz"
}

private data class FileGridAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** 两列等宽、按对分行；奇数项末尾保留空位，避免单项横跨整行。 */
@Composable
private fun FileActionGrid(actions: List<FileGridAction>) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        actions.chunked(2).forEach { rowActions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                rowActions.forEach { action ->
                    Card(
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
                        onClick = action.onClick,
                        showIndication = true,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(action.icon, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                action.label,
                                modifier = Modifier.weight(1f),
                                fontSize = FontSize.sub,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 2,
                                lineHeight = 18.sp,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (rowActions.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun ColumnScope.FileActionsContent(
    file: PanFile,
    onDismiss: () -> Unit,
    onDetail: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onMoveToSafeBox: (() -> Unit)? = null,
    onUnzip: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onTags: (() -> Unit)? = null,
    onNote: (() -> Unit)? = null,
    onAddToLibrary: (() -> Unit)? = null,
    onToggleDirectLink: ((Boolean) -> Unit)? = null,
    onCopyDirectLink: (() -> Unit)? = null,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
    onMultiTransfer: (() -> Unit)? = null,
    onGenerateEd2k: (() -> Unit)? = null,
    moveLabel: String = "移动到",
    pan115: Pan115Actions? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FileTypeIcon(file = file, size = 44.dp)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = file.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${fileTypeLabel(file)} · " + if (file.isFolder) "—" else formatSize(file.size),
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
    Spacer(Modifier.height(Space.md))
    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
    Spacer(Modifier.height(Space.xxs))

    var submitting by remember(file.id) { mutableStateOf(false) }
    var communitySubmitting by remember(file.id) { mutableStateOf(false) }
    val actions = buildList {
        add(MiuixSymbols.info to ("详情" to onDetail))
        if (pan115 != null) {
            add(MiuixSymbols.starFill to ((if (file.cloudStarred) "取消星标" else "加星标") to pan115.star))
            if (file.isFolder || file.cloudPinned) add(MiuixSymbols.pin to ((if (file.cloudPinned) "取消置顶" else "置顶") to pan115.pin))
        }
        if (!file.isFolder && onDownload != null) add(MiuixSymbols.download to ("下载" to onDownload))
        if (onShare != null) add(MiuixSymbols.share to ("分享" to onShare))
        if (com.cloud123.app.AppGraph.provider.current == com.cloud123.app.core.CloudProvider.CLOUD123 &&
            com.cloud123.app.ui.zy.canSubmit(file)) {
            add(MiuixSymbols.share to ("投稿到社区" to { communitySubmitting = true }))
            if (onShare != null) add(MiuixSymbols.share to ("投稿到臻影" to { submitting = true }))
        }
        if (onCopy != null) add(MiuixSymbols.copy to ("复制到" to onCopy))
        if (onTransferTo123 != null) add(MiuixSymbols.uploadCloud to ("秒传到 123" to onTransferTo123))
        if (onTransferToGuangya != null) add(MiuixSymbols.uploadCloud to ("秒传到光鸭" to onTransferToGuangya))
        if (onMultiTransfer != null) add(MiuixSymbols.transfer to ("秒传到小号" to onMultiTransfer))
        if (onGenerateEd2k != null && !file.isFolder) add(MiuixSymbols.link to ("生成 ED2K" to onGenerateEd2k))
        if (onMoveToSafeBox != null) add(MiuixSymbols.security1 to ("移入保险箱" to onMoveToSafeBox))
        if (onUnzip != null) add(MiuixSymbols.compress to ("云解压" to onUnzip))
        if (onFavorite != null) add((if (isFavorite) MiuixSymbols.favoritesFill else MiuixSymbols.favorites) to ((if (isFavorite) "取消收藏" else "收藏") to onFavorite))
        if (onTags != null) add(MiuixSymbols.tags to ("标签" to onTags))
        if (onNote != null) add(MiuixSymbols.notes to ("备注" to onNote))
        if (onAddToLibrary != null) add(MiuixSymbols.add to ("加入媒体库" to onAddToLibrary))
        if (onToggleDirectLink != null) {
            val on = file.directLink == 1
            add((if (on) MiuixSymbols.prohibit else MiuixSymbols.link) to ((if (on) "关闭直链" else "启用直链空间") to { onToggleDirectLink(!on) }))
        }
        if (onCopyDirectLink != null) add(MiuixSymbols.link to ("复制直链" to onCopyDirectLink))
        add(MiuixSymbols.edit to ("重命名" to onRename))
        add(MiuixSymbols.moveFile to (moveLabel to onMove))
    }
    FileActionGrid(actions.map { (icon, pair) -> FileGridAction(icon, pair.first, pair.second) })
    if (submitting) com.cloud123.app.ui.zy.ZySubmission(file.id, file, "") { submitting = false }
    if (communitySubmitting) com.cloud123.app.ui.community.CommunitySubmission(file.id, file) { communitySubmitting = false }
    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
    ActionRow(MiuixSymbols.delete, "删除", onDelete, danger = true)

    Spacer(Modifier.height(Space.xs))
    TextButton(
        text = "取消",
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().heightIn(min = Control.buttonHeight),
        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        minWidth = 0.dp,
    )
}

@Composable
internal fun ColumnScope.FileCreateContent(
    folderName: String,
    onDismiss: () -> Unit,
    onCreateFolder: () -> Unit,
    onPickUpload: () -> Unit = {},
    onPickFolder: () -> Unit = {},
    onPickPhoto: () -> Unit = {},
    onPickLivePair: () -> Unit = {},
    onOpenOffline: () -> Unit = {},
    onOpenCleanup: () -> Unit = {},
    onUnavailable: (String) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "新建",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onDismiss) {
            Icon(MiuixSymbols.close1, "关闭", Modifier.size(23.dp))
        }
    }
    Spacer(Modifier.height(Space.md))
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        CreateOptionRow(
            icon = MiuixSymbols.addFolder,
            title = "新建文件夹",
            subtitle = "在「$folderName」中创建",
            onClick = onCreateFolder,
        )
        val activeProvider = com.cloud123.app.AppGraph.provider.current
        CreateOptionRow(
            icon = MiuixSymbols.uploadCloud,
            title = "上传文件",
            subtitle = "一次多选文件，也可选整个文件夹",
            onClick = onPickUpload,
            onPickFolder = onPickFolder,
        )
        CreateOptionRow(
            icon = MiuixSymbols.photos,
            title = "上传照片/视频",
            subtitle = if (activeProvider == com.cloud123.app.core.CloudProvider.CLOUD123) {
                "自动识别 JPEG 动态照片，其他格式保留原文件"
            } else {
                "上传原图与视频文件"
            },
            onClick = onPickPhoto,
        )
        if (activeProvider == com.cloud123.app.core.CloudProvider.CLOUD123) {
            CreateOptionRow(
                icon = MiuixSymbols.photos,
                title = "上传动态照片配对",
                subtitle = "先选图片，再选对应短视频，文件名可不同",
                onClick = onPickLivePair,
            )
        }
        if (activeProvider.supportsCloudOffline) {
            CreateOptionRow(
                icon = MiuixSymbols.download,
                title = "离线下载",
                subtitle = "添加磁力或 http(s) 直链任务",
                onClick = onOpenOffline,
            )
        }
        CreateOptionRow(
            icon = MiuixSymbols.delete,
            title = "文件清理",
            subtitle = "扫描当前目录的空文件夹、重复与零字节文件",
            onClick = onOpenCleanup,
        )
    }
}

@Composable
internal fun ColumnScope.FileDeleteContent(
    file: PanFile,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Text(
        text = "移入回收站",
        fontSize = FontSize.title,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = Space.xs),
    )
    Spacer(Modifier.height(Space.xs))
    Text(
        text = "「${file.name}」将被移入回收站，可在回收站中还原。",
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
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                    size = 18.dp,
                )
            } else {
                Text("移入回收站", fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
internal fun ColumnScope.FileSafeMoveContent(
    fileName: String,
    busy: Boolean,
    error: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
) {
    Text("移入保险箱", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
    Spacer(Modifier.height(Space.xs))
    Text(
        text = "「$fileName」将移入加密空间，需要保险箱密码。",
        fontSize = FontSize.sub,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    Spacer(Modifier.height(Space.md))
    TextField(
        value = password,
        onValueChange = onPassword,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = !busy,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
        ),
        label = "保险箱密码",
        useLabelAsPlaceholder = true,
        colors = TextFieldDefaults.textFieldColors(borderColor = if (error.isNotBlank()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary),
    )
    if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error)
    Spacer(Modifier.height(Space.md))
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
        TextButton(
            text = if (busy) "移入中…" else "确认移入",
            onClick = { onConfirm(password) },
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            enabled = !busy && password.isNotBlank(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 8.dp),
            minWidth = 0.dp,
        )
    }
    Spacer(Modifier.height(Space.xs))
}

@Composable
internal fun ColumnScope.FileBatchRenameContent(
    count: Int,
    prefix: String,
    onPrefixChange: (String) -> Unit,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Text("批量重命名", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
    Spacer(Modifier.height(Space.xs))
    Text(
        "按「前缀 + 两位序号」重命名 $count 项，文件保留原扩展名。",
        fontSize = FontSize.sub,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    Spacer(Modifier.height(Space.md))
    TextField(
        value = prefix,
        onValueChange = onPrefixChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = !busy,
        label = "名称前缀，例如 剧集-",
        useLabelAsPlaceholder = true,
    )
    Spacer(Modifier.height(Space.xs))
    Text(
        "预览：${prefix.ifBlank { "文件" }}01、${prefix.ifBlank { "文件" }}02 …",
        fontSize = FontSize.caption,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
    Spacer(Modifier.height(Space.md))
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
        TextButton(
            text = if (busy) "重命名中…" else "开始重命名",
            onClick = onConfirm,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            enabled = !busy && prefix.isNotBlank(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 8.dp),
            minWidth = 0.dp,
        )
    }
    Spacer(Modifier.height(Space.xs))
}

@Composable
internal fun ColumnScope.MovePickerContent(
    fileName: String,
    busy: Boolean,
    serverError: String,
    onMove: (String) -> Unit,
    sourceParentId: String?,
    title: String,
    confirmText: String,
    crumbs: List<Crumb>,
    folders: List<PanFile>,
    loading: Boolean,
    error: String,
    onCrumbs: (List<Crumb>) -> Unit,
    onReload: () -> Unit,
) {
    val current = crumbs.last()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (crumbs.size > 1) {
            IconButton(
                onClick = { onCrumbs(crumbs.dropLast(1)) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(MiuixSymbols.chevronBackward, contentDescription = "上一级", modifier = Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.width(Space.xxs))
        }
        Text(
            text = title,
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        Text("「$fileName」", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Spacer(Modifier.height(Space.xs))
    BreadcrumbBar(
        items = crumbs.map { BreadcrumbItem(path = it.id, text = it.name) },
        onItemClick = { index ->
            if (index in 0 until crumbs.lastIndex) onCrumbs(crumbs.take(index + 1))
        },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(Space.xs))
    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)

    Box(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 320.dp)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = 24.dp,
                )
            }
            error.isNotEmpty() -> Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                TextButton(
                    text = "重试",
                    onClick = onReload,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            folders.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("此文件夹内没有子文件夹", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
            else -> LazyColumn {
                items(folders, key = { it.id }) { folder ->
                    ArrowPreference(
                        title = folder.name,
                        startAction = { FolderIcon(width = 26.dp); Spacer(Modifier.width(Space.sm)) },
                        onClick = { onCrumbs(crumbs + Crumb(folder.id, folder.name)) },
                    )
                }
            }
        }
    }

    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
    if (serverError.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(serverError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error, maxLines = 2)
    }
    Spacer(Modifier.height(Space.sm))
    val sameAsSource = sourceParentId != null && current.id == sourceParentId
    Button(
        onClick = { onMove(current.id) },
        enabled = !busy && !loading && error.isEmpty() && !sameAsSource,
        modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
        colors = ButtonDefaults.buttonColorsPrimary(),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                size = 18.dp,
            )
        } else {
            Text(if (sameAsSource) "已在当前目录" else confirmText, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
internal fun ColumnScope.NameInputContent(
    title: String,
    placeholder: String,
    confirmText: String,
    busy: Boolean,
    serverError: String,
    onDismiss: () -> Unit,
    text: String,
    localError: String,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onLayout: () -> Unit,
    onText: (String) -> Unit,
    submit: () -> Unit,
) {
    Text(
        text = title,
        fontSize = FontSize.title,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = Space.xs),
    )
    Spacer(Modifier.height(Space.sm))
    TextField(
        value = text,
        onValueChange = {
            if (it.length <= 255) {
                onText(it)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onLayout() }
            .focusRequester(focusRequester),
        textStyle = androidx.compose.ui.text.TextStyle(
            fontSize = FontSize.body,
            color = MiuixTheme.colorScheme.onSurface,
        ),
        minLines = 1,
        maxLines = 3,
        enabled = !busy,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        label = placeholder,
        useLabelAsPlaceholder = true,
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = serverError.ifEmpty { localError },
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        Text("${text.length}/255", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
    }
    Spacer(Modifier.height(Space.md))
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
            onClick = { submit() },
            enabled = !busy && text.isNotBlank(),
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                    size = 18.dp,
                )
            } else {
                Text(confirmText, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
internal fun FileDetailContent(
    file: PanFile,
    location: String,
    onDismiss: () -> Unit,
    onRename: (() -> Unit)?,
    onOpenLocation: (() -> Unit)?,
    onMore: (() -> Unit)?,
    sizeText: String,
    detailType: String,
    directState: Int,
    favorite: Boolean,
    metaLoading: Boolean,
    metaError: String,
    mediaMeta: MediaMeta?,
    onRetryMediaMeta: (() -> Unit)? = null,
    tags: List<TagRecord>,
    note: String,
    inline: List<DetailAction>,
    overflow: List<DetailAction>,
    showOverflow: Boolean,
    onOverflow: (Boolean) -> Unit,
    onTags: () -> Unit,
    onNote: () -> Unit,
    onDuplicateCheck: (() -> Unit)? = null,
    initialToast: String = "",
    favoriteCard: @Composable () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copyToast by remember { mutableStateOf(initialToast) }
    LaunchedEffect(copyToast) {
        if (copyToast.isNotEmpty()) {
            kotlinx.coroutines.delay(1800)
            copyToast = ""
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "详细信息",
            onBack = onDismiss,
            compact = true,
            modifier = Modifier.navigationBarsPadding(),
            actions = {
                if (onRename != null) {
                    TextButton(
                        text = "重命名",
                        onClick = onRename,
                        modifier = Modifier.height(34.dp),
                        insideMargin = PaddingValues(horizontal = 12.dp),
                        minWidth = 0.dp,
                        minHeight = 30.dp,
                    )
                    Spacer(Modifier.width(Space.xs))
                }
            },
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = Space.md, end = Space.md, top = 8.dp, bottom = 164.dp),
                ) {
                    // 资料卡：舒展图标 + 名称 + 类型 · 大小。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.surface)
                            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileTypeIcon(file = file, size = 64.dp)
                        Spacer(Modifier.width(Space.md))
                        Column(Modifier.weight(1f)) {
                            Text(
                                file.name,
                                fontSize = 18.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (sizeText == "—") detailType else "$detailType · $sizeText",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // 文件查重卡：置顶放在文件信息上方，无需下滑即可一键查重。
                    if (onDuplicateCheck != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(Radius.lg))
                                .background(MiuixTheme.colorScheme.surface)
                                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                                .clickable(onClick = onDuplicateCheck)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("文件查重", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                                Text(
                                    if (file.isFolder) "扫描此文件夹内的重复文件与空目录" else "检测同目录与全盘是否存在重复副本",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(Space.xs))
                            TextButton(
                                text = "查重",
                                onClick = onDuplicateCheck,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 15.dp, vertical = 6.dp),
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                            )
                        }
                    }

                    Text(
                        "文件信息",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.surface)
                            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                            .padding(horizontal = 14.dp),
                    ) {
                        DetailInfoPairRow(
                            leftLabel = "类型",
                            leftValue = detailType,
                            rightLabel = "大小",
                            rightValue = sizeText,
                        )
                        DetailInfoDivider()
                        if (file.isFolder) {
                            val fileCount = file.folderFileCount
                            val dirCount = file.folderDirCount
                            DetailInfoLine(
                                "包含",
                                if (fileCount != null && dirCount != null) {
                                    "${detailCount(fileCount)} 个子文件，${detailCount(dirCount)} 个子文件夹"
                                } else if (file.folderSize != null) {
                                    "正在补全目录统计"
                                } else {
                                    "计算中，请稍候"
                                },
                            )
                            DetailInfoDivider()
                        }
                        DetailInfoPairRow(
                            leftLabel = "创建时间",
                            leftValue = detailDateTime(file.createdAt),
                            rightLabel = "修改时间",
                            rightValue = detailDateTime(file.modifiedAt),
                        )
                        DetailInfoDivider()
                        DetailInfoLine(
                            label = "位置",
                            value = location,
                            highlight = onOpenLocation != null,
                            chevron = onOpenLocation != null,
                            onClick = onOpenLocation,
                        )
                        DetailInfoDivider()
                        DetailInfoPairRow(
                            leftLabel = "收藏",
                            leftValue = if (favorite) "已收藏" else "未收藏",
                            rightLabel = "直链",
                            rightValue = when (directState) {
                                1 -> "已开启"
                                3 -> "已失效"
                                else -> "未开启"
                            },
                        )
                        DetailInfoDivider()
                        val idLabel = if (file.isFolder) "文件夹ID" else "文件ID"
                        val hasId = file.id.isNotBlank()
                        DetailInfoLine(
                            label = idLabel,
                            value = file.id.ifBlank { "—" },
                            trailingIcon = if (hasId) MiuixSymbols.copy else null,
                            onClick = if (hasId) {
                                {
                                    clipboard.setText(AnnotatedString(file.id))
                                    copyToast = "已复制$idLabel：${file.id}"
                                }
                            } else {
                                null
                            },
                        )
                        if (metaLoading) {
                            DetailInfoDivider()
                            DetailInfoLine("媒体信息", "读取中…")
                        }
                        mediaMeta?.let { meta ->
                            val rows = metaRows(meta, file.size)
                            rows.chunked(2).forEach { pair ->
                                DetailInfoDivider()
                                if (pair.size == 2) {
                                    DetailInfoPairRow(
                                        leftLabel = pair[0].first,
                                        leftValue = pair[0].second,
                                        rightLabel = pair[1].first,
                                        rightValue = pair[1].second,
                                    )
                                } else {
                                    DetailInfoLine(pair[0].first, pair[0].second)
                                }
                            }
                        }
                        if (metaError.isNotEmpty()) {
                            DetailInfoDivider()
                            DetailInfoLine(
                                label = "媒体信息",
                                value = metaError,
                                highlight = onRetryMediaMeta != null,
                                onClick = onRetryMediaMeta,
                            )
                        }
                    }

                    // 标签与备注并排双卡：一屏直接可见，点击编辑。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        DetailCompactActionCard(
                            title = "标签",
                            actionIcon = MiuixSymbols.bookmark,
                            onAction = onTags,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (tags.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    tags.take(2).forEach { tag ->
                                        val color = runCatching { Color(android.graphics.Color.parseColor(tag.color)) }
                                            .getOrDefault(MiuixTheme.colorScheme.primary)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(Radius.pill))
                                                .background(color.copy(alpha = 0.12f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text(tag.name, fontSize = 11.5.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (tags.size > 2) {
                                        Text("+${tags.size - 2}", fontSize = 11.5.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                }
                            } else {
                                Text(
                                    "点击添加标签",
                                    fontSize = 12.5.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                )
                            }
                        }

                        DetailCompactActionCard(
                            title = "备注",
                            actionIcon = MiuixSymbols.notes,
                            onAction = onNote,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = note.trim().ifEmpty { "点击添加备注" },
                                fontSize = 12.5.sp,
                                color = if (note.isNotBlank()) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    favoriteCard()

                    mediaMeta?.takeIf { it.kind != MediaMeta.Kind.IMAGE }?.let { TrackListCard(it) }
                }

                // 先铺一层轻柔渐隐，避免滚动的文件信息透过底部操作区，增强文字可读性。
                if (inline.isNotEmpty() || overflow.isNotEmpty() || onMore != null) {
                    Box(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(172.dp).dockScrim(),
                    )
                    // 底部悬浮动作宫格：7 格 + 更多（玻璃胶囊，两行四列）。
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = Space.md, vertical = Space.xs),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(28.dp))
                                .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.97f))
                                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(28.dp))
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                            verticalArrangement = Arrangement.spacedBy(Space.xxs),
                        ) {
                            val moreAction: (() -> Unit)? = when {
                                overflow.isNotEmpty() -> ({ onOverflow(true) })
                                onMore != null -> onMore
                                else -> null
                            }
                            if (inline.size > 4) {
                                DetailActionRow(inline.take(4))
                            }
                            DetailActionRow(
                                actions = if (inline.size > 4) inline.drop(4) else inline,
                                more = moreAction,
                            ) {
                                AnchoredActionMenu(
                                    expanded = showOverflow && overflow.isNotEmpty(),
                                    onDismissRequest = { onOverflow(false) },
                                    title = "更多操作",
                                ) {
                                    overflow.forEach { action ->
                                        AnchoredActionMenuItem(
                                            text = action.label,
                                            icon = action.icon,
                                            danger = action.danger,
                                            onClick = {
                                                onOverflow(false)
                                                action.onClick()
                                            },
                                        )
                                    }
                                    if (onMore != null) {
                                        AnchoredActionMenuItem(
                                            text = "全部操作",
                                            icon = MiuixSymbols.more,
                                            onClick = {
                                                onOverflow(false)
                                                onMore()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (copyToast.isNotEmpty()) {
                    PageMessage(
                        copyToast,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (inline.isNotEmpty() || overflow.isNotEmpty() || onMore != null) 164.dp else 32.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FileBatchActionsContent(
    count: Int,
    onDismiss: () -> Unit,
    allStarred: Boolean,
    hasLinkTargets: Boolean,
    allLinkOn: Boolean,
    onDownload: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onMoveToSafeBox: (() -> Unit)? = null,
    onUnfavorite: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onTags: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onAddToLibrary: (() -> Unit)?,
    onEnableDirectLink: (() -> Unit)?,
    onDisableDirectLink: (() -> Unit)?,
    onOrganize: (() -> Unit)? = null,
    onFastlink: (() -> Unit)?,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
    onMultiTransfer: (() -> Unit)? = null,
    onGenerateEd2k: (() -> Unit)? = null,
    onWrapFolder: (() -> Unit)? = null,
    selectedFile: PanFile? = null,
) {
    val actions = buildList {
        if (onOrganize != null) add(MiuixSymbols.ai to ("整理" to onOrganize))
        if (onFastlink != null) add(MiuixSymbols.rocket to ("秒传" to onFastlink))
        if (onTransferTo123 != null) add(MiuixSymbols.uploadCloud to ("秒传到 123" to onTransferTo123))
        if (onTransferToGuangya != null) add(MiuixSymbols.uploadCloud to ("秒传到光鸭" to onTransferToGuangya))
        if (onMultiTransfer != null) add(MiuixSymbols.transfer to ("秒传到小号" to onMultiTransfer))
        if (onGenerateEd2k != null) add(MiuixSymbols.link to ("生成 ED2K" to onGenerateEd2k))
        if (onCopy != null) add(MiuixSymbols.copy to ("复制" to onCopy))
        if (onMoveToSafeBox != null) add(MiuixSymbols.lock to ("移入保险箱" to onMoveToSafeBox))
        if (onTags != null) add(MiuixSymbols.tags to ("标签" to onTags))
        if (allStarred && onUnfavorite != null) {
            add(MiuixSymbols.favoritesFill to ("取消收藏" to onUnfavorite))
        } else {
            add(MiuixSymbols.favorites to ("收藏" to onFavorite))
        }
        if (hasLinkTargets) {
            if (allLinkOn && onDisableDirectLink != null) {
                add(MiuixSymbols.prohibit to ("关闭直链" to onDisableDirectLink))
            } else if (onEnableDirectLink != null) {
                add(MiuixSymbols.link to ("开启直链" to onEnableDirectLink))
            }
        }
        add(MiuixSymbols.download to ("下载" to onDownload))
        add(MiuixSymbols.edit to ("批量重命名" to onRename))
        if (onWrapFolder != null) add(MiuixSymbols.folder to ("套同名文件夹" to onWrapFolder))
        if (onAddToLibrary != null) add(MiuixSymbols.add to ("加入媒体库" to onAddToLibrary))
    }
    Text("更多操作", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
    val selectionContext = selectedFile?.let { file ->
        "${file.name} · ${fileTypeLabel(file)}" + if (file.isFolder) " · 文件夹" else " · ${formatSize(file.size)}"
    }
    Text(
        if (selectionContext != null) "$selectionContext · 已选择 1 项" else "已选择 $count 项 · 常用操作",
        fontSize = FontSize.caption,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(Space.md))
    FileActionGrid(actions.map { (icon, action) -> FileGridAction(icon, action.first, action.second) })
    if (onDelete != null) {
        Spacer(Modifier.height(Space.md))
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        Spacer(Modifier.height(Space.xs))
        ActionRow(MiuixSymbols.delete, "删除所选 $count 项", onDelete, danger = true)
    }
    TextButton(
        text = "完成",
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.textButtonColors(
            color = Color.Transparent,
            textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        ),
        insideMargin = PaddingValues(vertical = Space.xs),
        minWidth = 0.dp,
    )
}

