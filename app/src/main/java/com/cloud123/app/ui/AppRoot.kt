package com.cloud123.app.ui

import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cloud123.app.ui.files.filesViewModel
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import com.cloud123.app.ui.theme.DockStyle
import com.cloud123.app.ui.theme.LocalAppearance
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.auth.AuthState
import com.cloud123.app.ui.files.FilesScreen
import com.cloud123.app.ui.login.LoginScreen
import com.cloud123.app.ui.medialib.MediaLibraryScreen
import com.cloud123.app.ui.mine.AccountSecurityScreen
import com.cloud123.app.ui.mine.MineScreen
import com.cloud123.app.ui.community.CommunityScreen
import com.cloud123.app.ui.organize.OrganizeScreen
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.archive.ArchiveScreen
import com.cloud123.app.ui.backup.BackupScreen
import com.cloud123.app.ui.device.DevicesScreen
import com.cloud123.app.ui.library.FavoritesScreen
import com.cloud123.app.ui.library.TagsScreen
import com.cloud123.app.ui.mount.MountScreen
import com.cloud123.app.ui.player.PlaybackHistoryScreen
import com.cloud123.app.ui.player.PlaybackSettingsScreen
import com.cloud123.app.ui.player.PlayerScreen
import com.cloud123.app.ui.safebox.SafeBoxScreen
import com.cloud123.app.ui.search.SearchScreen
import com.cloud123.app.ui.settings.SettingsScreen
import com.cloud123.app.ui.settings.ThemeSettingsScreen
import com.cloud123.app.ui.settings.ChangePhoneScreen
import com.cloud123.app.ui.settings.PasswordSettingsScreen
import com.cloud123.app.ui.share.ShareListScreen
import com.cloud123.app.ui.share.SharedLinkScreen
import com.cloud123.app.ui.trash.TrashScreen
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.transfer.TransferScreen
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext

@Composable
fun AppRoot() {
    val auth = AppGraph.auth
    val state by auth.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var cleaningSession by remember { mutableStateOf(true) }
    var loggingOut by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(state is AuthState.LoggedOut) {
        if (state is AuthState.LoggedOut) {
            cleaningSession = true
            val failures = AppGraph.clearSessionWork(discardCurrentTransfers = false)
            auth.takeStorageWarning()?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
            cleaningSession = false
            if (failures.isNotEmpty()) android.widget.Toast.makeText(context, "本机会话清理未完成：" + failures.joinToString("；"), android.widget.Toast.LENGTH_LONG).show()
        } else cleaningSession = true
    }

    LaunchedEffect(Unit) { auth.restore() }
    LaunchedEffect(state) {
        val loggedIn = state as? AuthState.LoggedIn ?: return@LaunchedEffect
        auth.watchExpiry(loggedIn.session)
    }

    // Android 13+ 通知是运行时权限：不请求时下载/上传的前台服务进度通知不可见。
    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    var askedNotification by remember { mutableStateOf(false) }
    LaunchedEffect(state is AuthState.LoggedIn) {
        if (!askedNotification && state is AuthState.LoggedIn && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            askedNotification = true
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    when (state) {
        AuthState.Loading -> {
            // 加载画面吞返回，防误触退出。
            androidx.activity.compose.BackHandler { }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MiuixTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                )
            }
        }

        AuthState.LoggedOut -> if (cleaningSession) {
            // 清理画面吞返回。
            androidx.activity.compose.BackHandler { }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            // 登录页与主页一致：二次返回才退出。注册在 LoginScreen 之前，
            // 页内弹窗的返回处理优先级更高，不会被这里抢走。
            ExitOnDoubleBack()
            LoginScreen()
        }

        is AuthState.LoggedIn -> if (loggingOut) {
            // 退出中画面吞返回。
            androidx.activity.compose.BackHandler { }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else AccountDataGate((state as AuthState.LoggedIn).session.token) {
            MainScreen(
                onLogout = {
                    if (!loggingOut) {
                        loggingOut = true
                        scope.launch {
                            try {
                                val failures = AppGraph.logout()
                                if (failures.isNotEmpty()) android.widget.Toast.makeText(context, "已退出本机登录，但部分清理未完成：" + failures.joinToString("；"), android.widget.Toast.LENGTH_LONG).show()
                            } finally { loggingOut = false }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun MainScreen(onLogout: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var lastExitPressAt by remember { mutableLongStateOf(0L) }
    // 切标签后重新计二次退出，避免跨标签的两次返回误退出。
    LaunchedEffect(tab) { lastExitPressAt = 0L }
    var overlay by rememberSaveable { mutableStateOf("") }
    var pendingSharedLink by rememberSaveable { mutableStateOf<String?>(null) }
    var sharedLinkReturnOverlay by rememberSaveable { mutableStateOf("") }
    var pendingSearchCommunityQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCommunityQuery by rememberSaveable { mutableStateOf("") }
    var accountReturn by rememberSaveable { mutableStateOf("") }
    var devicesReturn by rememberSaveable { mutableStateOf("") }
    var organizeFromSettings by rememberSaveable { mutableStateOf(false) }
    var organizeEntries by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var organizeDoneSignal by remember { mutableIntStateOf(0) }
    var archiveFile by remember { mutableStateOf<PanFile?>(null) }
    var pendingFolder by remember { mutableStateOf<PanFile?>(null) }
    var pendingOpenFile by remember { mutableStateOf<PanFile?>(null) }
    var filesRefresh by remember { mutableIntStateOf(0) }
    var mediaLibraryRefresh by remember { mutableIntStateOf(0) }
    var handledLibraryScan by rememberSaveable(com.cloud123.app.core.AccountStorage.namespace) { mutableLongStateOf(0L) }
    var filesTopRequest by remember { mutableIntStateOf(0) }
    var offlineRequest by remember { mutableIntStateOf(0) }
    var downloadRequest by remember { mutableIntStateOf(0) }
    var uploadRequest by remember { mutableIntStateOf(0) }
    var sharedUploadUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var sharedUploadMessage by remember { mutableStateOf("") }
    var sharedUploadBusy by remember { mutableStateOf(false) }
    val sharedVersion = com.cloud123.app.core.SharedUploadInbox.version
    val sharedLinkVersion = com.cloud123.app.core.SharedLinkInbox.version
    val mainContext = androidx.compose.ui.platform.LocalContext.current
    val mainScope = rememberCoroutineScope()
    LaunchedEffect(sharedVersion) {
        if (sharedVersion == 0) return@LaunchedEffect
        val incoming = com.cloud123.app.core.SharedUploadInbox.snapshot()
        if (incoming.isNotEmpty()) {
            sharedUploadUris = (sharedUploadUris + incoming).distinct()
            sharedUploadMessage = ""
        }
    }
    LaunchedEffect(sharedLinkVersion) {
        val incoming = com.cloud123.app.core.SharedLinkInbox.consume() ?: return@LaunchedEffect
        pendingSharedLink = incoming
        sharedLinkReturnOverlay = ""
        pendingSearchCommunityQuery = null
        overlay = "sharedLink"
    }

    fun dismissSharedUploads() {
        if (sharedUploadBusy) return
        val declined = sharedUploadUris
        com.cloud123.app.core.SharedUploadInbox.acknowledge(declined)
        sharedUploadUris = emptyList()
        sharedUploadMessage = ""
    }

    fun acceptSharedUploads() {
        val uris = sharedUploadUris
        if (uris.isEmpty() || sharedUploadBusy) return
        sharedUploadBusy = true
        sharedUploadMessage = ""
        mainScope.launch {
            val accepted = mutableListOf<android.net.Uri>()
            var firstFailure = ""
            try {
                // UploadRepository owns Compose state and unsynchronized maps; its synchronous
                // enqueue contract is Main-confined. Yield between items to keep the UI responsive.
                try {
                    AppGraph.uploads.requireCapacity(uris.size)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    sharedUploadMessage = "上传队列容量不足；未上传任何分享文件，可稍后重试或取消。"
                    return@launch
                }
                for (uri in uris) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    try {
                        AppGraph.uploads.enqueue(uri, "0", allowEphemeralSource = true)
                        accepted += uri
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        if (firstFailure.isBlank()) firstFailure = error.message.orEmpty()
                    }
                    yield()
                }
                com.cloud123.app.core.SharedUploadInbox.acknowledge(accepted)
                if (accepted.isNotEmpty()) {
                    tab = 2
                    uploadRequest++
                }
                sharedUploadUris = com.cloud123.app.core.SharedUploadInbox.snapshot()
                sharedUploadMessage = when {
                    sharedUploadUris.isEmpty() -> ""
                    accepted.isNotEmpty() -> "已加入上传 ${accepted.size} 项；${sharedUploadUris.size} 项失败并保留待处理：$firstFailure"
                    else -> "未上传任何分享文件：$firstFailure"
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                // Enqueued tasks are durable; remove accepted URIs from the inbox even if this
                // screen's scope is cancelled before the normal result path runs.
                withContext(NonCancellable) {
                    if (accepted.isNotEmpty()) {
                        com.cloud123.app.core.SharedUploadInbox.acknowledge(accepted)
                        sharedUploadUris = com.cloud123.app.core.SharedUploadInbox.snapshot()
                    }
                }
                throw cancel
            } finally {
                sharedUploadBusy = false
            }
        }
    }
    var playerFile by remember { mutableStateOf<PanFile?>(null) }
    var playerParent by remember { mutableStateOf("0") }
    var playerAudio by remember { mutableStateOf(false) }
    var mediaImmersive by remember { mutableStateOf(false) }

    // 主页根部总返回：只在 overlay 空、不在播放器/压缩包时启用。
    // 必须注册在所有子内容之前（包括音乐全屏层）——BackHandler 后注册先执行，
    // 子目录/多选/媒体详情/搜索/弹窗/音乐层先处理各自的返回，
    // 只有主页根部没人接时才落到这里：非文件标签先回文件页，
    // 文件页根部二次确认退出。
    androidx.activity.compose.BackHandler(
        enabled = overlay.isEmpty() && playerFile == null && archiveFile == null,
    ) {
        if (tab != 0) {
            tab = 0
        } else {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastExitPressAt <= 2000L) {
                mainContext.findActivity()?.finish()
            } else {
                lastExitPressAt = now
                android.widget.Toast.makeText(mainContext, "再按一次退出", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    com.cloud123.app.ui.music.MusicPlayer()
    playerFile?.let { file ->
        LaunchedEffect(file.id) { com.cloud123.app.data.music.MusicDeck.pause() }
        PlayerScreen(
            initial = file,
            parentId = playerParent,
            audioOnly = playerAudio,
            onClose = { playerFile = null },
        )
        return
    }

    archiveFile?.let { file ->
        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
            ArchiveScreen(file = file, onClose = {
                archiveFile = null
                filesRefresh++
            })
        }
        return
    }

    androidx.activity.compose.BackHandler(enabled = overlay.isNotEmpty()) {
        if (overlay == "sharedLink") {
            overlay = sharedLinkReturnOverlay
            sharedLinkReturnOverlay = ""
            pendingSharedLink = null
        } else {
            if (overlay == "community") pendingCommunityQuery = ""
            overlay = when (overlay) {
                "password", "changePhone" -> "account"
                "themeSettings", "settingsBackup" -> "settings"
                "account" -> accountReturn
                "devices" -> devicesReturn
                else -> ""
            }
        }
    }

    if (overlay.isNotEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background),
        ) {
            when (overlay) {
                "zy" -> com.cloud123.app.ui.zy.ZySettings { overlay = "" }
                "community" -> CommunityScreen(
                    onClose = {
                        pendingCommunityQuery = ""
                        overlay = ""
                    },
                    onOpenTransfer = { link ->
                        pendingSharedLink = link
                        sharedLinkReturnOverlay = "community"
                        overlay = "sharedLink"
                    },
                    initialQuery = pendingCommunityQuery,
                    onQueryChanged = { pendingCommunityQuery = it },
                )
                "music" -> com.cloud123.app.ui.music.MusicLibraryScreen { overlay = "" }
                "trash" -> TrashScreen(onClose = {
                    overlay = ""
                    filesRefresh++
                })
                "search" -> SearchScreen(
                    initialCommunityQuery = pendingSearchCommunityQuery,
                    onCommunityQueryRestored = { pendingSearchCommunityQuery = null },
                    onClose = { overlay = "" },
                    onOpenFolder = { folder ->
                        overlay = ""
                        pendingFolder = folder
                        tab = 0
                    },
                    onOrganize = { entries ->
                        organizeFromSettings = false
                        organizeEntries = entries
                        overlay = "organize"
                    },
                    onOpenSharedLink = { link ->
                        pendingSearchCommunityQuery = null
                        pendingSharedLink = link
                        sharedLinkReturnOverlay = overlay
                        overlay = "sharedLink"
                    },
                    onOpenCommunityShare = { link, query ->
                        pendingSearchCommunityQuery = query
                        pendingSharedLink = link
                        sharedLinkReturnOverlay = overlay
                        overlay = "sharedLink"
                    },
                )
                "themeSettings" -> ThemeSettingsScreen(onClose = { overlay = "settings" })
                "settingsBackup" -> BackupScreen(onClose = { overlay = "settings" })
                "settings" -> SettingsScreen(
                    onOpenTheme = { overlay = "themeSettings" },
                    onOpenBackup = { overlay = "settingsBackup" },
                    onClose = { overlay = "" },
                    onLogout = onLogout,
                    onOpenAccount = {
                        accountReturn = "settings"
                        overlay = "account"
                    },
                )
                "account" -> AccountSecurityScreen(
                    onClose = { overlay = accountReturn },
                    onOpenPassword = { overlay = "password" },
                    onOpenChangePhone = { overlay = "changePhone" },
                    onLogout = onLogout,
                )
                "password" -> PasswordSettingsScreen(onClose = { overlay = "account" })
                "changePhone" -> ChangePhoneScreen(onClose = { overlay = "account" })
                "shares" -> ShareListScreen(onClose = { overlay = "" })
                "sharedLink" -> SharedLinkScreen(
                    initialLink = pendingSharedLink,
                    onClose = {
                        overlay = sharedLinkReturnOverlay
                        sharedLinkReturnOverlay = ""
                        pendingSharedLink = null
                    },
                )
                "organizeSettings" -> OrganizeScreen(
                    onClose = { overlay = ""; mediaLibraryRefresh++ },
                    settingsMode = true,
                )
                "organize" -> OrganizeScreen(
                    onClose = {
                        organizeEntries = emptyList()
                        if (organizeFromSettings) overlay = "organizeSettings" else overlay = ""
                    },
                    onFinished = {
                        overlay = ""
                        organizeEntries = emptyList()
                        organizeDoneSignal += 1
                        filesRefresh++
                    },
                    initialEntries = organizeEntries,
                )
                "organizeRestore" -> OrganizeScreen(
                    onClose = { overlay = "" },
                    settingsMode = false,
                    restoreMode = true,
                    onFinished = { overlay = "organizeSettings" },
                )
                "safebox" -> SafeBoxScreen(onClose = { overlay = "" })
                "backup" -> BackupScreen(onClose = { overlay = "" })
                "devices" -> DevicesScreen(onClose = { overlay = devicesReturn })
                "mount" -> MountScreen(onClose = { overlay = "" })
                "favorites" -> FavoritesScreen(
                    onClose = { overlay = "" },
                    onOpen = { file ->
                        overlay = ""
                        if (file.isFolder) pendingFolder = file else pendingOpenFile = file
                        tab = 0
                    },
                )
                "tags" -> TagsScreen(onClose = { overlay = "" })
                "playbackSettings" -> PlaybackSettingsScreen(onClose = { overlay = "" })
                "playbackHistory" -> PlaybackHistoryScreen(
                    onClose = { overlay = "" },
                    onPlay = { file, parent ->
                        overlay = ""
                        playerParent = parent
                        playerAudio = false
                        playerFile = file
                    },
                )
            }
        }
        return
    }
    // 保险箱入口默认开启，长按底部「文件」页签切换显隐（鸿蒙版 同款交互）。
    val context = LocalContext.current
    var safeBoxEntryVisible by remember { mutableStateOf(DisplayPrefs.safeBoxEntryVisible(context)) }
    // 只采样页面内容。底栏、迷你播放器及弹窗不参与背景采样。
    val appearance = LocalAppearance.current
    val filesVm = filesViewModel()
    LaunchedEffect(filesRefresh) { if (filesRefresh > 0) filesVm.refreshSilently() }
    LaunchedEffect(tab) { if (tab != 0) filesVm.exitSelection() }
    val selecting by remember(filesVm, tab) { derivedStateOf { tab == 0 && filesVm.state.selectionMode } }
    val showDock = !(tab == 1 && mediaImmersive) && !selecting
    val backdrop = if (showDock && appearance.dock != DockStyle.STANDARD && appearance.blur && isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else null
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
    ) {
        // Read current pixel constraints with the user's density, including split-screen resizing.
        val width = with(density) { constraints.maxWidth.toDp() }
        val height = with(density) { constraints.maxHeight.toDp() }
        val side = showDock && appearance.dock == DockStyle.OS4 && appearance.landscapeRail &&
            width > height && width >= 640.dp && height >= 240.dp
        val railWidth = (172.dp * density.fontScale.coerceIn(1f, 1.3f)).coerceAtMost(width / 3)
        val pageInset = if (side) Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            .padding(start = railWidth + GlassNavigationRailDefaults.Margin * 2) else Modifier
        var dockHeight by remember(density, side) { mutableStateOf(if (side) 0.dp else 96.dp) }
        val systemBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
        val bottomClearance = if (showDock) dockHeight + 12.dp else systemBottom + 12.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .then(pageInset),
        ) {
            RetainedHomePages(
                activePage = tab,
                accountKey = com.cloud123.app.core.AccountStorage.namespace,
                modifier = Modifier.fillMaxSize(),
            ) { page, active ->
                HomePageScope(active = page == tab) {
            when (page) {
                0 -> FilesScreen(
                    vm = checkNotNull(filesVm),
                    bottomClearance = bottomClearance,
                    onOpenSearch = { overlay = "search" },
                    onOpenSafeBox = { overlay = "safebox" },
                    onOpenArchive = { archiveFile = it },
                    onOpenOrganize = { entries ->
                        organizeFromSettings = false
                        organizeEntries = entries
                        overlay = "organize"
                    },
                    onOpenOffline = {
                        tab = 2
                        offlineRequest++
                    },
                    onOpenDownloads = {
                        tab = 2
                        downloadRequest++
                    },
                    pendingFolder = pendingFolder,
                    onPendingFolderConsumed = { pendingFolder = null },
                    pendingOpenFile = pendingOpenFile,
                    onPendingOpenFileConsumed = { pendingOpenFile = null },
                    topRequest = filesTopRequest,
                    organizeDoneSignal = organizeDoneSignal,
                    onPlayMedia = { file, parent ->
                        playerParent = parent
                        playerAudio = fileCategoryOf(file.name) == FileCategory.AUDIO
                        playerFile = file
                    },
                    showSafeBoxEntry = safeBoxEntryVisible,
                    active = active,
                )
                1 -> MediaLibraryScreen(
                    bottomClearance = bottomClearance,
                    refreshKey = mediaLibraryRefresh,
                    active = page == tab,
                    lastHandledScan = handledLibraryScan,
                    onScanHandled = { handledLibraryScan = it },
                    onPlayMedia = { file, parent ->
                        playerParent = parent
                        playerAudio = fileCategoryOf(file.name) == FileCategory.AUDIO
                        playerFile = file
                    },
                    onOpenFolder = { folder ->
                        mediaImmersive = false
                        pendingFolder = folder
                        tab = 0
                    },
                    onOpenOrganize = {
                        overlay = "organizeSettings"
                        mediaLibraryRefresh++
                    },
                    onImmersiveChange = { if (page == tab) mediaImmersive = it },
                )
                2 -> TransferScreen(offlineRequest = offlineRequest, downloadRequest = downloadRequest, uploadRequest = uploadRequest, bottomClearance = bottomClearance, active = page == tab)
                else -> MineScreen(
                    bottomClearance = bottomClearance,
                    onLogout = onLogout,
                    onOpenTrash = { overlay = "trash" },
                    onOpenSettings = { overlay = "settings" },
                    onOpenAccount = {
                        accountReturn = ""
                        overlay = "account"
                    },
                    onOpenShares = { overlay = "shares" },
                    onOpenSharedLink = { overlay = "sharedLink" },
                    onOpenOrganize = { overlay = "organizeSettings" },
                    onOpenOrganizeRestore = { overlay = "organizeRestore" },
                    onOpenBackup = { overlay = "backup" },
                    onOpenDevices = {
                        devicesReturn = ""
                        overlay = "devices"
                    },
                    onOpenMount = { overlay = "mount" },
                    onOpenFavorites = { overlay = "favorites" },
                    onOpenTags = { overlay = "tags" },
                    onOpenPlaybackSettings = { overlay = "playbackSettings" },
                    onOpenPlaybackHistory = { overlay = "playbackHistory" },
                    onOpenMusic = { overlay = "music" },
                    onOpenZy = { overlay = "zy" },
                    onOpenCommunity = { overlay = "community" },
                    active = active,
                )
            }
                }
            }
        }

        if (showDock) {
            val selectTab: (Int) -> Unit = { next ->
                if (next == tab) {
                    if (next == 0) filesTopRequest += 1
                } else {
                    tab = next
                }
            }
            val toggleFiles: () -> Unit = {
                safeBoxEntryVisible = DisplayPrefs.setSafeBoxEntryVisible(context, !safeBoxEntryVisible)
            }
            if (side) {
                HomeNavigationBar(tab, selectTab, toggleFiles, backdrop, railWidth = railWidth)
            }
            Column(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .then(pageInset)
                    .dockScrim()
                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }
                    .then(if (side) Modifier.navigationBarsPadding() else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                com.cloud123.app.ui.music.MusicBar(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
                if (!side) HomeNavigationBar(tab, selectTab, toggleFiles, backdrop)
            }
        }
    }
    }

    if (sharedUploadUris.isNotEmpty()) {
        top.yukonga.miuix.kmp.overlay.OverlayDialog(
            show = true,
            title = "上传其他应用分享的文件？",
            onDismissRequest = ::dismissSharedUploads,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "收到 ${sharedUploadUris.size} 个文件 URI。确认后会将文件上传到 123 云盘根目录；临时分享授权可能无法在应用重启后续传。",
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (sharedUploadMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(sharedUploadMessage, color = MiuixTheme.colorScheme.error)
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    top.yukonga.miuix.kmp.basic.TextButton(
                        modifier = Modifier.weight(1f),
                        text = "取消上传",
                        onClick = ::dismissSharedUploads,
                        enabled = !sharedUploadBusy,
                        colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors(),
                        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                    top.yukonga.miuix.kmp.basic.TextButton(
                        modifier = Modifier.weight(1f),
                        text = if (sharedUploadBusy) "提交中…" else "确认上传",
                        onClick = ::acceptSharedUploads,
                        enabled = !sharedUploadBusy,
                        colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }
    }
}

/** 登录页二次返回退出：第一次提示，2 秒内再按才 finish。 */
@Composable
private fun ExitOnDoubleBack() {
    val context = LocalContext.current
    var lastPressAt by remember { mutableLongStateOf(0L) }
    androidx.activity.compose.BackHandler {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastPressAt <= 2000L) {
            context.findActivity()?.finish()
        } else {
            lastPressAt = now
            android.widget.Toast.makeText(context, "再按一次退出", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var current: android.content.Context = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return current as? android.app.Activity
}
