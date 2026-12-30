package com.cloud123.app.ui.backup

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.WebDavSyncConfig
import com.cloud123.app.core.WebDavSyncConfigStore
import com.cloud123.app.core.WebDavSyncMeta
import com.cloud123.app.core.WebDavSyncMode
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.BackupStore
import com.cloud123.app.data.Cloud123WebDavLinker
import com.cloud123.app.data.RemoteBackupEntry
import com.cloud123.app.data.WebdavAccount
import com.cloud123.app.data.WebdavList
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceIcon
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupScreen(
    onClose: () -> Unit,
    onOpenMount: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = remember { AccountStorage.namespace }
    val cloud123AuthState by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val cloud123LoggedIn = cloud123AuthState is AuthState.LoggedIn
    val webDavRevision = WebDavSyncConfigStore.revision
    val webDavConfig = remember(webDavRevision) { WebDavSyncConfigStore.load() }
    val webDavMeta = remember(webDavRevision) { WebDavSyncConfigStore.loadMeta() }

    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<BackupStore.Document?>(null) }
    var pendingName by remember { mutableStateOf("") }

    var showCloud123Sheet by remember { mutableStateOf(false) }
    var showCustomSheet by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showRemoteSheet by remember { mutableStateOf(false) }
    var confirmCreate123 by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    var remoteDeleting by remember { mutableStateOf<RemoteBackupEntry?>(null) }

    var remoteBackups by remember { mutableStateOf<List<RemoteBackupEntry>>(emptyList()) }
    var remoteLoading by remember { mutableStateOf(false) }
    var remoteError by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) {
            busy = false
            busyLabel = ""
            return@rememberLauncherForActivityResult
        }
        busy = true
        busyLabel = "正在导出…"
        scope.launch {
            try {
                runCatching {
                    val text = withContext(Dispatchers.IO) {
                        BackupStore.export(context, account, includeAllAccounts = true)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                            ?: throw IllegalStateException("无法写入备份文件")
                    }
                }.onSuccess {
                    status = "已导出全量备份文件"
                    error = ""
                }.onFailure {
                    if (it is CancellationException) throw it
                    error = it.userMessage("导出失败")
                }
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) {
            busy = false
            busyLabel = ""
            return@rememberLauncherForActivityResult
        }
        busy = true
        busyLabel = "正在读取备份…"
        scope.launch {
            try {
                runCatching {
                    val text = withContext(Dispatchers.IO) {
                        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                job.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                require(output.size() + read <= BackupStore.MAX_BACKUP_BYTES) { "备份文件超过 32 MB 上限" }
                                output.write(buffer, 0, read)
                            }
                            output.toString("UTF-8")
                        } ?: throw IllegalStateException("无法读取备份文件")
                    }
                    withContext(Dispatchers.IO) { BackupStore.parse(text) }
                }.onSuccess {
                    pending = it
                    pendingName = uri.lastPathSegment.orEmpty()
                    error = ""
                }.onFailure {
                    if (it is CancellationException) throw it
                    error = it.userMessage("导入失败")
                }
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    fun loadRemoteList(target: WebDavSyncConfig) {
        remoteLoading = true
        remoteError = ""
        scope.launch {
            try {
                remoteBackups = AppGraph.webDavSync.listBackups(target)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                remoteError = err.userMessage("读取远端备份列表失败")
            } finally {
                remoteLoading = false
            }
        }
    }

    fun uploadToWebDav(target: WebDavSyncConfig) {
        if (busy) return
        busy = true
        busyLabel = "正在上传到 WebDAV…"
        error = ""
        status = ""
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    BackupStore.export(context, account, includeAllAccounts = true)
                }
                val result = AppGraph.webDavSync.uploadBackup(target, json)
                val pruneText = if (result.prunedCount > 0) " · 已清理 ${result.prunedCount} 份旧快照" else ""
                val msg = "已上传 ${result.fileName}（${formatSize(result.sizeBytes)}）$pruneText"
                WebDavSyncConfigStore.recordSyncSuccess("上传成功 · ${formatSize(result.sizeBytes)}")
                status = msg
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                val msg = err.userMessage("上传到 WebDAV 失败")
                WebDavSyncConfigStore.recordSyncError(msg)
                error = msg
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    fun testWebDav(target: WebDavSyncConfig) {
        if (busy) return
        busy = true
        busyLabel = "正在测试 WebDAV 连接…"
        error = ""
        status = ""
        scope.launch {
            try {
                val count = AppGraph.webDavSync.testConnection(target)
                status = "连接成功 · 远端目录「${target.remoteDir}」共有 $count 份备份文件"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                error = err.userMessage("WebDAV 连接失败")
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    fun downloadForRestore(target: WebDavSyncConfig, entry: RemoteBackupEntry) {
        if (busy) return
        showRemoteSheet = false
        busy = true
        busyLabel = "正在下载远端备份…"
        error = ""
        status = ""
        scope.launch {
            try {
                val text = AppGraph.webDavSync.downloadBackup(target, entry)
                val doc = withContext(Dispatchers.IO) { BackupStore.parse(text) }
                pending = doc
                pendingName = entry.name
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                error = err.userMessage("下载或解析远端备份失败")
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    BackupContent(
        config = webDavConfig,
        meta = webDavMeta,
        cloud123LoggedIn = cloud123LoggedIn,
        busy = busy,
        busyLabel = busyLabel,
        status = status,
        error = error,
        onClose = { if (!busy) onClose() },
        onUploadWebDav = { webDavConfig?.let(::uploadToWebDav) },
        onOpenRemoteList = {
            webDavConfig?.let {
                showRemoteSheet = true
                loadRemoteList(it)
            }
        },
        onTestWebDav = { webDavConfig?.let(::testWebDav) },
        onOpenSyncOptions = { showOptionsSheet = true },
        onOpenCloud123Link = {
            if (!cloud123LoggedIn) {
                error = "请先登录 123 云盘后再联动其自带 WebDAV"
            } else {
                error = ""
                showCloud123Sheet = true
            }
        },
        onOpenCustomWebDav = {
            error = ""
            showCustomSheet = true
        },
        onOpenMount = onOpenMount?.takeIf { cloud123LoggedIn },
        onExport = {
            if (busy) return@BackupContent
            error = ""
            status = ""
            val name = "云合备份-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date()) + ".json"
            busy = true
            busyLabel = "等待选择保存位置…"
            try {
                exportLauncher.launch(name)
            } catch (failure: Exception) {
                busy = false
                busyLabel = ""
                error = failure.userMessage("无法打开文件选择器")
            }
        },
        onImport = {
            if (busy) return@BackupContent
            error = ""
            status = ""
            busy = true
            busyLabel = "等待选择备份文件…"
            try {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            } catch (failure: Exception) {
                busy = false
                busyLabel = ""
                error = failure.userMessage("无法打开文件选择器")
            }
        },
    )

    if (showCloud123Sheet) {
        Cloud123WebDavLinkSheet(
            currentAccountId = webDavConfig?.takeIf { it.mode == WebDavSyncMode.CLOUD123 }?.cloud123AccountId ?: 0L,
            onDismiss = { showCloud123Sheet = false },
            onSelectAccount = { overview, target ->
                runCatching {
                    val config = Cloud123WebDavLinker.buildConfigForAccount(overview, target)
                    WebDavSyncConfigStore.save(config)
                    config
                }.onSuccess { saved ->
                    showCloud123Sheet = false
                    status = "已联动 123 云盘 WebDAV：${target.app}（${saved.remoteDir}）"
                    error = ""
                    testWebDav(saved)
                }.onFailure { err ->
                    error = err.userMessage("绑定 123 WebDAV 失败")
                }
            },
            onCreateDedicated = {
                showCloud123Sheet = false
                confirmCreate123 = true
            },
        )
    }

    if (confirmCreate123) {
        OverlayDialog(
            show = true,
            title = "一键联动 123 WebDAV",
            onDismissRequest = { if (!busy) confirmCreate123 = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "将在 123 云盘根目录复用或新建「云合备份」文件夹，并复用或创建同名的读写 WebDAV 账号，自动完成绑定与连接测试。",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "取消",
                            onClick = { confirmCreate123 = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "确认创建并绑定",
                            onClick = {
                                confirmCreate123 = false
                                busy = true
                                busyLabel = "正在联动 123 WebDAV…"
                                error = ""
                                status = ""
                                scope.launch {
                                    try {
                                        val saved = Cloud123WebDavLinker.createOrReuseDedicatedAccount()
                                        val count = AppGraph.webDavSync.testConnection(saved)
                                        status = "已联动 123「${saved.cloud123AppName}」（目录：${saved.cloud123FolderPath}），当前共 $count 份备份"
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (err: Exception) {
                                        error = err.userMessage("一键联动 123 WebDAV 失败")
                                    } finally {
                                        busy = false
                                        busyLabel = ""
                                    }
                                }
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

    if (showCustomSheet) {
        CustomWebDavConfigSheet(
            initial = webDavConfig?.takeIf { it.mode == WebDavSyncMode.CUSTOM },
            onDismiss = { showCustomSheet = false },
            onSaved = { saved ->
                showCustomSheet = false
                status = "已保存自定义 WebDAV 配置"
                error = ""
                testWebDav(saved)
            },
        )
    }

    if (showOptionsSheet && webDavConfig != null) {
        WebDavSyncOptionsSheet(
            config = webDavConfig,
            onDismiss = { showOptionsSheet = false },
            onSave = { auto, keep, dir ->
                WebDavSyncConfigStore.updateSyncOptions(auto, keep, dir)
                showOptionsSheet = false
                status = "已更新 WebDAV 同步设置"
                error = ""
            },
            onUnlink = {
                showOptionsSheet = false
                confirmUnlink = true
            },
        )
    }

    if (confirmUnlink) {
        OverlayDialog(
            show = true,
            title = "解除 WebDAV 绑定",
            onDismissRequest = { confirmUnlink = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "仅清除本机保存的 WebDAV 同步配置与加密密码，不会删除远端备份文件，也不会删除 123 云盘中的 WebDAV 账号。",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "取消",
                            onClick = { confirmUnlink = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "解除绑定",
                            onClick = {
                                confirmUnlink = false
                                WebDavSyncConfigStore.clear()
                                status = "已解除 WebDAV 同步配置"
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

    if (showRemoteSheet && webDavConfig != null) {
        RemoteBackupsSheet(
            remoteDir = webDavConfig.remoteDir,
            items = remoteBackups,
            loading = remoteLoading,
            error = remoteError,
            onRefresh = { loadRemoteList(webDavConfig) },
            onSelect = { downloadForRestore(webDavConfig, it) },
            onDelete = { remoteDeleting = it },
            onDismiss = { showRemoteSheet = false },
        )
    }

    remoteDeleting?.let { target ->
        OverlayDialog(
            show = true,
            title = "删除远端备份",
            onDismissRequest = { remoteDeleting = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "确定从 WebDAV 删除「${target.name}」吗？本机数据不受影响。",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "取消",
                            onClick = { remoteDeleting = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "删除",
                            onClick = {
                                val cfg = webDavConfig ?: return@TextButton
                                remoteDeleting = null
                                scope.launch {
                                    runCatching { AppGraph.webDavSync.deleteBackup(cfg, target) }
                                        .onSuccess {
                                            remoteBackups = remoteBackups.filterNot { it.name == target.name }
                                            status = "已删除远端备份 ${target.name}"
                                        }
                                        .onFailure { err ->
                                            if (err is CancellationException) throw err
                                            remoteError = err.userMessage("删除失败")
                                        }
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

    pending?.let { document ->
        OverlayDialog(show = true, title = "确认还原备份", onDismissRequest = { if (!busy) pending = null }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            "来源：${document.source}。将还原 ${document.summaryLabel}。新版多账号备份按原账号分区回写（不串号）；旧版 Android 备份覆盖所含分区；鸿蒙备份仅替换已转换字段及所含集合。",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (document.converted.isNotEmpty()) {
                            Spacer(Modifier.height(Space.sm))
                            Text("可转换：" + document.converted.joinToString("、"), fontSize = FontSize.caption)
                        }
                        if (document.warnings.isNotEmpty()) {
                            Spacer(Modifier.height(Space.sm))
                            Text("未导入或注意事项：\n" + document.warnings.joinToString("\n"), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        }
                        if (pendingName.isNotBlank()) {
                            Spacer(Modifier.height(Space.xs))
                            Text(pendingName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "取消",
                            onClick = { pending = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "覆盖还原",
                            onClick = {
                                if (busy) return@TextButton
                                val restoring = document
                                pending = null
                                busy = true
                                busyLabel = "正在还原…"
                                scope.launch {
                                    try {
                                        status = "正在还原…"
                                        runCatching {
                                            AppGraph.mediaLibraryScan.stopAndJoin()
                                            withContext(Dispatchers.IO) {
                                                BackupStore.apply(context, restoring, account)
                                            }
                                            WebDavSyncConfigStore.recordRestoreSuccess()
                                        }.onSuccess {
                                            status = "已还原 ${restoring.summaryLabel}${if (restoring.warnings.isNotEmpty()) "（部分内容未导入，见预览）" else ""}；部分页面如仍显示旧状态，重新进入即可"
                                            error = ""
                                        }.onFailure {
                                            if (it is CancellationException) throw it
                                            error = it.userMessage("还原失败")
                                            status = ""
                                        }
                                    } finally {
                                        busy = false
                                        busyLabel = ""
                                    }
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
}

@Composable
internal fun BackupContent(
    config: WebDavSyncConfig? = null,
    meta: WebDavSyncMeta = WebDavSyncMeta(),
    cloud123LoggedIn: Boolean = false,
    busy: Boolean = false,
    busyLabel: String = "",
    status: String,
    error: String,
    onClose: () -> Unit,
    onUploadWebDav: () -> Unit = {},
    onOpenRemoteList: () -> Unit = {},
    onTestWebDav: () -> Unit = {},
    onOpenSyncOptions: () -> Unit = {},
    onOpenCloud123Link: () -> Unit = {},
    onOpenCustomWebDav: () -> Unit = {},
    onOpenMount: (() -> Unit)? = null,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    PageScaffold(
        title = "备份与还原",
        onBack = onClose,
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
    ) {
        PreferenceGroup("WebDAV 云同步") {
            val statusSummary = buildString {
                if (config == null) {
                    append("未配置 · 可一键联动 123 云盘自带 WebDAV 或自定义 NAS")
                } else {
                    append(if (config.cloud123FolderPath.isNotBlank()) "目录：${config.cloud123FolderPath}" else "远端目录：${config.remoteDir}")
                    if (config.autoBackup) append(" · 每 24 小时自动备份")
                    if (meta.lastSyncAt > 0L) {
                        append("\n上次同步：${formatShortDateTime(meta.lastSyncAt)}")
                        if (meta.lastSyncStatus.isNotBlank()) append("（${meta.lastSyncStatus}）")
                    }
                    if (meta.lastSyncError.isNotBlank()) append("\n最近异常：${meta.lastSyncError}")
                }
            }
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.CloudFill,
                title = config?.displayTitle ?: "WebDAV 未连接",
                value = if (config != null) "已配置" else "",
                summary = statusSummary,
                onClick = if (config != null) onOpenSyncOptions else onOpenCloud123Link,
            )
            if (config != null) {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Backup,
                    title = "立即上传到 WebDAV",
                    summary = "备份全网盘配置与所有已初始化账号分区",
                    onClick = onUploadWebDav,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Download,
                    title = "从 WebDAV 恢复",
                    summary = "浏览远端快照并选择版本覆盖还原",
                    onClick = onOpenRemoteList,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Link,
                    title = "测试连接",
                    onClick = onTestWebDav,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tune,
                    title = "同步设置",
                    value = if (config.autoBackup) "自动" else "手动",
                    summary = "保留最近 ${config.keepCount} 份快照、远端目录与解除绑定",
                    onClick = onOpenSyncOptions,
                )
            }
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Link,
                title = "联动 123 云盘 WebDAV",
                summary = if (cloud123LoggedIn) "一键复用或新建「云合备份」读写账号" else "请先登录 123 云盘后再使用一键联动",
                onClick = onOpenCloud123Link,
            )
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Tune,
                title = "自定义 WebDAV",
                summary = "飞牛 NAS、Alist、坚果云、群晖等",
                onClick = onOpenCustomWebDav,
            )
            if (onOpenMount != null) {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "管理 123 WebDAV 挂载",
                    summary = "查看或管理 123 官方 WebDAV 账号与目录权限",
                    onClick = onOpenMount,
                )
            }
        }
        PreferenceGroup("本地备份") {
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Backup,
                title = "导出备份到本地",
                summary = "生成多网盘多账号 JSON 备份文件",
                onClick = onExport,
            )
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Import,
                title = "从本地导入备份",
                summary = "兼容云合、原版 123 Android 与鸿蒙备份",
                onClick = onImport,
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
            Spacer(Modifier.height(Space.md))
            Text(
                "已覆盖：深浅色与视觉样式、底栏与存储主页布局、播放与字幕开关、资源站源及扩展片库收藏/历史、媒体整理规则与记录、重命名预设、收藏/标签/备注、媒体库、音乐/臻影/115 分组偏好，以及所有已初始化的网盘账号分区。不含登录凭证/Cookie、WebDAV 密码、AI/字幕 API Key、Emby 令牌、光鸭小号 TOKEN、传输任务与临时缓存。备份可能含个人备注和 TMDB Key，请妥善保管。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (busy && busyLabel.isNotBlank()) {
                Spacer(Modifier.height(Space.md))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                        size = 16.dp,
                    )
                    Text(busyLabel, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(Space.md))
                Text(status, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.primary)
            }
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(Space.md))
                Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Cloud123WebDavLinkSheet(
    currentAccountId: Long,
    onDismiss: () -> Unit,
    onSelectAccount: (WebdavList, WebdavAccount) -> Unit,
    onCreateDedicated: () -> Unit,
) {
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf("") }
    var overview by remember { mutableStateOf<WebdavList?>(null) }

    LaunchedEffect(Unit) {
        loading = true
        loadError = ""
        runCatching { Cloud123WebDavLinker.loadOverview() }
            .onSuccess {
                overview = it
                loading = false
            }
            .onFailure {
                if (it is CancellationException) throw it
                loadError = it.userMessage("加载 123 WebDAV 账号失败")
                loading = false
            }
    }

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text("联动 123 云盘 WebDAV", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xs))
        Text(
            "选择已有「读写」权限的 123 WebDAV 账号直接绑定，或一键创建专属「云合备份」目录与账号。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.sm))
        Button(
            onClick = onCreateDedicated,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("一键创建/复用「云合备份」并绑定", color = MiuixTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.height(Space.md))
        when {
            loading -> {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = Space.md),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, size = 18.dp)
                    Spacer(Modifier.width(Space.xs))
                    Text("正在读取 123 WebDAV 账号…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            loadError.isNotEmpty() -> {
                Text(loadError, color = MiuixTheme.colorScheme.error, fontSize = FontSize.sub)
            }
            else -> {
                val data = overview
                val accounts = data?.accounts.orEmpty()
                if (accounts.isEmpty()) {
                    Text(
                        "当前 123 账号暂无 WebDAV 授权，点击上方按钮即可自动创建。",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    Text("已有 WebDAV 账号", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(Space.xs))
                    accounts.forEach { acc ->
                        val writable = acc.permission == 1
                        val selected = acc.id == currentAccountId
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(
                                    if (selected) MiuixTheme.colorScheme.tertiaryContainer
                                    else MiuixTheme.colorScheme.secondaryContainer,
                                )
                                .clickable(enabled = writable && data != null) {
                                    data?.let { onSelectAccount(it, acc) }
                                }
                                .padding(Space.sm),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    acc.app,
                                    fontSize = FontSize.body,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                BadgeChip(if (writable) "读写" else "只读")
                                if (selected) {
                                    Spacer(Modifier.width(Space.xs))
                                    BadgeChip("已绑定")
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "目录：${acc.filePath}" + if (!writable) "（只读账号无法上传备份）" else "",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(Space.xs))
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomWebDavConfigSheet(
    initial: WebDavSyncConfig?,
    onDismiss: () -> Unit,
    onSaved: (WebDavSyncConfig) -> Unit,
) {
    var serverUrl by remember { mutableStateOf(initial?.serverUrl.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var reveal by remember { mutableStateOf(false) }
    var remoteDir by remember { mutableStateOf(initial?.remoteDir ?: WebDavSyncConfig.DEFAULT_REMOTE_DIR) }
    var autoBackup by remember { mutableStateOf(initial?.autoBackup ?: false) }
    var keepCount by remember { mutableIntStateOf(initial?.keepCount ?: WebDavSyncConfig.DEFAULT_KEEP_COUNT) }
    var formError by remember { mutableStateOf("") }

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text("自定义 WebDAV", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xs))
        Text(
            "密码通过 AndroidKeyStore 加密保存在本机，不会写入备份文件。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.sm))
        TextField(
            value = serverUrl,
            onValueChange = { serverUrl = it; formError = "" },
            label = "服务器地址（https://...）",
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        TextField(
            value = username,
            onValueChange = { username = it; formError = "" },
            label = "账号",
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        TextField(
            value = password,
            onValueChange = { password = it; formError = "" },
            label = "密码 / 应用密码",
            useLabelAsPlaceholder = true,
            singleLine = true,
            visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(
                    text = if (reveal) "隐藏" else "显示",
                    onClick = { reveal = !reveal },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        TextField(
            value = remoteDir,
            onValueChange = { remoteDir = it; formError = "" },
            label = "远端目录（默认 /云合备份）",
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        SwitchPreference(
            title = "启动时自动备份",
            summary = "每 24 小时最多在后台静默上传一次",
            checked = autoBackup,
            onCheckedChange = { autoBackup = it },
        )
        Text("保留快照份数", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(Space.xxs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            WebDavSyncConfig.KEEP_COUNT_OPTIONS.forEach { count ->
                val selected = keepCount == count
                Button(
                    onClick = { keepCount = count },
                    colors = ButtonDefaults.buttonColors(
                        color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                ) {
                    Text(
                        "$count 份",
                        fontSize = FontSize.caption,
                        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (formError.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(formError, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
        }
        Spacer(Modifier.height(Space.md))
        Button(
            onClick = {
                runCatching {
                    val cfg = WebDavSyncConfig(
                        mode = WebDavSyncMode.CUSTOM,
                        serverUrl = serverUrl,
                        username = username,
                        password = password,
                        remoteDir = remoteDir.ifBlank { WebDavSyncConfig.DEFAULT_REMOTE_DIR },
                        autoBackup = autoBackup,
                        keepCount = keepCount,
                    )
                    WebDavSyncConfigStore.save(cfg)
                    WebDavSyncConfigStore.load() ?: cfg
                }.onSuccess(onSaved)
                    .onFailure { formError = it.userMessage("保存失败") }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("保存并测试连接", color = MiuixTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.height(Space.sm))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebDavSyncOptionsSheet(
    config: WebDavSyncConfig,
    onDismiss: () -> Unit,
    onSave: (autoBackup: Boolean, keepCount: Int, remoteDir: String) -> Unit,
    onUnlink: () -> Unit,
) {
    var autoBackup by remember { mutableStateOf(config.autoBackup) }
    var keepCount by remember { mutableIntStateOf(config.keepCount) }
    var remoteDir by remember { mutableStateOf(config.remoteDir) }

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text("WebDAV 同步设置", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xs))
        Text(config.displayTitle, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(Space.sm))
        TextField(
            value = remoteDir,
            onValueChange = { remoteDir = it },
            label = "远端目录（/ 表示授权目录根部）",
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        SwitchPreference(
            title = "启动时自动备份",
            summary = "每 24 小时最多在后台静默上传一次",
            checked = autoBackup,
            onCheckedChange = { autoBackup = it },
        )
        Text("保留快照份数（仅自动清理 yunhe-backup-*.json）", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(Space.xxs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            WebDavSyncConfig.KEEP_COUNT_OPTIONS.forEach { count ->
                val selected = keepCount == count
                Button(
                    onClick = { keepCount = count },
                    colors = ButtonDefaults.buttonColors(
                        color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                ) {
                    Text(
                        "$count 份",
                        fontSize = FontSize.caption,
                        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.md))
        Button(
            onClick = { onSave(autoBackup, keepCount, remoteDir) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("保存设置", color = MiuixTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.height(Space.xs))
        TextButton(
            modifier = Modifier.fillMaxWidth(),
            text = "解除绑定 / 清除配置",
            onClick = onUnlink,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(Space.sm))
    }
}

@Composable
private fun RemoteBackupsSheet(
    remoteDir: String,
    items: List<RemoteBackupEntry>,
    loading: Boolean,
    error: String,
    onRefresh: () -> Unit,
    onSelect: (RemoteBackupEntry) -> Unit,
    onDelete: (RemoteBackupEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("远端备份快照", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text("目录：$remoteDir", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            IconButton(onClick = onRefresh, enabled = !loading) {
                Icon(MiuixSymbols.refresh, "刷新", tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(Space.sm))
        when {
            loading -> {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = Space.lg),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, size = 18.dp)
                    Spacer(Modifier.width(Space.xs))
                    Text("正在拉取远端备份列表…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            error.isNotEmpty() -> {
                Text(error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.sub)
            }
            items.isEmpty() -> {
                Text(
                    "远端目录暂无 .json 备份文件，可先点击「立即上传到 WebDAV」。",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(vertical = Space.md),
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    items.forEachIndexed { idx, entry ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable { onSelect(entry) }
                                .padding(horizontal = Space.xs, vertical = Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PreferenceIcon(MiuixIcons.Symbol.Backup)
                            Spacer(Modifier.width(Space.sm))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.name,
                                    fontSize = FontSize.body,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val metaLine = buildList {
                                    if (entry.sizeBytes > 0L) add(formatSize(entry.sizeBytes))
                                    if (entry.lastModifiedMs > 0L) add(formatShortDateTime(entry.lastModifiedMs))
                                }.joinToString(" · ")
                                if (metaLine.isNotEmpty()) {
                                    Text(metaLine, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                            }
                            IconButton(onClick = { onDelete(entry) }) {
                                Icon(MiuixSymbols.delete, "删除", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (idx < items.lastIndex) {
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
    }
}
