package com.cloud123.app.ui.safebox

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.files.FilesUiState
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileListRow
import com.cloud123.app.ui.files.BatchDeleteSheet
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import com.cloud123.app.ui.files.DeleteConfirmSheet
import com.cloud123.app.ui.files.FileActionSheet
import com.cloud123.app.ui.files.FileDetailSheet
import com.cloud123.app.ui.files.FilesViewModel
import com.cloud123.app.ui.files.MovePickerSheet
import com.cloud123.app.ui.files.NameInputSheet
import com.cloud123.app.ui.files.SelectionBottomBar
import com.cloud123.app.ui.files.SelectionTopBar
import com.cloud123.app.ui.preview.ImagePreviewDialog
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

object SafeBoxSession {
    private val value = com.cloud123.app.core.SessionBoundValue<Long> {
        "${AppGraph.auth.loginUuid()}|${com.cloud123.app.core.AccountStorage.namespace}"
    }
    var fileId: Long
        get() = value.get() ?: 0L
        set(id) { if (id > 0) value.set(id) else value.clear() }
    val unlocked: Boolean get() = fileId > 0
    fun reset() = value.clear()
}

private sealed interface SafeBoxSheet {
    data class Actions(val file: PanFile) : SafeBoxSheet
    data class Detail(val file: PanFile) : SafeBoxSheet
    data class Rename(val file: PanFile) : SafeBoxSheet
    data class Move(val file: PanFile) : SafeBoxSheet
    data class Delete(val file: PanFile) : SafeBoxSheet
    data object BatchMove : SafeBoxSheet
    data object BatchDelete : SafeBoxSheet
}

@Composable
fun SafeBoxScreen(onClose: () -> Unit, onToast: (String) -> Unit = {}) {
    var unlocked by remember { mutableStateOf(SafeBoxSession.unlocked) }
    var supported by remember { mutableStateOf<Boolean?>(true) }
    var password by remember { mutableStateOf("") }
    var unlocking by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val sessionToken = remember { AppGraph.auth.currentTokenOrNull() }
    if (sessionToken == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    fun showToast(message: String) {
        toast = message
        onToast(message)
    }

    LaunchedEffect(Unit) {
        supported = true
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            kotlinx.coroutines.delay(1800)
            toast = ""
        }
    }

    if (!unlocked) {
        SafeBoxUnlockSheet(
            supported = supported,
            password = password,
            busy = unlocking,
            error = unlockError,
            onPassword = { password = it; unlockError = "" },
            onUnlock = {
                if (password.isBlank() || unlocking) return@SafeBoxUnlockSheet
                unlocking = true
                scope.launch {
                    runCatching {
                        AppGraph.auth.ensureCurrent(sessionToken)
                        AppGraph.safeBox.unlock(password).also { AppGraph.auth.ensureCurrent(sessionToken) }
                    }
                        .onSuccess { id ->
                            SafeBoxSession.fileId = id
                            unlocked = true
                            password = ""
                            unlockError = ""
                        }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; unlockError = it.userMessage("解锁失败") }
                    unlocking = false
                }
            },
            onClose = onClose,
        )
        return
    }

    val fileId = SafeBoxSession.fileId
    if (fileId <= 0L) {
        LaunchedEffect(Unit) { unlocked = false }
        return
    }
    // 只在本次进入保险箱期间保留目录和选择。锁定或退出时取消请求并销毁列表。
    val owner = remember(fileId, sessionToken) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val vm: FilesViewModel = viewModel(
        viewModelStoreOwner = owner,
        factory = viewModelFactory {
            initializer { FilesViewModel(AppGraph.files, isolatedRoot = Crumb(fileId.toString(), "保险箱")) }
        },
    )
    val state = vm.state
    var sheet by remember { mutableStateOf<SafeBoxSheet?>(null) }
    var dialogError by remember { mutableStateOf("") }
    var previewFile by remember { mutableStateOf<PanFile?>(null) }

    fun download(file: PanFile) {
        AppGraph.downloads.enqueue(file)
            .onSuccess { showToast("已加入下载") }
            .onFailure { showToast(it.userMessage("下载失败")) }
    }

    fun open(file: PanFile) {
        when {
            file.isFolder -> vm.open(file)
            fileCategoryOf(file.name) == FileCategory.IMAGE -> previewFile = file
            else -> download(file)
        }
    }

    BackHandler(enabled = sheet == null && (state.selectionMode || state.crumbs.size > 1)) {
        if (state.selectionMode) vm.exitSelection() else vm.back()
    }
    // 操作弹窗打开时返回先关弹窗，不穿透到 AppRoot 关掉整个保险箱；
    // 弹窗自带返回处理时优先级更高，这里是兜底。忙碌时与弹窗 onDismiss 一致吞掉。
    BackHandler(enabled = sheet != null) {
        if (!state.busy) sheet = null
    }

    SafeBoxContent(
        state = state,
        toast = toast,
        onBack = { if (state.selectionMode) vm.exitSelection() else if (!vm.back()) onClose() },
        onLock = {
            scope.launch {
                val result = runCatching {
                    AppGraph.auth.ensureCurrent(sessionToken)
                    AppGraph.safeBox.lock()
                }
                SafeBoxSession.reset()
                unlocked = false
                result.exceptionOrNull()?.let { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    showToast("本机已锁定，服务端锁定未确认：${failure.userMessage("请检查网络")}")
                }
            }
        },
        onOpen = ::open,
        onActions = { sheet = SafeBoxSheet.Actions(it) },
        onMove = { dialogError = ""; sheet = SafeBoxSheet.BatchMove },
        onDelete = { sheet = SafeBoxSheet.BatchDelete },
        onExitSelection = vm::exitSelection,
        onToggleSelectAll = vm::toggleSelectAll,
        onJumpTo = vm::jumpTo,
        onReload = vm::reload,
        onToggleSelection = vm::toggleSelection,
        onEnterSelection = vm::enterSelection,
        onLoadMore = vm::loadMore,
    )

    when (val current = sheet) {
        is SafeBoxSheet.Actions -> FileActionSheet(
            file = current.file,
            onDismiss = { sheet = null },
            onDetail = { sheet = SafeBoxSheet.Detail(current.file) },
            onRename = { sheet = SafeBoxSheet.Rename(current.file) },
            onMove = { sheet = SafeBoxSheet.Move(current.file) },
            onDelete = { sheet = SafeBoxSheet.Delete(current.file) },
            onDownload = { val f = current.file; sheet = null; download(f) },
            onShare = null,
            moveLabel = "移出保险箱",
        )
        is SafeBoxSheet.Detail -> FileDetailSheet(current.file, "保险箱", onDismiss = { sheet = null }, enableDuplicateCheck = false)
        is SafeBoxSheet.Rename -> NameInputSheet(
            title = "重命名",
            initial = current.file.name,
            placeholder = "输入新的名称",
            confirmText = "保存",
            busy = state.busy,
            serverError = dialogError,
            onDismiss = { if (!state.busy) sheet = null },
            onConfirm = { name ->
                dialogError = ""
                vm.rename(current.file, name) { result ->
                    result.onSuccess { sheet = null; showToast("已重命名") }
                        .onFailure { dialogError = it.userMessage("重命名失败") }
                }
            },
        )
        is SafeBoxSheet.Move -> MovePickerSheet(
            fileName = current.file.name,
            startCrumbs = listOf(Crumb("0", "全部文件")),
            busy = state.busy,
            serverError = dialogError,
            onDismiss = { if (!state.busy) sheet = null },
            onMove = { target ->
                dialogError = ""
                vm.move(current.file, target) { result ->
                    result.onSuccess { sheet = null; showToast("已移出保险箱") }
                        .onFailure { dialogError = it.userMessage("移动失败") }
                }
            },
            excludeIds = setOf(current.file.id, fileId.toString()),
        )
        is SafeBoxSheet.Delete -> DeleteConfirmSheet(
            file = current.file,
            busy = state.busy,
            error = dialogError,
            onDismiss = { if (!state.busy) sheet = null },
            onConfirm = {
                dialogError = ""
                vm.trash(current.file) { result ->
                    result.onSuccess { sheet = null; showToast("已移入回收站") }
                        .onFailure { dialogError = it.userMessage("删除失败") }
                }
            },
        )
        SafeBoxSheet.BatchMove -> MovePickerSheet(
            fileName = "移出保险箱的 ${state.selectedIds.size} 项",
            startCrumbs = listOf(Crumb("0", "全部文件")),
            busy = state.busy,
            serverError = dialogError,
            onDismiss = { if (!state.busy) sheet = null },
            onMove = { target ->
                dialogError = ""
                vm.moveSelected(target) { result ->
                    result.onSuccess { sheet = null; showToast("已移出保险箱") }
                        .onFailure { dialogError = it.userMessage("移动失败") }
                }
            },
            excludeIds = state.selectedIds + fileId.toString(),
        )
        SafeBoxSheet.BatchDelete -> BatchDeleteSheet(
            count = state.selectedIds.size,
            busy = state.busy,
            error = dialogError,
            onDismiss = { if (!state.busy) sheet = null },
            onConfirm = {
                dialogError = ""
                vm.trashSelected { result ->
                    result.onSuccess { sheet = null; showToast("已移入回收站") }
                        .onFailure { dialogError = it.userMessage("删除失败") }
                }
            },
        )
        null -> Unit
    }

    previewFile?.let { file ->
        ImagePreviewDialog(file = file, siblings = state.files, onClose = { previewFile = null })
    }
}

@Composable
internal fun SafeBoxUnlockSheet(
    supported: Boolean?,
    password: String,
    busy: Boolean,
    error: String,
    onPassword: (String) -> Unit,
    onUnlock: () -> Unit,
    onClose: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    OverlayDialog(show = true, onDismissRequest = { if (!busy) onClose() }) {
        UnlockContent(
            supported = supported,
            password = password,
            busy = busy,
            error = error,
            onPassword = onPassword,
            onUnlock = onUnlock,
            onClose = onClose,
            visible = visible,
            onVisible = { visible = it },
        )
    }
}

@Composable
private fun SafeBoxToast(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        PageMessage(message, Modifier.padding(bottom = 120.dp))
    }
}

@Composable
internal fun SafeBoxContent(
    state: FilesUiState,
    toast: String = "",
    onBack: () -> Unit,
    onLock: () -> Unit,
    onOpen: (PanFile) -> Unit,
    onActions: (PanFile) -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onExitSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onJumpTo: (Int) -> Unit,
    onReload: () -> Unit,
    onToggleSelection: (PanFile) -> Unit,
    onEnterSelection: (PanFile) -> Unit,
    onLoadMore: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "保险箱",
            onBack = onBack,
            showTitle = !state.selectionMode,
            actions = {
                PageIconButton(onClick = onLock) {
                    Icon(MiuixSymbols.lock, "锁定保险箱", tint = MiuixTheme.colorScheme.primary)
                }
            },
        ) {
            if (state.selectionMode) {
                SelectionTopBar(
                    count = state.selectedIds.size,
                    allSelected = state.files.isNotEmpty() && state.selectedIds.size == state.files.size,
                    onClose = onExitSelection,
                    onToggleAll = onToggleSelectAll,
                )
            }
            if (state.crumbs.size > 1) {
                BreadcrumbBar(
                    items = state.crumbs.map { BreadcrumbItem(path = it.id, text = it.name) },
                    onItemClick = onJumpTo,
                    modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = Space.xs),
                )
            }
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中…", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                state.error.isNotBlank() && state.files.isEmpty() -> Box(
                    Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, color = MiuixTheme.colorScheme.error)
                        TextButton(text = "重试", onClick = onReload)
                    }
                }
                state.files.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(MiuixSymbols.security1, null, modifier = Modifier.size(54.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                        Spacer(Modifier.height(Space.sm))
                        Text("保险箱是空的", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Spacer(Modifier.height(Space.xxs))
                        Text("在文件列表三点菜单中选择「移入保险箱」", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 120.dp),
                ) {
                    items(state.files, key = { it.id }) { file ->
                        FileListRow(
                            file = file,
                            onClick = { if (state.selectionMode) onToggleSelection(file) else onOpen(file) },
                            onMore = if (state.selectionMode) null else ({ onActions(file) }),
                            onLongClick = {
                                if (state.selectionMode) onToggleSelection(file) else onEnterSelection(file)
                            },
                            selected = if (state.selectionMode) file.id in state.selectedIds else null,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = Space.md + Control.listFileIcon + Space.sm, end = Space.md),
                            thickness = Control.hairline,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                    }
                    if (state.error.isNotEmpty() || state.hasMore) {
                        item {
                            val retry = state.error.isNotEmpty()
                            if (retry) Text(state.error, color = MiuixTheme.colorScheme.error)
                            TextButton(
                                text = if (retry) "重新加载" else if (state.loadingMore) "加载中…" else "加载更多",
                                onClick = { if (retry) onReload() else onLoadMore() },
                                enabled = !state.loadingMore && !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        if (state.selectionMode) {
            SelectionBottomBar(
                onMove = onMove,
                onDelete = onDelete,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
            )
        }

        if (toast.isNotEmpty()) SafeBoxToast(toast)
    }
}

@Composable
internal fun UnlockContent(
    supported: Boolean?,
    password: String,
    busy: Boolean,
    error: String,
    onPassword: (String) -> Unit,
    onUnlock: () -> Unit,
    onClose: () -> Unit,
    visible: Boolean,
    onVisible: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = Space.lg, end = Space.lg, top = Space.xl, bottom = Space.lg),
        ) {
            Text(
                "解锁保险箱",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.sm))
            Text(
                text = when (supported) {
                    false -> "当前账号尚未开通保险箱"
                    null -> "正在读取保险箱状态…"
                    else -> "解锁后可查看保险箱内的文件，离开前请点击锁定"
                },
                fontSize = FontSize.sub,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (supported != false) {
                Spacer(Modifier.height(Space.md))
                TextField(
                    value = password,
                    onValueChange = onPassword,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    trailingIcon = {
                        IconButton(onClick = { onVisible(!visible) }, modifier = Modifier.size(44.dp)) {
                            Icon(
                                if (visible) MiuixSymbols.show else MiuixSymbols.hide,
                                contentDescription = if (visible) "隐藏密码" else "显示密码",
                                modifier = Modifier.size(20.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    },
                    label = "保险箱密码",
                    useLabelAsPlaceholder = true,
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(Space.xs))
                    Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                }
                Spacer(Modifier.height(Space.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    TextButton(
                        text = "取消",
                        onClick = onClose,
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        enabled = !busy,
                        insideMargin = PaddingValues(horizontal = 8.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    )
                    TextButton(
                        text = if (busy) "解锁中…" else "解锁",
                        onClick = onUnlock,
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        enabled = !busy && password.isNotBlank(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 8.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }
    }
}
