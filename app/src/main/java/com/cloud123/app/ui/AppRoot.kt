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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import com.cloud123.app.ui.resource.DetailEasePush
import com.cloud123.app.ui.resource.detailEnterTransition
import com.cloud123.app.ui.resource.detailExitTransition
import com.cloud123.app.ui.resource.detailOverlaySurface
import kotlin.math.roundToInt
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
import com.cloud123.app.core.HomeNavRules
import com.cloud123.app.ui.storage.StoragePage
import com.cloud123.app.ui.storage.StorageHome
import com.cloud123.app.core.supportsCloudOffline
import com.cloud123.app.core.HomeTab
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.auth.AuthState
import com.cloud123.app.ui.files.FilesScreen
import com.cloud123.app.ui.login.LoginScreen
import com.cloud123.app.ui.medialib.MediaLibraryScreen
import com.cloud123.app.ui.mine.AccountSecurityScreen
import com.cloud123.app.ui.mine.MineScreen
import com.cloud123.app.ui.community.CommunityScreen
import com.cloud123.app.ui.organize.OrganizeScreen
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.archive.ArchiveScreen
import com.cloud123.app.ui.backup.BackupScreen
import com.cloud123.app.ui.cleanup.StorageCleanupScreen
import com.cloud123.app.ui.device.DevicesScreen
import com.cloud123.app.ui.library.FavoritesScreen
import com.cloud123.app.ui.library.TagsScreen
import com.cloud123.app.ui.mount.MountScreen
import com.cloud123.app.ui.player.PlaybackHistoryScreen
import com.cloud123.app.ui.player.AiSubtitleSettingsScreen
import com.cloud123.app.ui.player.OnlineSubtitleSettingsScreen
import com.cloud123.app.ui.player.PlaybackSettingsScreen
import com.cloud123.app.ui.player.PlayerScreen
import com.cloud123.app.ui.resource.MagnetPlaybackOverlay
import com.cloud123.app.ui.resource.MagnetRequest
import com.cloud123.app.ui.resource.ResourceLibraryScreen
import com.cloud123.app.ui.safebox.SafeBoxScreen
import com.cloud123.app.ui.search.SearchScreen
import com.cloud123.app.ui.settings.AboutScreen
import com.cloud123.app.ui.settings.CloudDriveSettingsScreen
import com.cloud123.app.ui.settings.HomeNavSettingsScreen
import com.cloud123.app.ui.settings.ProviderSettingsScreen
import com.cloud123.app.ui.settings.RenamePresetsSettingsScreen
import com.cloud123.app.ui.settings.SettingsScreen
import com.cloud123.app.ui.settings.ThemeSettingsScreen
import com.cloud123.app.ui.settings.GuangyaMultiTransferScreen
import com.cloud123.app.ui.settings.GuangyaTokenManagementScreen
import com.cloud123.app.ui.settings.TokenManagementScreen
import com.cloud123.app.ui.settings.ChangePhoneScreen
import com.cloud123.app.ui.settings.PasswordSettingsScreen
import com.cloud123.app.ui.share.ShareListScreen
import com.cloud123.app.ui.share.SharedLinkScreen
import com.cloud123.app.ui.share.TransferSaveScreen
import com.cloud123.app.ui.trash.TrashScreen
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.transfer.TransferScreen
import com.cloud123.app.ui.transfer.ServerSettingsScreen
import com.cloud123.app.data.ServerPreferences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext

@Composable
fun AppRoot() {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth = AppGraph.auth
    val state by auth.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var cleaningSession by remember { mutableStateOf(true) }
    var loggingOut by remember { mutableStateOf(false) }
    var activeTabId by rememberSaveable { mutableStateOf(HomeTab.FILES.id) }
    var resumeOverlayAfterSwitch by remember { mutableStateOf("") }
    var resumeTokenManagerProviderId by remember { mutableStateOf("") }
    var resumeSharedLink by remember { mutableStateOf<String?>(null) }
    var resumeSharedLinkReturnOverlay by remember { mutableStateOf("") }
    var resumeOpenFile by remember { mutableStateOf<PanFile?>(null) }
    var resumeOpenFileOwner by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(state is AuthState.LoggedOut) {
        if (state is AuthState.LoggedOut) {
            resumeOverlayAfterSwitch = ""
            resumeTokenManagerProviderId = ""
            resumeSharedLink = null
            resumeSharedLinkReturnOverlay = ""
            resumeOpenFile = null
            resumeOpenFileOwner = ""
            cleaningSession = true
            val failures = AppGraph.clearSessionWork(discardCurrentTransfers = false)
            auth.takeStorageWarning()?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
            cleaningSession = false
            if (failures.isNotEmpty()) android.widget.Toast.makeText(context, "本机会话清理未完成：" + failures.joinToString("；"), android.widget.Toast.LENGTH_LONG).show()
        } else cleaningSession = true
    }

    LaunchedEffect(Unit) { auth.restore() }
    val pendingOfflineVersion = com.cloud123.app.core.OfflineLinkInbox.version
    LaunchedEffect(state is AuthState.LoggedOut, pendingOfflineVersion) {
        if (state is AuthState.LoggedOut && com.cloud123.app.core.OfflineLinkInbox.hasPending()) {
            android.widget.Toast.makeText(context, "请先登录，登录后将自动打开磁力离线下载", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(state) {
        val loggedIn = state as? AuthState.LoggedIn ?: return@LaunchedEffect
        auth.watchExpiry(loggedIn.session)
    }
    LaunchedEffect(state is AuthState.LoggedIn) {
        if (state is AuthState.LoggedIn) {
            val ns = com.cloud123.app.core.AccountStorage.namespace
            if (ns != "guest") AppGraph.webDavSync.tryAutoBackupIfDue(context, ns)
        }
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

    val authPhaseKey = when (state) {
        AuthState.Loading -> "loading"
        AuthState.LoggedOut -> if (cleaningSession) "cleaning" else "loggedOut"
        is AuthState.LoggedIn -> if (loggingOut) "loggingOut" else "loggedIn:${activeProvider.id}:${(state as AuthState.LoggedIn).session.token}"
    }
    AnimatedContent(
        targetState = authPhaseKey,
        transitionSpec = {
            fadeIn(tween(200, easing = FastOutSlowInEasing)) togetherWith
                fadeOut(tween(150, easing = FastOutSlowInEasing))
        },
        label = "rootAuthPhase",
    ) { phase ->
    when {
        phase == "loading" -> {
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

        phase == "cleaning" -> {
            // 清理画面吞返回。
            androidx.activity.compose.BackHandler { }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        phase == "loggedOut" -> {
            // 登录页与主页一致：二次返回才退出。注册在 LoginScreen 之前，
            // 页内弹窗的返回处理优先级更高，不会被这里抢走。
            ExitOnDoubleBack()
            LoginScreen()
        }

        phase == "loggingOut" -> {
            // 退出中画面吞返回。
            androidx.activity.compose.BackHandler { }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        else -> (state as? AuthState.LoggedIn)?.let { loggedIn -> AccountDataGate(activeProvider, loggedIn.session.token) {
            MainScreen(
                tabId = activeTabId,
                onTabIdChange = { activeTabId = it },
                initialOverlay = resumeOverlayAfterSwitch,
                initialTokenManagerProviderId = resumeTokenManagerProviderId,
                initialSharedLink = resumeSharedLink,
                initialSharedLinkReturnOverlay = resumeSharedLinkReturnOverlay,
                initialOpenFile = resumeOpenFile,
                initialOpenFileOwner = resumeOpenFileOwner,
                onConsumeResumeOverlay = {
                    resumeOverlayAfterSwitch = ""
                    resumeTokenManagerProviderId = ""
                    resumeSharedLink = null
                    resumeSharedLinkReturnOverlay = ""
                },
                onConsumeResumeOpenFile = {
                    resumeOpenFile = null
                    resumeOpenFileOwner = ""
                },
                onSwitchProviderAndOpenFile = { targetProvider, targetOwner, file ->
                    if (AppGraph.authFor(targetProvider).currentTokenOrNull() != null) {
                        resumeOpenFile = file
                        resumeOpenFileOwner = targetOwner
                        scope.launch { AppGraph.switchProvider(targetProvider) }
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "该文件来自${targetProvider.displayName}，请先切换到${targetProvider.displayName}登录",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onPrepareProviderSwitchOverlay = { targetProvider, overlayName, tmProviderId ->
                    if (AppGraph.authFor(targetProvider).currentTokenOrNull() != null) {
                        resumeOverlayAfterSwitch = overlayName
                        resumeTokenManagerProviderId = tmProviderId
                    }
                },
                onPrepareProviderSwitchSharedLink = { targetProvider, link, returnOverlay ->
                    if (AppGraph.authFor(targetProvider).currentTokenOrNull() != null) {
                        resumeOverlayAfterSwitch = "sharedLink"
                        resumeTokenManagerProviderId = ""
                        resumeSharedLink = link
                        resumeSharedLinkReturnOverlay = returnOverlay
                    }
                },
                onSwitchProviderWithLink = { targetProvider, link, returnOverlay ->
                    val targetHasToken = AppGraph.authFor(targetProvider).currentTokenOrNull() != null
                    if (targetHasToken) {
                        resumeOverlayAfterSwitch = "sharedLink"
                        resumeTokenManagerProviderId = ""
                        resumeSharedLink = link
                        resumeSharedLinkReturnOverlay = returnOverlay
                    }
                    scope.launch {
                        AppGraph.switchProvider(targetProvider)
                        if (!targetHasToken) {
                            com.cloud123.app.core.SharedLinkInbox.offer(link)
                        }
                    }
                },
                onLogout = {
                    if (!loggingOut) {
                        loggingOut = true
                        scope.launch {
                            try {
                                activeTabId = HomeTab.FILES.id
                                val failures = AppGraph.logout()
                                if (failures.isNotEmpty()) android.widget.Toast.makeText(context, "已退出本机登录，但部分清理未完成：" + failures.joinToString("；"), android.widget.Toast.LENGTH_LONG).show()
                            } finally { loggingOut = false }
                        }
                    }
                },
            )
        } }
    }
    }
}

@Composable
private fun MainScreen(
    tabId: String,
    onTabIdChange: (String) -> Unit,
    initialOverlay: String = "",
    initialTokenManagerProviderId: String = "",
    initialSharedLink: String? = null,
    initialSharedLinkReturnOverlay: String = "",
    initialOpenFile: PanFile? = null,
    initialOpenFileOwner: String = "",
    onConsumeResumeOverlay: () -> Unit = {},
    onConsumeResumeOpenFile: () -> Unit = {},
    onSwitchProviderAndOpenFile: (com.cloud123.app.core.CloudProvider, String, PanFile) -> Unit = { _, _, _ -> },
    onPrepareProviderSwitchOverlay: (com.cloud123.app.core.CloudProvider, String, String) -> Unit = { _, _, _ -> },
    onPrepareProviderSwitchSharedLink: (com.cloud123.app.core.CloudProvider, String?, String) -> Unit = { _, _, _ -> },
    onSwitchProviderWithLink: (com.cloud123.app.core.CloudProvider, String, String) -> Unit = { _, _, _ -> },
    onLogout: () -> Unit,
) {
    val mainContext = androidx.compose.ui.platform.LocalContext.current
    val navRevision = DisplayPrefs.homeNavRevision
    val visibleTabs = remember(navRevision) { DisplayPrefs.visibleTabs(mainContext) }
    val tab = remember(tabId, visibleTabs) {
        HomeNavRules.fallbackTab(HomeTab.fromId(tabId) ?: HomeTab.FILES, visibleTabs)
    }
    LaunchedEffect(visibleTabs, tabId) {
        val resolved = HomeNavRules.fallbackTab(HomeTab.fromId(tabId) ?: HomeTab.FILES, visibleTabs)
        if (resolved.id != tabId) onTabIdChange(resolved.id)
    }
    var lastExitPressAt by remember { mutableLongStateOf(0L) }
    // 切标签后重新计二次退出，避免跨标签的两次返回误退出。
    LaunchedEffect(tab) { lastExitPressAt = 0L }
    var overlay by rememberSaveable { mutableStateOf(initialOverlay) }
    val serverPrefs = remember(mainContext) { ServerPreferences(mainContext) }
    var serverAddress by remember(serverPrefs) { mutableStateOf(serverPrefs.address) }
    var serverTasks by rememberSaveable { mutableStateOf(false) }
    var serverReturn by rememberSaveable { mutableStateOf("") }
    fun openServerSettings() {
        serverReturn = overlay
        overlay = "yunheServer"
    }
    var pendingSharedLink by rememberSaveable { mutableStateOf<String?>(null) }
    var sharedLinkReturnOverlay by rememberSaveable { mutableStateOf("") }
    var savedTransfersInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingSearchCommunityQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCommunityQuery by rememberSaveable { mutableStateOf("") }
    var pan115ChatDraft by rememberSaveable { mutableStateOf("") }
    var homeNavReturn by rememberSaveable { mutableStateOf("settings") }
    var themeReturn by rememberSaveable { mutableStateOf("settings") }
    fun openThemeSettings(from: String = "") {
        themeReturn = from
        overlay = "themeSettings"
    }
    var accountReturn by rememberSaveable { mutableStateOf("") }
    var tokenManagerReturn by rememberSaveable { mutableStateOf("") }
    var tokenManagerProviderId by rememberSaveable { mutableStateOf(initialTokenManagerProviderId) }
    var guangyaTokenManagerReturn by rememberSaveable { mutableStateOf("") }
    var guangyaMultiTransferReturn by rememberSaveable { mutableStateOf("") }
    var guangyaMultiTransferInitialTab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(initialOverlay, initialTokenManagerProviderId, initialSharedLink, initialSharedLinkReturnOverlay) {
        if (initialOverlay.isNotEmpty()) {
            if (overlay.isEmpty()) {
                overlay = initialOverlay
                tokenManagerProviderId = initialTokenManagerProviderId
                if (initialOverlay == "sharedLink") {
                    pendingSharedLink = initialSharedLink
                    sharedLinkReturnOverlay = initialSharedLinkReturnOverlay
                }
            } else if (initialOverlay == "sharedLink" && initialSharedLink != null) {
                overlay = "sharedLink"
                pendingSharedLink = initialSharedLink
                sharedLinkReturnOverlay = initialSharedLinkReturnOverlay
            }
            onConsumeResumeOverlay()
        }
    }
    var devicesReturn by rememberSaveable { mutableStateOf("") }
    var mountReturn by rememberSaveable { mutableStateOf("") }
    var zyReturn by rememberSaveable { mutableStateOf("") }
    var playbackReturn by rememberSaveable { mutableStateOf("") }
    var organizeSettingsReturn by rememberSaveable { mutableStateOf("") }
    var organizeFromSettings by rememberSaveable { mutableStateOf(false) }
    var organizeEntries by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var organizeDoneSignal by remember { mutableIntStateOf(0) }
    var archiveFile by remember { mutableStateOf<PanFile?>(null) }
    var pendingFolder by remember { mutableStateOf<PanFile?>(null) }
    var pendingFolderTarget by remember { mutableStateOf<FolderNavigationTarget?>(null) }
    var pendingOpenFile by remember { mutableStateOf<PanFile?>(null) }
    var filesRefresh by remember { mutableIntStateOf(0) }
    var mediaLibraryRefresh by remember { mutableIntStateOf(0) }
    var handledLibraryScan by rememberSaveable(com.cloud123.app.core.AccountStorage.namespace) { mutableLongStateOf(0L) }
    var storagePage by rememberSaveable { mutableStateOf(StoragePage.HOME) }
    var storageTopRequest by remember { mutableIntStateOf(0) }
    val filesTopRequest = 0
    var offlineRequest by remember { mutableIntStateOf(0) }
    var offlineAddRequest by remember { mutableIntStateOf(0) }
    var downloadRequest by remember { mutableIntStateOf(0) }
    var addUploadRequest by remember { mutableIntStateOf(0) }
    fun clearTransferRequests() {
        offlineRequest = 0
        offlineAddRequest = 0
        downloadRequest = 0
        addUploadRequest = 0
    }
    var uploadRequest by remember { mutableIntStateOf(0) }
    var sharedUploadUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var sharedUploadMessage by remember { mutableStateOf("") }
    var sharedUploadBusy by remember { mutableStateOf(false) }
    val sharedVersion = com.cloud123.app.core.SharedUploadInbox.version
    val sharedLinkVersion = com.cloud123.app.core.SharedLinkInbox.version
    val offlineLinkVersion = com.cloud123.app.core.OfflineLinkInbox.version
    val mainScope = rememberCoroutineScope()
    fun navigateTo(target: HomeTab, fallbackOverlay: String) {
        val child = when (target) {
            HomeTab.FILES -> StoragePage.FILES
            HomeTab.TRANSFER -> StoragePage.TRANSFER
            HomeTab.SHARES -> StoragePage.SHARES
            else -> null
        }
        val host = if (child != null) HomeTab.FILES else target
        if (host in visibleTabs) {
            if (child != null) storagePage = child
            overlay = ""
            onTabIdChange(host.id)
        } else {
            overlay = fallbackOverlay
        }
    }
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
                    uploadRequest++
                    navigateTo(HomeTab.TRANSFER, "transfer")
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
    var magnetRequest by remember(tab, overlay) { mutableStateOf<MagnetRequest?>(null) }
    var playerFile by remember { mutableStateOf<PanFile?>(null) }
    var playerParent by remember { mutableStateOf("0") }
    var playerAudio by remember { mutableStateOf(false) }
    var playerProvider by remember { mutableStateOf(AppGraph.provider.current) }
    var playerAccount by remember { mutableStateOf(com.cloud123.app.core.AccountStorage.namespace) }
    var sharedPlaylist by remember { mutableStateOf<com.cloud123.app.data.SharedPlaybackPlaylist?>(null) }
    var pluginOpen by remember { mutableStateOf(com.cloud123.app.ui.resource.ResourceLibrarySessionState.pluginOpen) }
    var mediaImmersive by remember { mutableStateOf(false) }
    val lastNonFilesStoragePage = remember { mutableStateOf(StoragePage.HOME) }
    if (storagePage != StoragePage.FILES) lastNonFilesStoragePage.value = storagePage
    LaunchedEffect(initialOpenFile?.id, initialOpenFileOwner) {
        val file = initialOpenFile ?: return@LaunchedEffect
        val currentOwner = com.cloud123.app.core.AccountStorage.namespace
        val currentProvider = AppGraph.provider.current
        if (initialOpenFileOwner.isNotBlank() && initialOpenFileOwner != currentOwner) {
            android.widget.Toast.makeText(
                mainContext,
                "该记录属于${currentProvider.displayName}的其他账号",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        } else if (fileCategoryOf(file.name) == FileCategory.VIDEO) {
            com.cloud123.app.ui.storage.RecentFiles.record(file, currentProvider, currentOwner)
            playerParent = file.parentId.ifBlank { "0" }
            playerAudio = false
            playerProvider = currentProvider
            playerAccount = currentOwner
            playerFile = file
        } else {
            pendingOpenFile = file
            storagePage = StoragePage.FILES
        }
        onConsumeResumeOpenFile()
    }

    LaunchedEffect(offlineLinkVersion) {
        val incoming = com.cloud123.app.core.OfflineLinkInbox.consumeAll()
        if (incoming.isEmpty()) return@LaunchedEffect
        if (!AppGraph.provider.current.supportsCloudOffline) {
            android.widget.Toast.makeText(mainContext, "当前网盘没有离线任务，请切换到支持离线的网盘", android.widget.Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        val accepted = AppGraph.offlineBatch.acceptExternalLinks(incoming)
        playerFile = null
        archiveFile = null
        sharedLinkReturnOverlay = ""
        pendingSharedLink = null
        pendingSearchCommunityQuery = null
        offlineRequest++
        offlineAddRequest++
        navigateTo(HomeTab.TRANSFER, "transfer")
        if (!accepted && AppGraph.offlineBatch.state.value.running) {
            android.widget.Toast.makeText(
                mainContext,
                "当前离线批次正在提交，请在完成后再添加新链接",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // 主页根部总返回：只在 overlay 空、不在播放器/压缩包时启用。
    // 必须注册在所有子内容之前（包括音乐全屏层）——BackHandler 后注册先执行，
    // 子目录/多选/媒体详情/搜索/弹窗/音乐层先处理各自的返回，
    // 只有主页根部没人接时才落到这里：非文件标签先回文件页，
    // 文件页根部二次确认退出。
    androidx.activity.compose.BackHandler(
        enabled = overlay.isEmpty() && playerFile == null && archiveFile == null,
    ) {
        val rootTab = visibleTabs.first()
        if (tab == HomeTab.FILES && storagePage != StoragePage.HOME) {
            storagePage = StoragePage.HOME
        } else if (tab != rootTab) {
            onTabIdChange(rootTab.id)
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

    // 只采样页面内容。底栏、迷你播放器及弹窗不参与背景采样。
    val context = LocalContext.current
    var safeBoxEntryVisible by remember { mutableStateOf(DisplayPrefs.safeBoxEntryVisible(context)) }
    val overlayVisible = overlay.isNotEmpty()
    var renderedOverlay by remember { mutableStateOf("") }
    if (overlayVisible) renderedOverlay = overlay
    var lastArchiveFile by remember { mutableStateOf<PanFile?>(null) }
    if (archiveFile != null) lastArchiveFile = archiveFile
    val playerActive = sharedPlaylist != null || playerFile != null
    val appearance = LocalAppearance.current
    val filesVm = filesViewModel()
    LaunchedEffect(filesRefresh) { if (filesRefresh > 0) filesVm.refreshSilently() }
    LaunchedEffect(tab) { if (tab != HomeTab.FILES) filesVm.exitSelection() }
    val selecting by remember(filesVm, tab) { derivedStateOf { tab == HomeTab.FILES && filesVm.state.selectionMode } }
    val showDock = !(tab == HomeTab.MEDIA_LIBRARY && mediaImmersive) && !(tab == HomeTab.RESOURCES && pluginOpen) && !selecting
    val backdrop = if (showDock && appearance.dock != DockStyle.STANDARD && appearance.blur && isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else null
    val density = LocalDensity.current

    com.cloud123.app.ui.music.MusicPlayer()

    val overlayContent: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = overlayVisible,
            enter = slideInHorizontally(
                animationSpec = tween(260, easing = DetailEasePush),
                initialOffsetX = { (it * 0.24f).roundToInt() },
            ) + fadeIn(tween(200, easing = FastOutSlowInEasing)),
            exit = slideOutHorizontally(
                animationSpec = tween(220, easing = DetailEasePush),
                targetOffsetX = { (it * 0.20f).roundToInt() },
            ) + fadeOut(tween(160, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .detailOverlaySurface(MiuixTheme.colorScheme.background)
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            ) {
                AnimatedContent(
                    targetState = renderedOverlay,
                    transitionSpec = {
                        (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(220, easing = DetailEasePush)) { (it * 0.08f).roundToInt() })
                            .togetherWith(fadeOut(tween(130, easing = FastOutSlowInEasing)))
                            .using(SizeTransform(clip = false))
                    },
                    label = "globalOverlayContent",
                ) { currentOverlay ->
                when (currentOverlay) {
                "zy" -> com.cloud123.app.ui.zy.ZyScreen(
                    onClose = { overlay = zyReturn },
                    useFullScreenLayer = false,
                )
                "pan115Chat" -> com.cloud123.app.ui.pan115.Pan115ChatScreen(
                    onClose = {
                        pan115ChatDraft = ""
                        overlay = ""
                    },
                    initialDraftText = pan115ChatDraft,
                )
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
                        pendingFolder = folder
                        navigateTo(HomeTab.FILES, "files")
                    },
                    onOpenDirectory = { target ->
                        pendingFolderTarget = target
                        navigateTo(HomeTab.FILES, "files")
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
                "homeNavSettings" -> HomeNavSettingsScreen(onClose = { overlay = homeNavReturn })
                "themeSettings" -> ThemeSettingsScreen(
                    onClose = { overlay = themeReturn },
                    onOpenHomeNav = {
                        homeNavReturn = "themeSettings"
                        overlay = "homeNavSettings"
                    },
                )
                "settingsBackup" -> BackupScreen(
                    onClose = { overlay = "settings" },
                )
                "renamePresets" -> RenamePresetsSettingsScreen(onClose = { overlay = "settings" })
                "embySettings" -> com.cloud123.app.ui.settings.EmbySettingsScreen(onClose = { overlay = "settings" })
                "about" -> AboutScreen(onClose = { overlay = "settings" })
                "cloudDriveSettings" -> CloudDriveSettingsScreen(
                    onClose = { overlay = "settings" },
                    onOpenProvider = { provider ->
                        overlay = when (provider) {
                            com.cloud123.app.core.CloudProvider.GUANGYA -> "providerGuangyaSettings"
                            com.cloud123.app.core.CloudProvider.PAN115 -> "providerPan115Settings"
                            com.cloud123.app.core.CloudProvider.BAIDU -> "providerBaiduSettings"
                            com.cloud123.app.core.CloudProvider.PIKPAK -> "providerPikPakSettings"
                            com.cloud123.app.core.CloudProvider.QUARK -> "providerQuarkSettings"
                            com.cloud123.app.core.CloudProvider.CLOUD123 -> "provider123Settings"
                        }
                    },
                )
                "provider123Settings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.CLOUD123,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        accountReturn = "provider123Settings"
                        overlay = "account"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.CLOUD123.id
                        tokenManagerReturn = "provider123Settings"
                        overlay = "tokenManager"
                    },
                    onOpenDevices = {
                        devicesReturn = "provider123Settings"
                        overlay = "devices"
                    },
                    onOpenMount = {
                        mountReturn = "provider123Settings"
                        overlay = "mount"
                    },
                    onOpenZy = {
                        zyReturn = "provider123Settings"
                        overlay = "zy"
                    },
                    onSafeBoxEntryChanged = { safeBoxEntryVisible = it },
                    onLogoutActive = onLogout,
                )
                "providerGuangyaSettings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.GUANGYA,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.GUANGYA.id
                        tokenManagerReturn = "providerGuangyaSettings"
                        overlay = "tokenManager"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.GUANGYA.id
                        tokenManagerReturn = "providerGuangyaSettings"
                        overlay = "tokenManager"
                    },
                    onOpenGuangyaTokenManager = {
                        guangyaTokenManagerReturn = "providerGuangyaSettings"
                        overlay = "guangyaTokenManager"
                    },
                    onOpenGuangyaMultiTransfer = {
                        guangyaMultiTransferReturn = "providerGuangyaSettings"
                        guangyaMultiTransferInitialTab = 0
                        overlay = "guangyaMultiTransfer"
                    },
                    onOpenDevices = {},
                    onOpenMount = {},
                    onOpenZy = {},
                    onSafeBoxEntryChanged = {},
                    onLogoutActive = onLogout,
                )
                "providerPan115Settings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.PAN115,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.PAN115.id
                        tokenManagerReturn = "providerPan115Settings"
                        overlay = "tokenManager"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.PAN115.id
                        tokenManagerReturn = "providerPan115Settings"
                        overlay = "tokenManager"
                    },
                    onOpenDevices = {},
                    onOpenMount = {},
                    onOpenZy = {},
                    onSafeBoxEntryChanged = {},
                    onLogoutActive = onLogout,
                )
                "providerBaiduSettings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.BAIDU,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.BAIDU.id
                        tokenManagerReturn = "providerBaiduSettings"
                        overlay = "tokenManager"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.BAIDU.id
                        tokenManagerReturn = "providerBaiduSettings"
                        overlay = "tokenManager"
                    },
                    onOpenDevices = {},
                    onOpenMount = {},
                    onOpenZy = {},
                    onSafeBoxEntryChanged = {},
                    onLogoutActive = onLogout,
                )
                "providerPikPakSettings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.PIKPAK,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.PIKPAK.id
                        tokenManagerReturn = "providerPikPakSettings"
                        overlay = "tokenManager"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.PIKPAK.id
                        tokenManagerReturn = "providerPikPakSettings"
                        overlay = "tokenManager"
                    },
                    onOpenDevices = {},
                    onOpenMount = {},
                    onOpenZy = {},
                    onSafeBoxEntryChanged = {},
                    onLogoutActive = onLogout,
                )
                "providerQuarkSettings" -> ProviderSettingsScreen(
                    provider = com.cloud123.app.core.CloudProvider.QUARK,
                    onClose = { overlay = "cloudDriveSettings" },
                    onOpenAccount = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.QUARK.id
                        tokenManagerReturn = "providerQuarkSettings"
                        overlay = "tokenManager"
                    },
                    onOpenTokenManager = {
                        tokenManagerProviderId = com.cloud123.app.core.CloudProvider.QUARK.id
                        tokenManagerReturn = "providerQuarkSettings"
                        overlay = "tokenManager"
                    },
                    onOpenDevices = {},
                    onOpenMount = {},
                    onOpenZy = {},
                    onSafeBoxEntryChanged = {},
                    onLogoutActive = onLogout,
                )
                "tokenManager" -> TokenManagementScreen(
                    initialProvider = tokenManagerProviderId.takeIf { it.isNotBlank() }?.let { com.cloud123.app.core.CloudProvider.fromId(it) },
                    onBeforeProviderSwitch = { target, inspectingProvider ->
                        onPrepareProviderSwitchOverlay(target, "tokenManager", inspectingProvider.id)
                    },
                    onClose = {
                        overlay = tokenManagerReturn
                        tokenManagerReturn = ""
                        tokenManagerProviderId = ""
                    },
                )
                "guangyaTokenManager" -> GuangyaTokenManagementScreen(
                    onClose = {
                        overlay = guangyaTokenManagerReturn
                        guangyaTokenManagerReturn = ""
                    },
                    onOpenMultiTransfer = {
                        guangyaMultiTransferReturn = "guangyaTokenManager"
                        guangyaMultiTransferInitialTab = 0
                        overlay = "guangyaMultiTransfer"
                    },
                )
                "guangyaMultiTransfer" -> GuangyaMultiTransferScreen(
                    initialTab = guangyaMultiTransferInitialTab,
                    onClose = {
                        overlay = guangyaMultiTransferReturn
                        guangyaMultiTransferReturn = ""
                        guangyaMultiTransferInitialTab = 0
                    },
                )
                "settings" -> SettingsScreen(
                    onOpenTheme = { openThemeSettings("settings") },
                    onOpenHomeNav = {
                        homeNavReturn = "settings"
                        overlay = "homeNavSettings"
                    },
                    onOpenPlayback = {
                        playbackReturn = "settings"
                        overlay = "playbackSettings"
                    },
                    onOpenOrganize = {
                        organizeSettingsReturn = "settings"
                        overlay = "organizeSettings"
                    },
                    onOpenEmby = { overlay = "embySettings" },
                    onOpenRenamePresets = { overlay = "renamePresets" },
                    onOpenCloudDrives = { overlay = "cloudDriveSettings" },
                    onOpenTokenManager = {
                        tokenManagerProviderId = ""
                        tokenManagerReturn = "settings"
                        overlay = "tokenManager"
                    },
                    onOpenBackup = { overlay = "settingsBackup" },
                    onOpenAbout = { overlay = "about" },
                    onClose = { overlay = "" },
                )
                "account" -> AccountSecurityScreen(
                    onClose = { overlay = accountReturn },
                    onOpenPassword = { overlay = "password" },
                    onOpenChangePhone = { overlay = "changePhone" },
                    onLogout = onLogout,
                )
                "password" -> PasswordSettingsScreen(onClose = { overlay = "account" })
                "changePhone" -> ChangePhoneScreen(onClose = { overlay = "account" })
                "shares" -> ShareListScreen(
                    onClose = { overlay = "" },
                    onOpenSharedLink = {
                        pendingSharedLink = null
                        sharedLinkReturnOverlay = "shares"
                        overlay = "sharedLink"
                    },
                )
                "yunheServer" -> ServerSettingsScreen(
                    address = serverAddress,
                    onSave = { endpoint, token -> serverPrefs.save(endpoint, token); serverAddress = endpoint },
                    onClose = { overlay = serverReturn },
                    onTasks = {
                        serverTasks = true
                        navigateTo(HomeTab.TRANSFER, "transfer")
                    },
                )
                "offlineCenter" -> com.cloud123.app.ui.transfer.OfflineCenterScreen(onClose = { overlay = "" })
                "transfer" -> TransferScreen(
                    serverAddress = serverAddress,
                    serverTasks = serverTasks,
                    onServerTasks = { serverTasks = it },
                    onOpenServer = ::openServerSettings,
                    bottomClearance = 0.dp,
                    offlineRequest = offlineRequest,
                    offlineAddRequest = offlineAddRequest,
                    downloadRequest = downloadRequest,
                    uploadRequest = uploadRequest,
                    addUploadRequest = addUploadRequest,
                    onRequestConsumed = { clearTransferRequests(); uploadRequest = 0 },
                    active = overlay == "transfer",
                    onClose = { overlay = "" },
                )
                "sharedLink" -> SharedLinkScreen(
                    initialLink = pendingSharedLink,
                    onBeforeProviderSwitch = { target ->
                        onPrepareProviderSwitchSharedLink(target, null, sharedLinkReturnOverlay)
                    },
                    onSwitchProviderWithLink = { target, link ->
                        onSwitchProviderWithLink(target, link, sharedLinkReturnOverlay)
                    },
                    onClose = {
                        overlay = sharedLinkReturnOverlay
                        sharedLinkReturnOverlay = ""
                        pendingSharedLink = null
                    },
                )
                "savedTransfers" -> TransferSaveScreen(
                    initialTab = savedTransfersInitialTab,
                    onClose = { overlay = "" },
                    onOpenSharedLink = { link ->
                        pendingSharedLink = link
                        sharedLinkReturnOverlay = "savedTransfers"
                        overlay = "sharedLink"
                    },
                    onOpenFolder = { folder ->
                        overlay = ""
                        pendingFolderTarget = FolderNavigationTarget(folderId = folder.id, folderName = folder.name)
                        navigateTo(HomeTab.FILES, "files")
                    },
                )
                "organizeSettings" -> OrganizeScreen(
                    onClose = { overlay = organizeSettingsReturn; mediaLibraryRefresh++ },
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
                "storageCleanup" -> StorageCleanupScreen(
                    onClose = { overlay = "" },
                    onFilesChanged = { filesRefresh++ },
                    onOpenDirectory = { target ->
                        pendingFolderTarget = target
                        navigateTo(HomeTab.FILES, "files")
                    },
                )
                "devices" -> DevicesScreen(onClose = { overlay = devicesReturn })
                "mount" -> MountScreen(onClose = { overlay = mountReturn })
                "favorites" -> FavoritesScreen(
                    onClose = { overlay = "" },
                    onOpen = { file ->
                        if (file.isFolder) pendingFolder = file else pendingOpenFile = file
                        navigateTo(HomeTab.FILES, "files")
                    },
                )
                "tags" -> TagsScreen(onClose = { overlay = "" })
                "playbackSettings" -> PlaybackSettingsScreen(
                    onClose = { overlay = playbackReturn },
                    onOpenAiSubtitle = { overlay = "aiSubtitleSettings" },
                    onOpenOnlineSubtitle = { overlay = "onlineSubtitleSettings" },
                )
                "aiSubtitleSettings" -> AiSubtitleSettingsScreen(
                    onClose = { overlay = "playbackSettings" },
                )
                "onlineSubtitleSettings" -> OnlineSubtitleSettingsScreen(
                    onClose = { overlay = "playbackSettings" },
                )
                "playbackHistory" -> PlaybackHistoryScreen(
                    onClose = { overlay = "" },
                    onPlay = { file, parent ->
                        overlay = ""
                        playerParent = parent
                        playerAudio = false
                        playerProvider = AppGraph.provider.current
                        playerAccount = com.cloud123.app.core.AccountStorage.namespace
                        playerFile = file
                    },
                )
            }
            }
            }
        }
    }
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
                visibleTabs = visibleTabs,
                accountKey = com.cloud123.app.core.AccountStorage.namespace,
                modifier = Modifier.fillMaxSize(),
            ) { page, active ->
                HomePageScope(active = page == tab) {
            when (page) {
                HomeTab.FILES -> AnimatedContent(
                    targetState = storagePage == StoragePage.FILES,
                    modifier = Modifier.fillMaxSize().clipToBounds(),
                    transitionSpec = {
                        val enteringFiles = targetState
                        (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { width ->
                                val offset = (width * 0.14f).roundToInt()
                                if (enteringFiles) offset else -offset
                            })
                            .togetherWith(
                                fadeOut(tween(150, easing = FastOutSlowInEasing)) +
                                    slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { width ->
                                        val offset = (width * 0.10f).roundToInt()
                                        if (enteringFiles) -offset else offset
                                    },
                            )
                            .using(SizeTransform(clip = false))
                    },
                    label = "storageFilesTransition",
                ) { showFiles ->
                    if (showFiles) FilesScreen(
                        onClose = { storagePage = StoragePage.HOME },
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
                        onOpenOffline = { overlay = "offlineCenter" },
                        onOpenDownloads = {
                            downloadRequest++
                            navigateTo(HomeTab.TRANSFER, "transfer")
                        },
                        onOpenPan115Chat = { draft ->
                            pan115ChatDraft = draft
                            overlay = "pan115Chat"
                        },
                        onOpenGuangyaMultiTransfer = { initialTab ->
                            guangyaMultiTransferReturn = ""
                            guangyaMultiTransferInitialTab = initialTab
                            overlay = "guangyaMultiTransfer"
                        },
                        pendingFolder = pendingFolder,
                        onPendingFolderConsumed = { pendingFolder = null },
                        pendingFolderTarget = pendingFolderTarget,
                        onPendingFolderTargetConsumed = { pendingFolderTarget = null },
                        pendingOpenFile = pendingOpenFile,
                        onPendingOpenFileConsumed = { pendingOpenFile = null },
                        topRequest = filesTopRequest,
                        organizeDoneSignal = organizeDoneSignal,
                        onPlayMedia = { file, parent ->
                            playerParent = parent
                            playerAudio = fileCategoryOf(file.name) == FileCategory.AUDIO
                            playerProvider = AppGraph.provider.current
                            playerAccount = com.cloud123.app.core.AccountStorage.namespace
                            playerFile = file
                        },
                        showSafeBoxEntry = safeBoxEntryVisible && AppGraph.provider.current == com.cloud123.app.core.CloudProvider.CLOUD123,
                        active = active && storagePage == StoragePage.FILES,
                    ) else StorageHome(
                        page = lastNonFilesStoragePage.value, active = active && storagePage != StoragePage.FILES, bottom = bottomClearance,
                        safeBox = safeBoxEntryVisible && AppGraph.provider.current == com.cloud123.app.core.CloudProvider.CLOUD123,
                        topRequest = storageTopRequest,
                        onFileFilter = { filter ->
                            filesVm.openFilteredView(filter)
                            storagePage = StoragePage.FILES
                        },
                        onPage = { dest ->
                            if (dest == StoragePage.FILES) filesVm.openFilteredView(null)
                            if (dest == storagePage && dest == StoragePage.HOME) storageTopRequest++
                            storagePage = dest
                        },
                        onOpen = { file ->
                            pendingOpenFile = file
                            storagePage = StoragePage.FILES
                        },
                        onPlayDirect = { file, targetProvider, targetOwner ->
                            playerParent = file.parentId.ifBlank { "0" }
                            playerAudio = fileCategoryOf(file.name) == FileCategory.AUDIO
                            playerProvider = targetProvider
                            playerAccount = targetOwner.ifBlank {
                                AppGraph.verifiedNamespace(targetProvider)
                                    ?: com.cloud123.app.core.AccountStorage.namespace
                            }
                            playerFile = file
                        },
                        onSwitchProviderAndOpen = onSwitchProviderAndOpenFile,
                        onOpenSavedTransfers = { initialTab ->
                            savedTransfersInitialTab = initialTab
                            overlay = "savedTransfers"
                        },
                        onOpenFolder = { folder ->
                            pendingFolderTarget = FolderNavigationTarget(folderId = folder.id, folderName = folder.name)
                            storagePage = StoragePage.FILES
                        },
                        onRoute = { route ->
                            when (route) {
                                "addOffline" -> overlay = "offlineCenter"
                                "addUpload", "downloads" -> {
                                    clearTransferRequests()
                                    uploadRequest = 0
                                    when (route) {
                                        "addUpload" -> addUploadRequest++
                                        else -> downloadRequest++
                                    }
                                    storagePage = StoragePage.TRANSFER
                                }
                                "pan115Chat" -> { pan115ChatDraft = ""; overlay = route }
                                "shares" -> storagePage = StoragePage.SHARES
                                "homeNav" -> { homeNavReturn = ""; overlay = "homeNavSettings" }
                                "themeSettings" -> openThemeSettings()
                                "organizeSettings" -> { organizeSettingsReturn = ""; overlay = route }
                                "sharedLink" -> { pendingSharedLink = null; sharedLinkReturnOverlay = ""; overlay = route }
                                else -> overlay = route
                            }
                        },
                    ) { targetPage ->
                        when (targetPage) {
                            StoragePage.TRANSFER -> TransferScreen(
                                serverAddress = serverAddress,
                                serverTasks = serverTasks,
                                onServerTasks = { serverTasks = it },
                                onOpenServer = ::openServerSettings,
                                offlineRequest = offlineRequest,
                                offlineAddRequest = offlineAddRequest,
                                downloadRequest = downloadRequest,
                                uploadRequest = uploadRequest,
                                addUploadRequest = addUploadRequest,
                                onRequestConsumed = { clearTransferRequests(); uploadRequest = 0 },
                                bottomClearance = bottomClearance,
                                active = page == tab && storagePage == StoragePage.TRANSFER && !overlayVisible,
                            )
                            StoragePage.SHARES -> ShareListScreen(
                                onClose = null,
                                bottomClearance = bottomClearance,
                                onOpenSharedLink = {
                                    pendingSharedLink = null
                                    sharedLinkReturnOverlay = ""
                                    overlay = "sharedLink"
                                },
                                onSendToPan115Chat = if (AppGraph.provider.current == com.cloud123.app.core.CloudProvider.PAN115) {
                                    { draft ->
                                        pan115ChatDraft = draft
                                        overlay = "pan115Chat"
                                    }
                                } else null,
                                active = page == tab && storagePage == StoragePage.SHARES,
                            )
                            else -> Unit
                        }
                    }
                }
                HomeTab.SHARES, HomeTab.TRANSFER -> Unit // legacy preferences resolve to storage
                HomeTab.MEDIA_LIBRARY -> MediaLibraryScreen(
                    bottomClearance = bottomClearance,
                    refreshKey = mediaLibraryRefresh,
                    active = page == tab,
                    lastHandledScan = handledLibraryScan,
                    onScanHandled = { handledLibraryScan = it },
                    onPlayMedia = { file, parent ->
                        playerParent = parent
                        playerAudio = fileCategoryOf(file.name) == FileCategory.AUDIO
                        playerProvider = AppGraph.provider.current
                        playerAccount = com.cloud123.app.core.AccountStorage.namespace
                        playerFile = file
                    },
                    onOpenFolder = { folder ->
                        mediaImmersive = false
                        pendingFolder = folder
                        navigateTo(HomeTab.FILES, "files")
                    },
                    onOpenOrganize = {
                        organizeSettingsReturn = ""
                        overlay = "organizeSettings"
                        mediaLibraryRefresh++
                    },
                    onImmersiveChange = { if (page == tab) mediaImmersive = it },
                )
                HomeTab.RESOURCES -> ResourceLibraryScreen(
                    pluginOpen = pluginOpen,
                    onPluginOpen = { pluginOpen = it },
                    bottomClearance = bottomClearance,
                    onMagnetPlayback = { item, manual ->
                        if (tab == HomeTab.RESOURCES && magnetRequest == null) magnetRequest = MagnetRequest(item, manual)
                    },
                    onPlayShared = { playlist ->
                        sharedPlaylist = playlist
                    },
                    onOpenTransfer = { target ->
                        if (target == AppGraph.provider.current) {
                            offlineRequest += 1
                            navigateTo(HomeTab.TRANSFER, "transfer")
                        } else {
                            android.widget.Toast.makeText(
                                mainContext,
                                "已提交到${target.displayName}离线下载，切换网盘后可查看进度",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                )
                HomeTab.MINE -> MineScreen(
                    bottomClearance = bottomClearance,
                    onLogout = onLogout,
                    onOpenTrash = { overlay = "trash" },
                    onOpenSettings = { overlay = "settings" },
                    onOpenTheme = { openThemeSettings() },
                    onOpenAccount = {
                        accountReturn = ""
                        overlay = "account"
                    },
                    onOpenGuangyaMultiTransfer = {
                        guangyaMultiTransferReturn = ""
                        guangyaMultiTransferInitialTab = 0
                        overlay = "guangyaMultiTransfer"
                    },
                    onOpenStorageCleanup = { overlay = "storageCleanup" },
                    onOpenShares = { navigateTo(HomeTab.SHARES, "shares") },
                    onOpenSharedLink = { overlay = "sharedLink" },
                    onOpenOrganize = {
                        organizeSettingsReturn = ""
                        overlay = "organizeSettings"
                    },
                    onOpenOrganizeRestore = { overlay = "organizeRestore" },
                    onOpenBackup = { overlay = "backup" },
                    serverConfigured = serverAddress.isNotBlank(),
                    onOpenServer = ::openServerSettings,
                    onOpenDevices = {
                        devicesReturn = ""
                        overlay = "devices"
                    },
                    onOpenMount = {
                        mountReturn = ""
                        overlay = "mount"
                    },
                    onOpenFavorites = { overlay = "favorites" },
                    onOpenTags = { overlay = "tags" },
                    onOpenPlaybackSettings = {
                        playbackReturn = ""
                        overlay = "playbackSettings"
                    },
                    onOpenPlaybackHistory = { overlay = "playbackHistory" },
                    onOpenMusic = { overlay = "music" },
                    onOpenZy = {
                        zyReturn = ""
                        overlay = "zy"
                    },
                    onOpenCommunity = { overlay = "community" },
                    onOpenPan115Chat = {
                        pan115ChatDraft = ""
                        overlay = "pan115Chat"
                    },
                    active = active,
                )
            }
                }
            }
        }

        val selectTab: (HomeTab) -> Unit = { next ->
            if (next == tab) {
                if (next == HomeTab.FILES) {
                    if (storagePage == StoragePage.HOME) storageTopRequest++ else storagePage = StoragePage.HOME
                }
            } else {
                onTabIdChange(next.id)
            }
        }
        val toggleFiles: () -> Unit = {
            safeBoxEntryVisible = DisplayPrefs.setSafeBoxEntryVisible(context, !safeBoxEntryVisible)
        }
        AnimatedVisibility(
            visible = showDock && side,
            enter = slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(140)),
        ) {
            HomeNavigationBar(visibleTabs, tab, selectTab, toggleFiles, backdrop, railWidth = railWidth)
        }
        AnimatedVisibility(
            visible = showDock,
            enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter).then(pageInset),
        ) {
            Column(
                modifier = Modifier
                    .dockScrim()
                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }
                    .then(if (side) Modifier.navigationBarsPadding() else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                com.cloud123.app.ui.music.MusicBar(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
                if (!side) HomeNavigationBar(visibleTabs, tab, selectTab, toggleFiles, backdrop)
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = overlayVisible && !playerActive && archiveFile == null) {
        if (overlay == "sharedLink") {
            overlay = sharedLinkReturnOverlay
            sharedLinkReturnOverlay = ""
            pendingSharedLink = null
        } else if (overlay == "tokenManager") {
            overlay = tokenManagerReturn
            tokenManagerReturn = ""
            tokenManagerProviderId = ""
        } else if (overlay == "guangyaTokenManager") {
            overlay = guangyaTokenManagerReturn
            guangyaTokenManagerReturn = ""
        } else if (overlay == "guangyaMultiTransfer") {
            overlay = guangyaMultiTransferReturn
            guangyaMultiTransferReturn = ""
            guangyaMultiTransferInitialTab = 0
        } else {
            if (overlay == "community") pendingCommunityQuery = ""
            overlay = when (overlay) {
                "password", "changePhone" -> "account"
                "homeNavSettings" -> homeNavReturn
                "themeSettings" -> themeReturn
                "settingsBackup", "renamePresets", "embySettings", "cloudDriveSettings", "about" -> "settings"
                "provider123Settings", "providerGuangyaSettings", "providerPan115Settings", "providerBaiduSettings", "providerPikPakSettings", "providerQuarkSettings" -> "cloudDriveSettings"
                "playbackSettings" -> playbackReturn
                "organizeSettings" -> {
                    mediaLibraryRefresh++
                    organizeSettingsReturn
                }
                "account" -> accountReturn
                "devices" -> devicesReturn
                "yunheServer" -> serverReturn
                "mount" -> mountReturn
                "zy" -> zyReturn
                else -> ""
            }
        }
    }
    overlayContent()

    AnimatedVisibility(
        visible = archiveFile != null,
        enter = detailEnterTransition,
        exit = detailExitTransition,
        modifier = Modifier.fillMaxSize(),
    ) {
        val targetArchive = archiveFile ?: lastArchiveFile
        if (targetArchive != null) {
            Box(
                Modifier
                    .detailOverlaySurface(MiuixTheme.colorScheme.background)
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            ) {
                ArchiveScreen(file = targetArchive, onClose = {
                    archiveFile = null
                    filesRefresh++
                })
            }
        }
    }

    val playerBackdropAlpha by animateFloatAsState(
        targetValue = if (playerActive) 1f else 0f,
        animationSpec = tween(durationMillis = if (playerActive) 200 else 160, easing = FastOutSlowInEasing),
        label = "playerBackdropAlpha",
    )
    if (playerActive || playerBackdropAlpha > 0.01f) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = playerBackdropAlpha }
                .background(androidx.compose.ui.graphics.Color.Black)
                .then(if (playerActive) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } } else Modifier),
        ) {
            val playlist = sharedPlaylist
            val currentFile = playerFile
            if (playlist != null) {
                LaunchedEffect(playlist) { com.cloud123.app.data.music.MusicDeck.pause() }
                PlayerScreen(
                    initial = playlist.initial,
                    parentId = "",
                    audioOnly = false,
                    sharedPlaylist = playlist,
                    onClose = { sharedPlaylist = null },
                )
            } else if (currentFile != null) {
                LaunchedEffect(currentFile.id, playerProvider, playerAccount) { com.cloud123.app.data.music.MusicDeck.pause() }
                PlayerScreen(
                    initial = currentFile,
                    parentId = playerParent,
                    audioOnly = playerAudio,
                    provider = playerProvider,
                    account = playerAccount,
                    onClose = { playerFile = null },
                )
            }
        }
    }

    AnimatedVisibility(
        visible = magnetRequest != null,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
    ) {
        magnetRequest?.let { request ->
            MagnetPlaybackOverlay(request, onClose = { magnetRequest = null })
        }
    }
    }

    var cachedSharedUploadCount by remember { mutableIntStateOf(0) }
    if (sharedUploadUris.isNotEmpty()) cachedSharedUploadCount = sharedUploadUris.size
    top.yukonga.miuix.kmp.overlay.OverlayDialog(
        show = sharedUploadUris.isNotEmpty(),
        title = "上传其他应用分享的文件？",
        onDismissRequest = ::dismissSharedUploads,
    ) {
        val displayCount = if (sharedUploadUris.isNotEmpty()) sharedUploadUris.size else cachedSharedUploadCount
        Column(Modifier.fillMaxWidth()) {
            Text(
                "收到 $displayCount 个文件 URI。确认后会将文件上传到 ${AppGraph.provider.current.displayName}根目录；临时分享授权可能无法在应用重启后续传。",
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
