package com.cloud123.app.ui.transfer

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import com.cloud123.app.core.formatSize
import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.DirectFolderPicker
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.supportsCloudOffline
import com.cloud123.app.core.formatSpeed
import com.cloud123.app.data.DownloadSnapshot
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.UploadConflictPolicy
import com.cloud123.app.data.UploadPhase
import com.cloud123.app.data.UploadTask
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class TransferTab(val label: String) {
    UPLOAD("上传"),
    DOWNLOAD("下载"),
    OFFLINE("离线下载"),
}

/** 传输中心：保留历史系统下载，新下载支持暂停继续与目录保存。 */
@Composable
fun TransferScreen(
    bottomClearance: Dp,
    serverAddress: String,
    serverTasks: Boolean,
    onServerTasks: (Boolean) -> Unit,
    onOpenServer: () -> Unit,
    offlineRequest: Int = 0,
    offlineAddRequest: Int = 0,
    downloadRequest: Int = 0,
    uploadRequest: Int = 0,
    addUploadRequest: Int = 0,
    onRequestConsumed: () -> Unit = {},
    active: Boolean = true,
    onClose: (() -> Unit)? = null,
) {
    val repository = AppGraph.downloads
    val context = androidx.compose.ui.platform.LocalContext.current
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val supportsOffline = activeProvider.supportsCloudOffline
    var tab by androidx.compose.runtime.saveable.rememberSaveable(activeProvider) { mutableStateOf(TransferTab.UPLOAD) }
    var snapshots by remember(repository) { mutableStateOf<List<DownloadSnapshot>>(emptyList()) }
    var offlineTasks by remember(activeProvider) { mutableStateOf<List<OfflineTask>>(emptyList()) }
    var offlineError by remember(activeProvider) { mutableStateOf("") }
    var offlineStatusMessage by remember(activeProvider) { mutableStateOf("") }
    var offlineActionBusy by remember(activeProvider) { mutableStateOf(false) }
    var offlineRefresh by remember { mutableStateOf(0) }
    var showOfflineAdd by remember { mutableStateOf(false) }
    var pickUploadFolder by remember { mutableStateOf<Array<String>?>(null) }
    var uploadFolder by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("0") }
    var showAddMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var downloadMessage by remember(repository) { mutableStateOf("") }
    var destinationLabel by remember(repository) { mutableStateOf(repository.destinationLabel()) }
    var isDefaultDestination by remember(repository) { mutableStateOf(repository.isDefaultDestination()) }
    val destinationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null)scope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repository.setDestination(uri) }
            destinationLabel = repository.destinationLabel()
            isDefaultDestination = repository.isDefaultDestination()
            downloadMessage = result.fold({ "保存目录已更新；暂停或失败的任务请点击继续/重试" }, { it.message ?: "保存目录授权失败" })
        }
    }
    var showAllFilesDialog by remember { mutableStateOf(false) }
    var showDirectDestinationPicker by remember { mutableStateOf(false) }
    var pendingDestinationPick by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && pendingDestinationPick &&
                com.cloud123.app.data.PublicDownloads.hasDirectFilesystemAccess()
            ) {
                pendingDestinationPick = false
                showDirectDestinationPicker = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var legacyStorageGranted by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val legacyStorageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        legacyStorageGranted = granted
        if (!granted) downloadMessage = "未授予存储权限，旧系统无法保存到 Download/123云盘"
    }
    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            runCatching {
                AppGraph.uploads.requireCapacity(uris.size)
                uris.forEach { AppGraph.uploads.enqueue(it, uploadFolder) }
            }.onFailure { android.widget.Toast.makeText(context, it.message ?: "上传准备失败", android.widget.Toast.LENGTH_LONG).show() }
            tab = TransferTab.UPLOAD
            onServerTasks(false)
        }
    }

    LaunchedEffect(offlineRequest, offlineAddRequest, downloadRequest, uploadRequest, addUploadRequest, active) {
        if (!active) return@LaunchedEffect
        when {
            offlineRequest > 0 || offlineAddRequest > 0 -> if (supportsOffline) {
                tab = TransferTab.OFFLINE
                showOfflineAdd = offlineAddRequest > 0
            } else android.widget.Toast.makeText(context, "当前网盘不支持离线下载", 0).show()
            downloadRequest > 0 -> tab = TransferTab.DOWNLOAD
            uploadRequest > 0 || addUploadRequest > 0 -> {
                tab = TransferTab.UPLOAD
                if (addUploadRequest > 0) pickUploadFolder = arrayOf("*/*")
            }
            else -> return@LaunchedEffect
        }
        onServerTasks(false)
        onRequestConsumed()
    }
    pickUploadFolder?.let { types ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { pickUploadFolder = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            com.cloud123.app.ui.organize.OrganizeFolderPicker(title = "上传到", selectedId = uploadFolder,
                onClose = { pickUploadFolder = null }, onPick = { id, _ ->
                    uploadFolder = id
                    pickUploadFolder = null
                    uploadLauncher.launch(types)
                })
        }
    }

    LaunchedEffect(tab, active, serverTasks) {
        if (!active || serverTasks || tab != TransferTab.DOWNLOAD) return@LaunchedEffect
        while (isActive) {
            snapshots = repository.snapshots()
            delay(1_000)
        }
    }
    LaunchedEffect(tab, offlineRefresh, active, activeProvider, serverTasks) {
        if (!active || serverTasks || !supportsOffline || tab != TransferTab.OFFLINE) return@LaunchedEffect
        while (isActive) {
            val result = runCatching { AppGraph.offline.listAll() }
            result.onSuccess {
                offlineTasks = it
                offlineError = ""
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                offlineError = it.message ?: "离线任务加载失败"
            }
            delay(5_000)
        }
    }

    // 页面隐藏时不构建实时任务列表，传输管理器仍在后台运行。
    if (!active) return

    if (showOfflineAdd) {
        OfflineAddSheet(
            onDismiss = { showOfflineAdd = false },
            onFinished = {
                showOfflineAdd = false
                offlineRefresh++
            },
        )
    }

    if (showAllFilesDialog) {
        com.cloud123.app.ui.components.AllFilesAccessDialog(
            reason = "自选下载保存目录",
            onDismiss = { showAllFilesDialog = false },
            onAuthorize = { pendingDestinationPick = true },
            onContinueWithout = { pendingDestinationPick = false; destinationLauncher.launch(null) },
        )
    }
    if (showDirectDestinationPicker) {
        DirectFolderPicker(
            title = "选择下载保存目录",
            onDismiss = { showDirectDestinationPicker = false },
            onSelect = { directory ->
                showDirectDestinationPicker = false
                scope.launch {
                    val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        repository.setDirectDestination(directory)
                    }
                    destinationLabel = repository.destinationLabel()
                    isDefaultDestination = repository.isDefaultDestination()
                    downloadMessage = result.fold(
                        { "保存目录已更新；暂停或失败的任务请点击继续/重试" },
                        { it.message ?: "保存目录不可用" },
                    )
                }
            },
        )
    }
    TransferContent(
        tab = tab,
        serverTasks = serverTasks,
        onServerTasks = { showAddMenu = false; onServerTasks(it) },
        onOpenServer = onOpenServer,
        supportsOffline = supportsOffline,
        showAddMenu = showAddMenu,
        onClose = onClose,
        onTab = { tab = it },
        onShowAddMenu = { showAddMenu = it },
        onAddOffline = { showOfflineAdd = true },
        onUpload = { pickUploadFolder = it },
        content = {
            if (serverTasks) {
                androidx.compose.runtime.key(serverAddress) {
                    ServerTaskList(serverAddress, bottomClearance, onOpenServer)
                }
                return@TransferContent
            }
            when (tab) {
                TransferTab.DOWNLOAD -> Column(Modifier.fillMaxSize()) {
                    if (repository.storageError.isNotBlank()) Text(repository.storageError, color = MiuixTheme.colorScheme.error, fontSize = FontSize.sub, modifier = Modifier.padding(Space.md))
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        if (!legacyStorageGranted) {
                            ArrowPreference(
                                title = "存储权限",
                                summary = "旧系统保存到 Download/123云盘需要，点击授权",
                                onClick = { legacyStorageLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) },
                            )
                        }
                        ArrowPreference(title = "保存目录", summary = destinationLabel, onClick = {
                            if (com.cloud123.app.data.PublicDownloads.hasDirectFilesystemAccess()) showDirectDestinationPicker = true
                            else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) showAllFilesDialog = true
                            else destinationLauncher.launch(null)
                        })
                        if (!isDefaultDestination) {
                            BasicComponent(title = "恢复默认目录", summary = "Download/123云盘", onClick = {
                                runCatching { repository.clearDestination() }
                                    .onSuccess {
                                        destinationLabel = repository.destinationLabel()
                                        isDefaultDestination = true
                                        downloadMessage = "已恢复默认保存目录 Download/123云盘"
                                    }
                                    .onFailure { downloadMessage = it.message ?: "恢复默认目录失败" }
                            })
                        }
                    }
                    if(downloadMessage.isNotBlank())Text(downloadMessage,modifier=Modifier.padding(horizontal=Space.md),fontSize=FontSize.caption,color=MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    DownloadList(
                        bottomClearance = bottomClearance,
                        snapshots = snapshots,
                        onVerify = { id ->
                            scope.launch {
                                downloadMessage = ""
                                try {
                                    repository.verifyLegacy(id)
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (failure: Exception) {
                                    downloadMessage = failure.message ?: "旧下载校验失败"
                                }
                                snapshots = repository.snapshots()
                            }
                        },
                        onPause = { id ->
                            runCatching { repository.pause(id) }.onFailure { downloadMessage = it.message ?: "暂停失败" }
                            snapshots = repository.snapshots()
                        },
                        onRetry = { id ->
                            runCatching { repository.retry(id) }.onFailure { downloadMessage = it.message ?: "重试失败" }
                            snapshots = repository.snapshots()
                        },
                        onCancel = {
                            runCatching { repository.cancel(it) }.onFailure { downloadMessage = it.message ?: "取消失败" }
                            snapshots = repository.snapshots()
                        },
                        onClearFinished = {
                            runCatching { repository.clearFinished() }.onFailure { downloadMessage = it.message ?: "清理记录失败" }
                            snapshots = repository.snapshots()
                        },
                        onOpen = { task ->
                            if (!openDownloadedFile(context, task)) downloadMessage = "没有可打开此文件的应用，或文件已被移动"
                        },
                    )
                }

                TransferTab.UPLOAD -> UploadList(bottomClearance)

                TransferTab.OFFLINE -> OfflineList(
                    bottomClearance = bottomClearance,
                    tasks = offlineTasks,
                    error = offlineError,
                    statusMessage = offlineStatusMessage,
                    busy = offlineActionBusy,
                    onDismissStatusMessage = { offlineStatusMessage = "" },
                    onAdd = { showOfflineAdd = true },
                    onRetry = { task ->
                        scope.launch {
                            offlineActionBusy = true
                            offlineStatusMessage = ""
                            runCatching { AppGraph.offline.retry(listOf(task.id)) }
                                .onSuccess { offlineError = "" }
                                .onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    offlineError = it.message ?: "重试失败"
                                }
                            offlineActionBusy = false
                            offlineRefresh++
                        }
                    },
                    onDeleteTasks = { targets, deleteFiles ->
                        scope.launch {
                            offlineActionBusy = true
                            offlineStatusMessage = if (deleteFiles) "正在删除任务并匹配云盘文件…" else "正在删除…"
                            val targetIds = targets.mapTo(hashSetOf()) { it.id }
                            runCatching {
                                com.cloud123.app.data.OfflineTaskActions.deleteTasks(
                                    tasks = targets,
                                    deleteFiles = deleteFiles,
                                    offline = AppGraph.offline,
                                    files = AppGraph.files,
                                )
                            }.onSuccess { outcome ->
                                offlineTasks = offlineTasks.filterNot { it.id in targetIds }
                                offlineError = ""
                                offlineStatusMessage = outcome.summary()
                            }.onFailure { err ->
                                if (err is kotlinx.coroutines.CancellationException) throw err
                                offlineError = err.message ?: "删除失败"
                                offlineStatusMessage = ""
                            }
                            offlineActionBusy = false
                            offlineRefresh++
                        }
                    },
                    onMoveTasks = { targets, targetParentId, targetName ->
                        scope.launch {
                            offlineActionBusy = true
                            offlineStatusMessage = "正在匹配并搬运文件至「$targetName」…"
                            runCatching {
                                com.cloud123.app.data.OfflineTaskActions.moveTaskFiles(
                                    tasks = targets,
                                    targetParentId = targetParentId,
                                    targetName = targetName,
                                    files = AppGraph.files,
                                )
                            }.onSuccess { outcome ->
                                offlineError = ""
                                offlineStatusMessage = outcome.summary()
                            }.onFailure { err ->
                                if (err is kotlinx.coroutines.CancellationException) throw err
                                offlineError = err.message ?: "搬运失败"
                                offlineStatusMessage = ""
                            }
                            offlineActionBusy = false
                        }
                    },
                    onClearFinished = {
                        scope.launch {
                            offlineActionBusy = true
                            runCatching { AppGraph.offline.removeByStatus(listOf(2)) }
                                .onSuccess {
                                    offlineTasks = offlineTasks.filterNot { it.success }
                                    offlineError = ""
                                    offlineStatusMessage = "已清空已完成任务记录"
                                }
                                .onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    offlineError = it.message ?: "清空失败"
                                }
                            offlineActionBusy = false
                            offlineRefresh++
                        }
                    },
                )
            }
        },
    )
}

@Composable
private fun TransferSegments(
    current: TransferTab,
    supportsOffline: Boolean,
    supportsUpload: Boolean,
    onSelect: (TransferTab) -> Unit,
) {
    val visibleTabs = remember(supportsOffline, supportsUpload) {
        buildList {
            if (supportsUpload) add(TransferTab.UPLOAD)
            add(TransferTab.DOWNLOAD)
            if (supportsOffline) add(TransferTab.OFFLINE)
        }
    }
    if (visibleTabs.size <= 1) return
    val selectedIndex = visibleTabs.indexOf(current).coerceAtLeast(0)
    TabRowWithContour(
        tabs = visibleTabs.map { it.label },
        selectedTabIndex = selectedIndex,
        modifier = Modifier.padding(horizontal = Space.md),
        maxWidth = if (visibleTabs.size >= 3) 320.dp else 220.dp,
        onTabSelected = { onSelect(visibleTabs[it]) },
    )
}

@Composable
private fun UploadList(bottomClearance: Dp) {
    val repository = AppGraph.uploads
    val tasks = repository.tasks
    if (repository.storageError.isNotBlank()) {
        Text(repository.storageError, color = MiuixTheme.colorScheme.error, fontSize = FontSize.sub, modifier = Modifier.padding(Space.md))
        return
    }
    if (tasks.isEmpty()) {
        EmptyTransfer("暂无上传任务", "点右上角添加文件，也可在「全部文件」中上传文件夹", MiuixSymbols.uploadCloud)
        return
    }
    UploadTasks(
        bottomClearance = bottomClearance,
        tasks = tasks,
        canRetry = repository::canRetry,
        onRetry = { repository.retry(it) },
        onConflict = { id, policy -> repository.resolveConflict(id, policy) },
        onPause = { repository.pause(it) },
        onRemove = { repository.remove(it) },
        onClear = { repository.clearFinished() },
    )
}

/** Keep the live status beside the icon. Progress and sizes get the entire card width. */
@Composable
private fun TransferCard(
    name: String,
    status: String,
    bytes: Long,
    total: Long,
    speed: Long,
    progress: Float?,
    completed: Boolean,
    failed: Boolean,
    onClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = Space.xxs),
        insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.sm),
        onClick = onClick,
        showIndication = onClick != null,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FileTypeIcon(fileName = name, size = 40.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = FontSize.callout, fontWeight = FontWeight.Medium,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                val details = when {
                    completed -> "$status · ${formatSize(if (total > 0) total else bytes)}"
                    speed > 0 -> "$status · ${formatSpeed(speed)}"
                    else -> status
                }
                Text(details, fontSize = FontSize.caption, lineHeight = 17.sp,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    color = when {
                        failed -> colors.error
                        speed > 0 -> colors.primary
                        else -> colors.onSurfaceVariantSummary
                    },
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
        if (progress != null) {
            Spacer(Modifier.height(Space.xs))
            LinearProgressIndicator(
                progress = progress,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(Radius.pill)),
                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                    foregroundColor = colors.primary, backgroundColor = colors.secondaryContainer,
                ),
                height = 4.dp,
            )
            Spacer(Modifier.height(Space.xxs))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(transferSizeLabel(bytes, total), modifier = Modifier.weight(1f),
                    fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                if (total > 0) Text("${(progress * 100).toInt()}%", fontSize = FontSize.caption,
                    fontWeight = FontWeight.Medium, color = colors.onSurface)
            }
        }
        extra()
    }
}

internal enum class TransferSection { ACTIVE, ATTENTION, DONE }

internal val DownloadSnapshot.section: TransferSection
    get() = when {
        successful -> TransferSection.DONE
        running && !legacyFinished -> TransferSection.ACTIVE
        else -> TransferSection.ATTENTION
    }

internal val UploadTask.section: TransferSection
    get() = when {
        phase == UploadPhase.DONE -> TransferSection.DONE
        active -> TransferSection.ACTIVE
        else -> TransferSection.ATTENTION
    }

internal fun transferSizeLabel(bytes: Long, total: Long): String =
    if (total > 0) "${formatSize(bytes)} / ${formatSize(total)}" else "已传输 ${formatSize(bytes)}"

@Composable
internal fun TransferControl(label: String, onClick: () -> Unit) {
    TextButton(
        text = label, onClick = onClick,
        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
        insideMargin = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
        minWidth = 48.dp, minHeight = 48.dp,
    )
}

@Composable
private fun RemoveControl(label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(MiuixSymbols.close1, label, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun UploadRow(task: UploadTask, retryAvailable: Boolean, onRetry: () -> Unit, onConflict: (UploadConflictPolicy) -> Unit, onCancel: () -> Unit) {
    val failed = task.phase == UploadPhase.ERROR
    val paused = task.phase == UploadPhase.PAUSED
    TransferCard(
        name = task.name,
        status = if (failed) task.error.ifBlank { task.phase.label } else task.phase.label,
        bytes = task.bytes,
        total = task.size,
        speed = if (task.phase == UploadPhase.UPLOADING) task.speed else 0,
        progress = task.progress.takeIf { task.active || paused },
        completed = task.phase == UploadPhase.DONE,
        failed = failed,
        actions = {
            if (task.active) {
                IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                    Icon(MiuixSymbols.pause, "暂停上传", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                }
            } else {
                if ((paused || failed) && retryAvailable) TransferControl(if (paused) "继续" else "重试", onRetry)
                RemoveControl("移除记录", onCancel)
            }
        },
    ) {
        if (task.phase == UploadPhase.CONFLICT) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                listOf(UploadConflictPolicy.KEEP_BOTH, UploadConflictPolicy.OVERWRITE, UploadConflictPolicy.SKIP).filterNot {
                    it == UploadConflictPolicy.OVERWRITE && AppGraph.provider.current in setOf(CloudProvider.QUARK, CloudProvider.PAN115)
                }.forEach { policy ->
                    TransferControl(policy.label) { onConflict(policy) }
                }
            }
        }
    }
}

@Composable
internal fun DownloadList(
    bottomClearance: Dp,
    snapshots: List<DownloadSnapshot>,
    onVerify: (Long) -> Unit,
    onPause: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onClearFinished: () -> Unit,
    onOpen: (DownloadSnapshot) -> Unit = {},
) {
    if (snapshots.isEmpty()) {
        EmptyTransfer("暂无下载任务", "在文件列表三点菜单中选择「下载」")
        return
    }
    val (active, needsAttention, done) = remember(snapshots) {
        val groups = snapshots.groupBy { it.section }
        Triple(
            groups[TransferSection.ACTIVE].orEmpty(),
            groups[TransferSection.ATTENTION].orEmpty(),
            groups[TransferSection.DONE].orEmpty(),
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = bottomClearance),
    ) {
        if (active.isNotEmpty()) {
            item(key = "dl_header_active", contentType = "header") { GroupHeader("进行中 ${active.size}") }
            items(active, key = { it.id }, contentType = { "download" }) { task ->
                DownloadRow(task, onCancel, onPause, onRetry, onVerify, onOpen)
            }
        }
        if (needsAttention.isNotEmpty()) {
            item(key = "dl_header_attention", contentType = "header") { GroupHeader("待处理 ${needsAttention.size}") }
            items(needsAttention, key = { it.id }, contentType = { "download" }) { task ->
                DownloadRow(task, onCancel, onPause, onRetry, onVerify, onOpen)
            }
        }
        if (done.isNotEmpty()) {
            item(key = "dl_header_done", contentType = "header") {
                GroupHeader("已完成 ${done.size}") {
                    TextButton(
                        text = "清除完成记录",
                        onClick = onClearFinished,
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
            items(done, key = { it.id }, contentType = { "download" }) { task ->
                DownloadRow(task, onCancel, onPause, onRetry, onVerify, onOpen)
            }
        }
    }
}

@Composable
private fun GroupHeader(title: String, action: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.md, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = FontSize.callout, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun DownloadRow(task: DownloadSnapshot, onCancel: (Long) -> Unit, onPause: (Long) -> Unit, onRetry: (Long) -> Unit, onVerify: (Long) -> Unit, onOpen: (DownloadSnapshot) -> Unit = {}) {
    TransferCard(
        name = task.name,
        status = task.statusLabel(),
        bytes = task.bytes,
        total = task.totalBytes,
        speed = if (task.running) task.speed else 0,
        progress = task.progress.takeUnless { task.successful || task.failed || task.legacyFinished },
        completed = task.successful,
        failed = task.failed,
        onClick = if (task.successful && task.localUri.isNotBlank()) ({ onOpen(task) }) else null,
        actions = {
            if (task.legacyFinished && !task.verifying && !task.successful) {
                TransferControl("校验") { onVerify(task.id) }
            }
            if (task.managed && !task.successful) {
                if (task.running) {
                    IconButton(onClick = { onPause(task.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(MiuixSymbols.pause, "暂停下载", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                    }
                } else {
                    TransferControl(if (task.failed) "重试" else "继续") { onRetry(task.id) }
                }
            }
            val finished = task.successful || task.failed || task.legacyFinished
            RemoveControl(if (finished) "移除记录" else "取消下载") { onCancel(task.id) }
        },
    )
}

@Composable
private fun EmptyTransfer(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector = MiuixSymbols.download) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.surface)
                    .border(0.5.dp, MiuixTheme.colorScheme.dividerLine, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(Space.md))
            Text(title, fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.xs))
            Text(
                text = subtitle,
                fontSize = FontSize.sub,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 64.dp),
            )
        }
    }
}

@Composable
internal fun TransferContent(
    tab: TransferTab,
    serverTasks: Boolean,
    onServerTasks: (Boolean) -> Unit,
    onOpenServer: () -> Unit,
    supportsOffline: Boolean = true,
    supportsUpload: Boolean = true,
    showAddMenu: Boolean,
    onClose: (() -> Unit)? = null,
    onTab: (TransferTab) -> Unit,
    onShowAddMenu: (Boolean) -> Unit,
    onAddOffline: () -> Unit,
    onUpload: (Array<String>) -> Unit,
    content: @Composable () -> Unit,
) {
    PageScaffold(
        title = "传输任务",
        embedded = onClose == null,
        showTitle = onClose != null,
        onBack = onClose,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.md), verticalAlignment = Alignment.CenterVertically) {
            TaskSourceTabs(serverTasks, onServerTasks)
            Spacer(Modifier.weight(1f))
            if (serverTasks) {
                PageIconButton(onClick = onOpenServer) {
                    Icon(MiuixSymbols.settings, "云合服务器", Modifier.size(22.dp))
                }
            } else Box {
                val showAdd = (supportsOffline && tab == TransferTab.OFFLINE) || supportsUpload
                if (showAdd) {
                    val addTask: () -> Unit = {
                        if (supportsOffline && tab == TransferTab.OFFLINE) onAddOffline() else onShowAddMenu(true)
                    }
                    val addDescription = if (supportsOffline && tab == TransferTab.OFFLINE) "新建任务" else "继续添加"
                    PageIconButton(onClick = addTask) {
                        Icon(MiuixSymbols.add, addDescription, Modifier.size(24.dp))
                    }
                    if (showAddMenu && supportsUpload) {
                        OverlayListPopup(
                            show = true,
                            onDismissRequest = { onShowAddMenu(false) },
                        ) {
                            ListPopupColumn {
                                UploadMenuContent(onShowAddMenu, onUpload)
                            }
                        }
                    }
                }
            }
        }
        if (!serverTasks) TransferSegments(current = tab, supportsOffline = supportsOffline, supportsUpload = supportsUpload, onSelect = onTab)
        Spacer(Modifier.height(Space.xs))
        content()
    }
}

@Composable
internal fun UploadTasks(
    bottomClearance: Dp,
    tasks: List<UploadTask>,
    canRetry: (Long) -> Boolean,
    onRetry: (Long) -> Unit,
    onConflict: (Long, UploadConflictPolicy) -> Unit,
    onPause: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
) {
    val (active, attention, done) = remember(tasks) {
        val groups = tasks.groupBy { it.section }
        Triple(
            groups[TransferSection.ACTIVE].orEmpty(),
            groups[TransferSection.ATTENTION].orEmpty(),
            groups[TransferSection.DONE].orEmpty(),
        )
    }
    val hasFailures = attention.any { it.phase == UploadPhase.ERROR }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = bottomClearance),
    ) {
        if (active.isNotEmpty()) {
            item(key = "up_header_active", contentType = "header") { GroupHeader("进行中 ${active.size}") }
            items(active, key = { it.id }, contentType = { "upload" }) { task ->
                UploadRow(task, retryAvailable = canRetry(task.id), onRetry = { onRetry(task.id) }, onConflict = { onConflict(task.id, it) }) { onPause(task.id) }
            }
        }
        if (attention.isNotEmpty()) {
            item(key = "up_header_attention", contentType = "header") { GroupHeader("待处理 ${attention.size}") }
            items(attention, key = { it.id }, contentType = { "upload" }) { task ->
                UploadRow(task, retryAvailable = canRetry(task.id), onRetry = { onRetry(task.id) }, onConflict = { onConflict(task.id, it) }) { onRemove(task.id) }
            }
        }
        if (done.isNotEmpty() || hasFailures) {
            item(key = "up_header_done", contentType = "header") {
                GroupHeader(if (done.isEmpty()) "" else "已完成 ${done.size}") {
                    TextButton(
                        text = when {
                            done.isEmpty() -> "清除失败记录"
                            hasFailures -> "清除完成和失败记录"
                            else -> "清除完成记录"
                        },
                        onClick = onClear,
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
            items(done, key = { it.id }, contentType = { "upload" }) { task ->
                UploadRow(task, retryAvailable = canRetry(task.id), onRetry = { onRetry(task.id) }, onConflict = { onConflict(task.id, it) }) { onRemove(task.id) }
            }
        }
    }
}

@Composable
internal fun UploadMenuContent(
    onShowAddMenu: (Boolean) -> Unit,
    onUpload: (Array<String>) -> Unit,
) {
    BasicComponent(
        title = "照片/视频",
        onClick = {
            onShowAddMenu(false)
            onUpload(arrayOf("image/*", "video/*"))
        },
    )
    BasicComponent(
        title = "文件",
        onClick = {
            onShowAddMenu(false)
            onUpload(arrayOf("*/*"))
        },
    )
}


/** 已下载文件用系统选择器打开：content Uri 直接用，file 路径走 FileProvider。 */
private fun openDownloadedFile(context: android.content.Context, task: DownloadSnapshot): Boolean {
    val raw = task.localUri.trim()
    if (raw.isEmpty()) return false
    val parsed = android.net.Uri.parse(raw)
    val uri = when (parsed.scheme) {
        "content" -> parsed
        "file" -> runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                java.io.File(parsed.path.orEmpty()),
            )
        }.getOrNull() ?: return false
        else -> runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                java.io.File(raw),
            )
        }.getOrNull() ?: return false
    }
    val ext = task.name.substringAfterLast('.', "").lowercase()
    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
        ?: "*/*"
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        context.startActivity(android.content.Intent.createChooser(view, "选择用什么应用打开"))
        true
    }.getOrDefault(false)
}
