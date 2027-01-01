package com.cloud123.app.ui.settings

import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceIcon
import com.cloud123.app.ui.components.PublicDisclosureDialog
import com.cloud123.app.ui.components.PublicDisclosureDocument
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.AppData
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.BookCourseSchedule
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.PlaybackSpeed
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Tv
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.cloud123.app.data.MAX_POSTER_MB
import com.cloud123.app.data.POSTER_MB
import com.cloud123.app.data.PosterCache
import com.cloud123.app.data.posterLimitMb
import top.yukonga.miuix.kmp.basic.TextField
import com.cloud123.app.AppGraph
import com.cloud123.app.BuildConfig
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.DisplayRefreshController
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.core.HomeTab
import com.cloud123.app.core.ThemeMode
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.data.PublicDownloads
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.data.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenHomeNav: () -> Unit = {},
    onOpenPlayback: () -> Unit = {},
    onOpenOrganize: () -> Unit = {},
    onOpenEmby: () -> Unit = {},
    onOpenRenamePresets: () -> Unit = {},
    onOpenCloudDrives: () -> Unit = {},
    onOpenTokenManager: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val providerStatuses = rememberProviderStatuses()
    val activeProvider = providerStatuses.activeProvider
    val tokenProfileList by AppGraph.tokenProfiles.profiles.collectAsStateWithLifecycle()
    val presetCount = remember(activeProvider, providerStatuses.statuses) {
        RenamePresetStore.presets(context, AccountStorage.namespace).size
    }
    var clearing by remember { mutableStateOf(false) }
    var posterBytes by remember { mutableStateOf<Long?>(null) }
    var posterLimit by remember { mutableIntStateOf(PosterCache.limitMb) }
    var configuringPosters by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    val updateRepository = remember { UpdateRepository() }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<UpdateRepository.AppUpdate?>(null) }
    var updateSources by remember { mutableStateOf<List<UpdateRepository.MirrorSource>>(emptyList()) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf("") }
    var updateMirrorIndex by remember { mutableIntStateOf(0) }
    var updateDownloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val downloadProgress = remember { MutableStateFlow(DownloadProgress()) }
    val progress by downloadProgress.collectAsStateWithLifecycle()

    BackHandler { onClose() }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1600)
            toast = ""
        }
    }

    val checkForUpdate: () -> Unit = {
        if (!checkingUpdate && !updateDownloading) {
            checkingUpdate = true
            updateError = ""
            scope.launch {
                try {
                    val result = updateRepository.check(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                    updateSources = result.sources
                    val update = result.update
                    if (update == null) {
                        toast = "已是最新版本"
                    } else {
                        availableUpdate = update
                        updateMirrorIndex = 0
                        downloadProgress.value = DownloadProgress(total = update.sizeBytes)
                    }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    toast = error.message ?: "检查更新失败，请稍后重试"
                } finally {
                    checkingUpdate = false
                }
            }
        }
    }

    fun startDownload(mirrorOffset: Int) {
        val update = availableUpdate ?: return
        val previousJob = updateDownloadJob
        updateDownloading = true
        updateError = ""
        var job: kotlinx.coroutines.Job? = null
        job = scope.launch {
            try {
                // 等待前一次下载彻底取消并关闭 .part 文件后再续传，避免并发写入损坏断点。
                previousJob?.let {
                    it.cancel()
                    it.join()
                }
                AppGraph.updateCache.stage(resumeKey = update.asset) { destination, prepareForInstaller ->
                    val file = updateRepository.downloadWithStatus(
                        update = update,
                        sources = updateSources,
                        destination = destination,
                        startMirrorIndex = mirrorOffset,
                        allowResume = true,
                    ) { status ->
                        if (updateDownloadJob === job) {
                            downloadProgress.value = DownloadProgress(
                                downloaded = status.downloadedBytes,
                                total = status.totalBytes,
                                mirrorName = status.mirrorName,
                                bytesPerSecond = status.bytesPerSecond,
                            )
                        }
                    }
                    // 更新包也保存到 Download/123云盘，再从那里拉起安装；保存失败直接报错重试，不回退缓存。
                    val uri = withContext(Dispatchers.IO) {
                        PublicDownloads.export(context, file, update.asset)
                    }
                    // 给了所有文件权限时 export 返回 file://，直接塞进 Intent 会 FileUriExposedException；
                    // 必须经 FileProvider 转 content:// 再授权给安装器，转换失败回退缓存里的更新包。
                    val installUri = if (uri.scheme == "file") {
                        runCatching {
                            androidx.core.content.FileProvider.getUriForFile(
                                context,
                                context.packageName + ".fileprovider",
                                File(uri.path.orEmpty()),
                            )
                        }.getOrElse {
                            val fallback = prepareForInstaller()
                            androidx.core.content.FileProvider.getUriForFile(
                                context,
                                context.packageName + ".fileprovider",
                                fallback,
                            )
                        }
                    } else {
                        uri
                    }
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                        setDataAndType(installUri, "application/vnd.android.package-archive")
                        clipData = android.content.ClipData.newRawUri("APK", installUri)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = android.content.Intent.createChooser(intent, "选择用什么应用打开 APK").apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
                availableUpdate = null
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                updateError = error.message ?: "下载或校验失败，请重试"
            } finally {
                if (updateDownloadJob === job) {
                    updateDownloading = false
                    updateDownloadJob = null
                }
            }
        }
        updateDownloadJob = job
    }

    val downloadUpdate: () -> Unit = {
        if (!updateDownloading) startDownload(updateMirrorIndex)
    }

    val cancelUpdateDownload: () -> Unit = {
        val running = updateDownloadJob
        updateDownloadJob = null
        running?.cancel()
        updateDownloading = false
        downloadProgress.value = downloadProgress.value.copy(bytesPerSecond = 0L)
        toast = "已暂停下载，下次可断点续传"
    }

    val switchUpdateMirror: () -> Unit = {
        val orderedNames = (updateSources.map { it.displayName } + UpdateRepository.MIRRORS.map { it.name }).distinct()
        val activeName = downloadProgress.value.mirrorName
        val currentIdx = if (activeName.isNotBlank()) orderedNames.indexOf(activeName) else -1
        val next = if (currentIdx >= 0) currentIdx + 1 else updateMirrorIndex + 1
        updateMirrorIndex = next
        startDownload(next)
    }

    LaunchedEffect(Unit) {
        val initial = withContext(Dispatchers.IO) { runCatching { PosterCache.size() }.getOrNull() }
        if (posterBytes == null && !clearing) posterBytes = initial
    }

    fun manageCache(newLimit: Int? = null, allImages: Boolean = false) {
        if (clearing) return
        clearing = true
        scope.launch {
            try {
                posterBytes = withContext(Dispatchers.IO) {
                    if (newLimit != null) PosterCache.resize(newLimit) else PosterCache.clear()
                    if (allImages) {
                        context.imageLoader.memoryCache?.clear()
                        context.imageLoader.diskCache?.clear()
                    }
                    PosterCache.size()
                }
                posterLimit = PosterCache.limitMb
                toast = when {
                    newLimit != null -> "海报缓存上限已更新"
                    allImages -> "图片缓存已清理"
                    else -> "海报缓存已清空"
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                toast = "缓存操作未完成，请重试"
            } finally {
                clearing = false
            }
        }
    }
    if (configuringPosters) {
        var input by remember { mutableStateOf(posterLimit.toString()) }
        val mb = posterLimitMb(input)
        OverlayDialog(show = true, title = "全局海报缓存上限", onDismissRequest = { configuringPosters = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text("媒体库、光影阁和媒体整理共用这部分磁盘空间。超过上限时优先清理最久未使用的海报和横幅。")
                TextField(
                    value = input,
                    onValueChange = { value -> if (value.length <= 5 && value.all { it in '0'..'9' }) input = value },
                    label = "容量（MB）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(
                    "可设置 1 至 $MAX_POSTER_MB MB",
                    fontSize = FontSize.sub,
                    color = if (mb == null) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextButton(
                    "保存",
                    enabled = mb != null && !clearing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        if (mb != null) {
                            configuringPosters = false
                            manageCache(newLimit = mb)
                        }
                    },
                )
                TextButton("取消", onClick = { configuringPosters = false }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    val embyRevision = EmbyCredentialStore.revision
    val embyStatus = remember(embyRevision) {
        val cfg = EmbyCredentialStore.loadConfig()
        val meta = EmbyCredentialStore.loadSyncMeta()
        when {
            cfg == null -> "未配置"
            meta.totalCount > 0 -> "${cfg.serverName.ifBlank { "已连接" }} · ${meta.totalCount} 部"
            else -> cfg.serverName.ifBlank { "已连接" }
        }
    }
    SettingsContent(
        clearing = clearing,
        toast = toast,
        onShowToast = { toast = it },
        presetCount = presetCount,
        tokenProfileCount = tokenProfileList.size,
        embyStatus = embyStatus,
        cloudDriveSummaryValue = "已登录 ${providerStatuses.loggedInCount}/${CloudProvider.entries.size}",
        onClose = onClose,
        onOpenTheme = onOpenTheme,
        onOpenHomeNav = onOpenHomeNav,
        onOpenPlayback = onOpenPlayback,
        onOpenOrganize = onOpenOrganize,
        onOpenEmby = onOpenEmby,
        onOpenRenamePresets = onOpenRenamePresets,
        onOpenCloudDrives = onOpenCloudDrives,
        onOpenTokenManager = onOpenTokenManager,
        onOpenBackup = onOpenBackup,
        onOpenAbout = onOpenAbout,
        posterLimit = posterLimit,
        posterBytes = posterBytes,
        configurePosters = { if (!clearing) configuringPosters = true },
        clearPosters = { manageCache() },
        clearCache = { manageCache(allImages = true) },
        checkingUpdate = checkingUpdate,
        onCheckUpdate = checkForUpdate,
    )
    availableUpdate?.let { update ->
        UpdateDialog(
            update = update,
            fastestMirror = updateSources.firstOrNull()?.displayName.orEmpty(),
            currentMirror = progress.mirrorName,
            downloading = updateDownloading,
            downloadedBytes = progress.downloaded,
            totalBytes = progress.total,
            speedBytesPerSecond = progress.bytesPerSecond,
            error = updateError,
            onDismiss = { if (!updateDownloading) availableUpdate = null },
            onCancel = cancelUpdateDownload,
            onSwitchMirror = switchUpdateMirror,
            onDownload = downloadUpdate,
        )
    }
}

private data class DownloadProgress(
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val mirrorName: String = "",
    val bytesPerSecond: Long = 0L,
)

@Composable
private fun ClearingProgress() {
    CircularProgressIndicator(
        modifier = Modifier.size(18.dp),
        strokeWidth = 2.dp,
        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
        size = 18.dp,
    )
}

@Composable
internal fun SettingsContent(
    clearing: Boolean,
    toast: String,
    onShowToast: (String) -> Unit = {},
    presetCount: Int = 0,
    tokenProfileCount: Int = 0,
    embyStatus: String = "未配置",
    cloudDriveSummaryValue: String = "",
    onClose: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenHomeNav: () -> Unit = {},
    onOpenPlayback: () -> Unit = {},
    onOpenOrganize: () -> Unit = {},
    onOpenEmby: () -> Unit = {},
    onOpenRenamePresets: () -> Unit = {},
    onOpenCloudDrives: () -> Unit = {},
    onOpenTokenManager: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit = {},
    posterLimit: Int = PosterCache.limitMb,
    posterBytes: Long? = null,
    configurePosters: () -> Unit = {},
    clearPosters: () -> Unit = {},
    clearCache: () -> Unit,
    checkingUpdate: Boolean = false,
    onCheckUpdate: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "设置",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            PreferenceGroup("通用设置") {
                val context = LocalContext.current
                val navRevision = DisplayPrefs.homeNavRevision
                val highRefreshRevision = DisplayPrefs.highRefreshRevision
                val visibleTabs = remember(navRevision) { DisplayPrefs.visibleTabs(context) }
                val forceHighRefresh = remember(highRefreshRevision) { DisplayPrefs.forceHighRefreshRate(context) }
                val maxRefreshHz = remember(context) {
                    DisplayRefreshController.maxSupportedRefreshHz(context)
                }
                val refreshHint = if (maxRefreshHz > 60.5f) {
                    val hz = maxRefreshHz.roundToInt()
                    if (forceHighRefresh) "已请求锁定最高 ${hz}Hz 刷新率，减少列表与动画掉帧"
                    else "由系统自适应；开启后将请求锁定最高 ${hz}Hz 刷新率"
                } else {
                    val currentLabel = if (maxRefreshHz > 0f) "当前屏幕最高 ${maxRefreshHz.roundToInt()}Hz；" else ""
                    "${currentLabel}在支持高刷的设备上开启后可锁定最高刷新率"
                }
                ArrowPreference(
                    startAction = {
                        Icon(MiuixSymbols.themePalette, null, Modifier.size(Control.iconLg), tint = MiuixTheme.colorScheme.onBackground)
                    },
                    title = "主题设置",
                    summary = "深浅色、缩放、取色与导航栏样式",
                    onClick = onOpenTheme,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tune,
                    title = "底栏显示",
                    value = "${visibleTabs.size}/${HomeTab.dockTabs.size}",
                    summary = visibleTabs.joinToString(" · ") { it.label },
                    onClick = onOpenHomeNav,
                )
                SwitchPreference(
                    title = "强制高刷",
                    summary = refreshHint,
                    checked = forceHighRefresh,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.PlaybackSpeed) },
                    onCheckedChange = { enabled ->
                        DisplayPrefs.setForceHighRefreshRate(context, enabled)
                        DisplayRefreshController.apply(DisplayRefreshController.findActivity(context), enabled)
                        val msg = if (enabled) {
                            if (maxRefreshHz > 60.5f) "已开启强制高刷（${maxRefreshHz.roundToInt()}Hz）" else "已开启强制高刷"
                        } else {
                            "已恢复系统自适应刷新率"
                        }
                        onShowToast(msg)
                    },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Play,
                    title = "播放设置",
                    summary = "硬解、倍速、缓存、音轨字幕与跳过片头片尾",
                    onClick = onOpenPlayback,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Ai,
                    title = "整理与命名规则",
                    summary = "TMDB Key、命名模板、识别词与分类跨网盘共用",
                    onClick = onOpenOrganize,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tv,
                    title = "Emby 媒体库",
                    value = embyStatus,
                    summary = "连接 Emby 片库，在资源库转存时自动查重与对比版本",
                    onClick = onOpenEmby,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Edit,
                    title = "重命名常用组合",
                    value = if (presetCount > 0) "$presetCount 组" else "默认",
                    summary = "批量重命名预设在各网盘间共用",
                    onClick = onOpenRenamePresets,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Backup,
                    title = "备份与还原",
                    summary = "本地导出/导入、WebDAV 同步与 123 联动",
                    onClick = onOpenBackup,
                )
            }
            PreferenceGroup("图片缓存") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.GridView,
                    title = "全局海报缓存上限",
                    value = "$posterLimit MB",
                    summary = "媒体库、光影阁与媒体整理共用磁盘海报缓存",
                    onClick = configurePosters,
                )
                BasicComponent(
                    title = "清空海报缓存",
                    enabled = !clearing,
                    onClick = clearPosters,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Clear) },
                    endActions = {
                        if (clearing) ClearingProgress()
                        else Text(
                            posterBytes?.let {
                                when {
                                    it == 0L -> "0 MB"
                                    it < POSTER_MB / 10 -> "< 0.1 MB"
                                    else -> String.format(java.util.Locale.getDefault(), "%.1f MB", it.toDouble() / POSTER_MB)
                                }
                            } ?: "—",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    },
                )
                BasicComponent(
                    title = "清理全部图片缓存",
                    enabled = !clearing,
                    onClick = clearCache,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Clear) },
                )
            }
            PreferenceGroup("云盘与凭证") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Lock,
                    title = "登录凭证管理",
                    value = if (tokenProfileCount > 0) "${tokenProfileCount} 组存档" else "查看 / 导入",
                    summary = "各网盘 Access / Refresh Token 与 Cookie 查看、导入与切换",
                    onClick = onOpenTokenManager,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "云盘设置",
                    value = cloudDriveSummaryValue,
                    summary = "123、光鸭、115、百度、PikPak、夸克",
                    onClick = onOpenCloudDrives,
                )
            }
            PreferenceGroup("关于") {
                BasicComponent(
                    title = "检查更新",
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdate,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Download) },
                    endActions = {
                        if (checkingUpdate) ClearingProgress()
                        else Text("v${BuildConfig.VERSION_NAME}", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Info,
                    title = "关于云合",
                    onClick = onOpenAbout,
                )
            }
            Text(
                text = "云合 v${BuildConfig.VERSION_NAME} · 第三方聚合客户端，与各官方无关联",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.md),
            )
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}

private data class ProviderStatuses(
    val activeProvider: CloudProvider,
    val statuses: Map<CloudProvider, String>,
    val loggedInCount: Int,
)

@Composable
private fun rememberProviderStatuses(): ProviderStatuses {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val authPan115 by AppGraph.pan115Auth.state.collectAsStateWithLifecycle()
    val authBaidu by AppGraph.baiduAuth.state.collectAsStateWithLifecycle()
    val authPikPak by AppGraph.pikpakAuth.state.collectAsStateWithLifecycle()
    val authQuark by AppGraph.quarkAuth.state.collectAsStateWithLifecycle()
    val loggedInMap = mapOf(
        CloudProvider.CLOUD123 to (auth123 is AuthState.LoggedIn),
        CloudProvider.GUANGYA to (authGuangya is AuthState.LoggedIn),
        CloudProvider.PAN115 to (authPan115 is AuthState.LoggedIn),
        CloudProvider.BAIDU to (authBaidu is AuthState.LoggedIn),
        CloudProvider.PIKPAK to (authPikPak is AuthState.LoggedIn),
        CloudProvider.QUARK to (authQuark is AuthState.LoggedIn),
    )
    val statuses = CloudProvider.entries.associateWith { target ->
        val loggedIn = loggedInMap[target] == true
        when {
            target == activeProvider && loggedIn -> "当前使用"
            loggedIn -> "已登录"
            else -> "未登录"
        }
    }
    return ProviderStatuses(
        activeProvider = activeProvider,
        statuses = statuses,
        loggedInCount = loggedInMap.values.count { it },
    )
}

@Composable
fun CloudDriveSettingsScreen(
    onClose: () -> Unit,
    onOpenProvider: (CloudProvider) -> Unit,
) {
    BackHandler { onClose() }
    val providerStatuses = rememberProviderStatuses()
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "云盘设置",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            PreferenceGroup("各云盘") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "123云盘设置",
                    value = providerStatuses.statuses[CloudProvider.CLOUD123].orEmpty(),
                    summary = "账号安全、保险箱入口、上传冲突策略、媒体库目录与挂载",
                    onClick = { onOpenProvider(CloudProvider.CLOUD123) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "光鸭云盘设置",
                    value = providerStatuses.statuses[CloudProvider.GUANGYA].orEmpty(),
                    summary = "登录管理、TOKEN管理、多号秒传、GCID 秒传开关与媒体库目录",
                    onClick = { onOpenProvider(CloudProvider.GUANGYA) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "115网盘设置",
                    value = providerStatuses.statuses[CloudProvider.PAN115].orEmpty(),
                    summary = "扫码/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.PAN115) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "百度网盘设置",
                    value = providerStatuses.statuses[CloudProvider.BAIDU].orEmpty(),
                    summary = "扫码/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.BAIDU) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "PikPak 设置",
                    value = providerStatuses.statuses[CloudProvider.PIKPAK].orEmpty(),
                    summary = "密码/浏览器授权/Token 登录、离线秒离、上传与媒体库目录",
                    onClick = { onOpenProvider(CloudProvider.PIKPAK) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "夸克网盘设置",
                    value = providerStatuses.statuses[CloudProvider.QUARK].orEmpty(),
                    summary = "扫码/网页/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.QUARK) },
                )
            }
        }
    }
}

@Composable
fun AboutScreen(
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    var disclosure by remember { mutableStateOf<PublicDisclosureDocument?>(null) }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        PageScaffold(
            title = "关于云合",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.cloudFill,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = "云合",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · 多网盘聚合客户端",
                    fontSize = FontSize.sub,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            PreferenceGroup("信息与协议") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "已支持网盘",
                    value = "${CloudProvider.entries.size} 个",
                    summary = "123 / 光鸭 / 115 / 百度 / PikPak / 夸克",
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Link,
                    title = "GitHub 仓库",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/20172280m/yunhe-android"),
                                ),
                            )
                        }
                    },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Security2,
                    title = "隐私说明",
                    onClick = { disclosure = PublicDisclosureDocument.PRIVACY },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.BookCourseSchedule,
                    title = "第三方许可",
                    onClick = { disclosure = PublicDisclosureDocument.LICENSES },
                )
            }
            Text(
                text = "第三方多网盘聚合客户端，与各网盘官方无关联。",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.md),
            )
        }
        disclosure?.let { document ->
            PublicDisclosureDialog(document) { disclosure = null }
        }
    }
}
