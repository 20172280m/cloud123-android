package com.cloud123.app.ui.backup

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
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
import androidx.compose.ui.platform.LocalContext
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
import com.cloud123.app.data.BackupPart
import com.cloud123.app.data.select
import com.cloud123.app.data.counts
import top.yukonga.miuix.kmp.basic.Checkbox
import androidx.compose.ui.state.ToggleableState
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
import com.cloud123.app.ui.queryDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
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

    var scopeDialog by remember { mutableStateOf(false) }
    var parts by remember { mutableStateOf(BackupPart.load(context)) }
    val scopeLabel = if (parts == BackupPart.all) "全部项目" else "已选 "+parts.size+" 类"
    var showCloudSyncPage by remember { mutableStateOf(false) }
    var showSetupChoiceSheet by remember { mutableStateOf(false) }
    var showCloud123Sheet by remember { mutableStateOf(false) }
    var showCustomSheet by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showRemoteSheet by remember { mutableStateOf(false) }
    var confirmCreate123 by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    var remoteDeleting by remember { mutableStateOf<RemoteBackupEntry?>(null) }

    BackHandler(enabled = showCloudSyncPage) {
        if (!busy) showCloudSyncPage = false
    }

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
                    status = "已导出所选备份文件"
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
                    withContext(Dispatchers.IO) {
                        BackupStore.parse(text) to queryDisplayName(context, uri).ifBlank { "本地备份" }
                    }
                }.onSuccess { (document, name) ->
                    pending = document
                    pendingName = name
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

    AnimatedContent(
        targetState = showCloudSyncPage,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = {
            val entering = targetState
            (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { width ->
                    val offset = (width * 0.14f).roundToInt()
                    if (entering) offset else -offset
                })
                .togetherWith(
                    fadeOut(tween(150, easing = FastOutSlowInEasing)) +
                        slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { width ->
                            val offset = (width * 0.10f).roundToInt()
                            if (entering) -offset else offset
                        },
                )
                .using(SizeTransform(clip = false))
        },
        label = "backupCloudSyncTransition",
    ) { inCloudSync ->
        if (inCloudSync) {
            CloudSyncContent(
                config = webDavConfig,
                meta = webDavMeta,
                cloud123LoggedIn = cloud123LoggedIn,
                busy = busy,
                busyLabel = busyLabel,
                status = status,
                error = error,
                onBack = { if (!busy) showCloudSyncPage = false },
                onRefresh = {
                    if (webDavConfig != null) testWebDav(webDavConfig)
                    else showSetupChoiceSheet = true
                },
                onConfigure = {
                    error = ""
                    showSetupChoiceSheet = true
                },
                onUpload = {
                    val cfg = webDavConfig
                    if (cfg != null) uploadToWebDav(cfg)
                    else showSetupChoiceSheet = true
                },
                onRestore = {
                    val cfg = webDavConfig
                    if (cfg != null) {
                        showRemoteSheet = true
                        loadRemoteList(cfg)
                    } else {
                        showSetupChoiceSheet = true
                    }
                },
                onToggleAutoBackup = { enabled ->
                    webDavConfig?.let {
                        WebDavSyncConfigStore.updateSyncOptions(enabled, it.keepCount, it.remoteDir)
                        status = if (enabled) "已开启启动时自动备份" else "已关闭自动备份"
                        error = ""
                    }
                },
                scopeLabel = scopeLabel,
                onScope = { if (!busy) scopeDialog = true },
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
            )
        } else {
            BackupContent(
                config = webDavConfig,
                meta = webDavMeta,
                busy = busy,
                busyLabel = busyLabel,
                status = status,
                error = error,
                onClose = { if (!busy) onClose() },
                scopeLabel = scopeLabel,
                onScope = { if (!busy) scopeDialog = true },
                onOpenCloudSync = {
                    error = ""
                    showCloudSyncPage = true
                },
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
        }
    }

    if (showSetupChoiceSheet) {
        WebDavSetupChoiceSheet(
            config = webDavConfig,
            cloud123LoggedIn = cloud123LoggedIn,
            onDismiss = { showSetupChoiceSheet = false },
            onSelectCloud123 = {
                showSetupChoiceSheet = false
                if (!cloud123LoggedIn) {
                    error = "请先登录 123 云盘后再联动其自带 WebDAV"
                } else {
                    error = ""
                    showCloud123Sheet = true
                }
            },
            onSelectCustom = {
                showSetupChoiceSheet = false
                error = ""
                showCustomSheet = true
            },
            onUnlink = if (webDavConfig != null) {
                {
                    showSetupChoiceSheet = false
                    confirmUnlink = true
                }
            } else null,
        )
    }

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

    if (scopeDialog) {
        var checked by remember { mutableStateOf(parts) }
        var counts by remember { mutableStateOf<Map<BackupPart, Int>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(account) {
            runCatching { withContext(Dispatchers.IO) { BackupStore.preview(context, account) } }
                .onSuccess { counts = it }.onFailure { failed = true }
        }
        OverlayDialog(show = true, title = "备份范围", onDismissRequest = { scopeDialog = false }) {
            Column(Modifier.fillMaxWidth()) {
                Text("本地导出、WebDAV 上传和自动备份共用此设置。", fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (failed) Text("部分数据暂时无法统计，仍可调整备份范围。", fontSize = FontSize.caption)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    BackupChecks(BackupPart.all, checked, counts) { checked = it }
                }
                Row(Modifier.padding(top = Space.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { scopeDialog = false })
                    TextButton(text = "保存", modifier = Modifier.weight(1f), enabled = checked.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColorsPrimary(), onClick = {
                            BackupPart.save(context, checked)
                            parts = checked
                            scopeDialog = false
                        })
                }
            }
        }
    }
    pending?.let { document ->
        val counts = remember(document) { document.counts() }
        var checked by remember(document) { mutableStateOf(counts.keys.toSet()) }
        OverlayDialog(show = true, title = "选择还原内容", onDismissRequest = { if (!busy) pending = null }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            document.source + " · 只覆盖勾选的项目。账号数据按原账号恢复，插件保留本机较新版本。",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        BackupChecks(counts.keys, checked, counts) { checked = it }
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
                            text = "还原所选",
                            enabled = checked.isNotEmpty(),
                            onClick = {
                                if (busy) return@TextButton
                                val restoring = document.select(checked)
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
                                            val restored = checked.joinToString("、") { it.title }
                                            status = "已还原" + restored + if (restoring.sections.any { it.name == "pan115_pending_groups" })
                                                "。旧群组请在 115 老乡页确认归属。" else "。"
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
    busy: Boolean = false,
    busyLabel: String = "",
    status: String,
    error: String,
    onClose: () -> Unit,
    scopeLabel: String = "全部项目",
    onScope: () -> Unit = {},
    onOpenCloudSync: () -> Unit = {},
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    PageScaffold(
        title = "备份与还原",
        onBack = onClose,
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
    ) {
        PreferenceGroup("备份管理") {
            BackupScopeEntry(scopeLabel, onScope)
            val syncSummary = when {
                config == null -> "支持直接联动 123 云盘或自定义添加"
                meta.lastSyncAt > 0L -> "${config.displayTitle} · 上次同步 ${formatShortDateTime(meta.lastSyncAt)}"
                else -> config.displayTitle
            }
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.CloudFill,
                title = "云同步",
                value = if (config != null) "已连接" else "未配置",
                summary = syncSummary,
                onClick = onOpenCloudSync,
            )
        }
        PreferenceGroup("本地备份") {
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Backup,
                title = "导出备份到本地",
                summary = "按所选范围导出多账号 JSON 文件",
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
                "导入时可再次选择还原内容。备份可能包含群发记录、个人备注和 TMDB Key，请妥善保管。网盘登录凭证、WebDAV 密码、传输任务和临时缓存留在本机。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            SyncFeedbackSection(busy = busy, busyLabel = busyLabel, status = status, error = error)
        }
    }
}

@Composable
private fun CloudSyncContent(
    config: WebDavSyncConfig?,
    meta: WebDavSyncMeta,
    cloud123LoggedIn: Boolean,
    busy: Boolean,
    busyLabel: String,
    status: String,
    error: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onConfigure: () -> Unit,
    onUpload: () -> Unit,
    onRestore: () -> Unit,
    onToggleAutoBackup: (Boolean) -> Unit,
    scopeLabel: String,
    onScope: () -> Unit,
    onOpenSyncOptions: () -> Unit,
    onOpenCloud123Link: () -> Unit,
    onOpenCustomWebDav: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    PageScaffold(
        title = "云同步",
        onBack = onBack,
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        actions = {
            IconButton(
                onClick = onRefresh,
                enabled = !busy,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainer),
            ) {
                Icon(
                    imageVector = MiuixSymbols.refresh,
                    contentDescription = if (config != null) "测试连接" else "配置云同步",
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md),
        ) {
            Spacer(Modifier.height(Space.xs))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                cornerRadius = 22.dp,
                insideMargin = PaddingValues(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.cloudFill,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (config != null) {
                                config.username.ifBlank { config.displayTitle }
                            } else {
                                "未配置 WebDAV"
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (config != null) {
                                config.serverUrl.ifBlank { config.remoteDir }
                            } else {
                                "支持直接联动 123 云盘或自定义添加"
                            },
                            fontSize = 13.sp,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.secondaryContainer)
                            .clickable(enabled = !busy, onClick = onConfigure)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "配置",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(if (busy) colors.primary.copy(alpha = 0.5f) else colors.primary)
                            .clickable(enabled = !busy, onClick = onUpload),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.uploadCloud,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "上传到云端",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onPrimary,
                            maxLines = 1,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(colors.secondaryContainer)
                            .clickable(enabled = !busy, onClick = onRestore),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.download,
                            contentDescription = null,
                            tint = if (busy) colors.onSurfaceVariantSummary else colors.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "从云端恢复",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (busy) colors.onSurfaceVariantSummary else colors.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (busy || status.isNotEmpty() || error.isNotEmpty() || meta.lastSyncAt > 0L || meta.lastSyncError.isNotBlank()) {
                Spacer(Modifier.height(Space.sm))
                if (meta.lastSyncAt > 0L && status.isEmpty() && error.isEmpty() && !busy) {
                    Text(
                        text = buildString {
                            append("上次同步：${formatShortDateTime(meta.lastSyncAt)}")
                            if (meta.lastSyncStatus.isNotBlank()) append("（${meta.lastSyncStatus}）")
                        },
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                if (meta.lastSyncError.isNotBlank() && error.isEmpty() && !busy) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "最近异常：${meta.lastSyncError}",
                        fontSize = FontSize.caption,
                        color = colors.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                SyncFeedbackSection(busy = busy, busyLabel = busyLabel, status = status, error = error)
            }
        }

        Spacer(Modifier.height(Space.sm))

        if (config != null) {
            PreferenceGroup("同步选项") {
                BackupScopeEntry(scopeLabel, onScope)
                SwitchPreference(
                    title = "启动时自动备份",
                    summary = "每 24 小时最多在后台静默上传一次",
                    checked = config.autoBackup,
                    onCheckedChange = onToggleAutoBackup,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tune,
                    title = "目录与快照策略",
                    value = "保留 ${config.keepCount} 份",
                    summary = config.cloud123FolderPath.ifBlank { config.remoteDir },
                    onClick = onOpenSyncOptions,
                )
            }
        } else {
            PreferenceGroup("添加方式") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Link,
                    title = "直接联动 123 云盘",
                    summary = if (cloud123LoggedIn) "一键复用或新建「云合备份」读写账号" else "请先登录 123 云盘后再使用一键联动",
                    onClick = onOpenCloud123Link,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tune,
                    title = "自定义添加 WebDAV",
                    summary = "飞牛 NAS、Alist、坚果云、群晖等",
                    onClick = onOpenCustomWebDav,
                )
            }
        }
    }
}

@Composable
private fun SyncFeedbackSection(
    busy: Boolean,
    busyLabel: String,
    status: String,
    error: String,
) {
    if (busy && busyLabel.isNotBlank()) {
        Spacer(Modifier.height(Space.sm))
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
        Spacer(Modifier.height(Space.sm))
        Text(status, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.primary)
    }
    if (error.isNotEmpty()) {
        Spacer(Modifier.height(Space.sm))
        Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
    }
}

@Composable
private fun WebDavSetupChoiceSheet(
    config: WebDavSyncConfig?,
    cloud123LoggedIn: Boolean,
    onDismiss: () -> Unit,
    onSelectCloud123: () -> Unit,
    onSelectCustom: () -> Unit,
    onUnlink: (() -> Unit)?,
) {
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text("配置云同步", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xs))
        Text(
            "选择直接使用 123 云盘自带 WebDAV，或自定义添加其他 WebDAV 服务。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.sm))
        PreferenceEntry(
            symbol = MiuixIcons.Symbol.Link,
            title = "直接联动 123 云盘",
            value = if (config?.mode == WebDavSyncMode.CLOUD123) "使用中" else "",
            summary = if (cloud123LoggedIn) "一键复用或新建「云合备份」读写账号" else "请先登录 123 云盘",
            onClick = onSelectCloud123,
        )
        PreferenceEntry(
            symbol = MiuixIcons.Symbol.Tune,
            title = "自定义 WebDAV",
            value = if (config?.mode == WebDavSyncMode.CUSTOM) "使用中" else "",
            summary = "飞牛 NAS、Alist、坚果云、群晖等",
            onClick = onSelectCustom,
        )
        if (onUnlink != null) {
            Spacer(Modifier.height(Space.xs))
            TextButton(
                modifier = Modifier.fillMaxWidth(),
                text = "解除当前绑定",
                onClick = onUnlink,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(Space.sm))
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

@Composable
private fun BackupScopeEntry(label: String, open: () -> Unit) {
    PreferenceEntry(symbol = MiuixIcons.Symbol.Tune, title = "备份范围", value = label,
        summary = "管理插件、资源库、115 群组等数据", onClick = open)
}

@Composable
private fun BackupChecks(available: Set<BackupPart>, checked: Set<BackupPart>, counts: Map<BackupPart, Int>?,
                         change: (Set<BackupPart>) -> Unit) {
    val c = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("已选 " + checked.size + " / " + available.size + " 类", Modifier.weight(1f), fontSize = FontSize.caption, color = c.onSurfaceVariantSummary)
        val all = checked.size == available.size
        Text(if (all) "取消全选" else "全选", color = c.primary, fontSize = FontSize.sub,
            modifier = Modifier.clickable { change(if (all) emptySet() else available) }.padding(vertical = 10.dp))
    }
    available.forEach { part ->
        val active = part in checked
        val toggle = { change(if (active) checked - part else checked + part) }
        Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Checkbox(state = ToggleableState(active), onClick = toggle)
            Column(Modifier.weight(1f)) {
                Text(part.title, fontSize = FontSize.callout, fontWeight = FontWeight.Medium)
                Text(part.hint, fontSize = FontSize.caption, color = c.onSurfaceVariantSummary)
            }
            val unit = when (part) {
                BackupPart.GROUPS -> " 个"
                BackupPart.LISTS -> " 份"
                BackupPart.PLUGINS -> " 个"
                BackupPart.SHELF -> " 条"
                else -> " 项"
            }
            Text(if (counts == null) "…" else (counts[part] ?: 0).toString() + unit,
                fontSize = FontSize.caption, color = c.onSurfaceVariantSummary)
        }
    }
}
