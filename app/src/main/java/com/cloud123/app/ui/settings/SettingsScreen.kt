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
import top.yukonga.miuix.kmp.icon.symbol.IdCard
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.PlaybackSpeed
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Rocket
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.Theme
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
    onOpenProvider: (CloudProvider) -> Unit = {},
    onOpenTokenManager: () -> Unit = {},
    onOpenGuangyaMultiTransfer: () -> Unit = {},
    onOpenBackup: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val authPan115 by AppGraph.pan115Auth.state.collectAsStateWithLifecycle()
    val authBaidu by AppGraph.baiduAuth.state.collectAsStateWithLifecycle()
    val authPikPak by AppGraph.pikpakAuth.state.collectAsStateWithLifecycle()
    val authQuark by AppGraph.quarkAuth.state.collectAsStateWithLifecycle()
    val tokenProfileList by AppGraph.tokenProfiles.profiles.collectAsStateWithLifecycle()
    val presetCount = remember(activeProvider, auth123, authGuangya, authPan115, authBaidu, authPikPak, authQuark) {
        RenamePresetStore.presets(context, AccountStorage.namespace).size
    }
    var clearing by remember { mutableStateOf(false) }
    var posterBytes by remember { mutableStateOf<Long?>(null) }
    var posterLimit by remember { mutableIntStateOf(PosterCache.limitMb) }
    var configuringPosters by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var disclosure by remember { mutableStateOf<PublicDisclosureDocument?>(null) }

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
    val providerStatus: (CloudProvider) -> String = { target ->
        val loggedIn = when (target) {
            CloudProvider.CLOUD123 -> auth123 is AuthState.LoggedIn
            CloudProvider.GUANGYA -> authGuangya is AuthState.LoggedIn
            CloudProvider.PAN115 -> authPan115 is AuthState.LoggedIn
            CloudProvider.BAIDU -> authBaidu is AuthState.LoggedIn
            CloudProvider.PIKPAK -> authPikPak is AuthState.LoggedIn
            CloudProvider.QUARK -> authQuark is AuthState.LoggedIn
        }
        when {
            target == activeProvider && loggedIn -> "当前使用"
            loggedIn -> "已登录"
            else -> "未登录"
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
        cloud123Status = providerStatus(CloudProvider.CLOUD123),
        guangyaStatus = providerStatus(CloudProvider.GUANGYA),
        pan115Status = providerStatus(CloudProvider.PAN115),
        baiduStatus = providerStatus(CloudProvider.BAIDU),
        pikpakStatus = providerStatus(CloudProvider.PIKPAK),
        quarkStatus = providerStatus(CloudProvider.QUARK),
        onClose = onClose,
        onOpenTheme = onOpenTheme,
        onOpenHomeNav = onOpenHomeNav,
        onOpenPlayback = onOpenPlayback,
        onOpenOrganize = onOpenOrganize,
        onOpenEmby = onOpenEmby,
        onOpenRenamePresets = onOpenRenamePresets,
        onOpenProvider = onOpenProvider,
        onOpenTokenManager = onOpenTokenManager,
        onOpenGuangyaMultiTransfer = onOpenGuangyaMultiTransfer,
        onOpenBackup = onOpenBackup,
        posterLimit = posterLimit,
        posterBytes = posterBytes,
        configurePosters = { if (!clearing) configuringPosters = true },
        clearPosters = { manageCache() },
        clearCache = { manageCache(allImages = true) },
        checkingUpdate = checkingUpdate,
        onCheckUpdate = checkForUpdate,
        onOpenPrivacy = { disclosure = PublicDisclosureDocument.PRIVACY },
        onOpenLicenses = { disclosure = PublicDisclosureDocument.LICENSES },
    )
    disclosure?.let { document ->
        PublicDisclosureDialog(document) { disclosure = null }
    }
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
    cloud123Status: String = "未登录",
    guangyaStatus: String = "未登录",
    pan115Status: String = "未登录",
    baiduStatus: String = "未登录",
    pikpakStatus: String = "未登录",
    quarkStatus: String = "未登录",
    onClose: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenHomeNav: () -> Unit = {},
    onOpenPlayback: () -> Unit = {},
    onOpenOrganize: () -> Unit = {},
    onOpenEmby: () -> Unit = {},
    onOpenRenamePresets: () -> Unit = {},
    onOpenProvider: (CloudProvider) -> Unit = {},
    onOpenTokenManager: () -> Unit = {},
    onOpenGuangyaMultiTransfer: () -> Unit = {},
    onOpenBackup: () -> Unit,
    posterLimit: Int = PosterCache.limitMb,
    posterBytes: Long? = null,
    configurePosters: () -> Unit = {},
    clearPosters: () -> Unit = {},
    clearCache: () -> Unit,
    checkingUpdate: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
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
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Theme,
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
            PreferenceGroup("各云盘单独设置") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Lock,
                    title = "登录凭证管理",
                    value = if (tokenProfileCount > 0) "${tokenProfileCount} 组存档" else "查看 / 导入",
                    summary = "各网盘 Access / Refresh Token 与 Cookie 查看、导入与切换",
                    onClick = onOpenTokenManager,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "123云盘设置",
                    value = cloud123Status,
                    summary = "账号安全、保险箱入口、上传冲突策略、媒体库目录与挂载",
                    onClick = { onOpenProvider(CloudProvider.CLOUD123) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "光鸭云盘设置",
                    value = guangyaStatus,
                    summary = "登录管理、TOKEN管理、GCID 秒传开关、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.GUANGYA) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Rocket,
                    title = "光鸭多号秒传",
                    summary = "用当前 VIP 开发者凭证直接把文件秒传到小号",
                    onClick = onOpenGuangyaMultiTransfer,
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "115网盘设置",
                    value = pan115Status,
                    summary = "扫码/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.PAN115) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "百度网盘设置",
                    value = baiduStatus,
                    summary = "扫码/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.BAIDU) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "PikPak 设置",
                    value = pikpakStatus,
                    summary = "密码/浏览器授权/Token 登录、离线秒离、上传与媒体库目录",
                    onClick = { onOpenProvider(CloudProvider.PIKPAK) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "夸克网盘设置",
                    value = quarkStatus,
                    summary = "扫码/网页/Cookie 登录管理、媒体库目录与协议能力",
                    onClick = { onOpenProvider(CloudProvider.QUARK) },
                )
            }
            PreferenceGroup("关于") {
                PreferenceEntry(MiuixIcons.Symbol.GridView, "应用", "云合 · 多网盘聚合客户端")
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.CloudFill,
                    title = "已支持",
                    value = "6 个网盘",
                    summary = "123 / 光鸭 / 115 / 百度 / PikPak / 夸克",
                )
                PreferenceEntry(MiuixIcons.Symbol.IdCard, "身份", "第三方聚合客户端，与各官方无关联")
                PreferenceEntry(MiuixIcons.Symbol.Security2, "隐私说明", onClick = onOpenPrivacy)
                PreferenceEntry(MiuixIcons.Symbol.BookCourseSchedule, "第三方许可", onClick = onOpenLicenses)
                PreferenceEntry(MiuixIcons.Symbol.Info, "版本", BuildConfig.VERSION_NAME)
                val context = LocalContext.current
                PreferenceEntry(
                    MiuixIcons.Symbol.Link,
                    "GitHub 仓库",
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
                BasicComponent(
                    title = "检查更新",
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdate,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Download) },
                    endActions = {
                        if (checkingUpdate) ClearingProgress()
                        else Text("点击检查", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    },
                )
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}
