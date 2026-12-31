package com.cloud123.app.ui.player

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import android.app.Activity
import android.app.PictureInPictureParams
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Rational
import android.view.View
import android.util.TypedValue
import android.view.WindowManager
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cloud123.app.core.OnlineSubtitlePrefs
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.data.CachedOnlineSubtitle
import com.cloud123.app.data.DlnaCaster
import com.cloud123.app.data.DlnaDevice
import com.cloud123.app.data.ExtractedSubtitleEntry
import com.cloud123.app.data.OnlineSubtitleCache
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.data.OnlineSubtitleDownloadResult
import com.cloud123.app.data.OnlineSubtitleService
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.text.TextOutput
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import com.cloud123.app.data.PlaybackProgress
import com.cloud123.app.data.playbackFileIdentity
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AiSubtitlePrefs
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.PlayMode
import com.cloud123.app.core.PlayerCacheLevel
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerOrientation
import com.cloud123.app.core.PlayerSettings
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.AiSubtitleCache
import com.cloud123.app.data.AiSubtitleTranslator
import com.cloud123.app.data.AiTranslationOptions
import com.cloud123.app.data.MediaSource
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.MediaSourceRepository
import com.cloud123.app.data.PlaybackRecord
import com.cloud123.app.data.SubtitleCleaner
import com.cloud123.app.data.TimedSubtitleCue
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.kt.withAssSupport as withAssRenderersSupport
import io.github.peerless2012.ass.media.kt.withAssSupport as withAssSubtitleSupport
import kotlin.math.abs
import kotlin.math.roundToInt

// Photo and video overlays need the same contrast in both appearance modes.
internal val MediaBackground: Color @Composable get() = MiuixTheme.colorScheme.windowDimming.copy(alpha = 1f)
internal val MediaText: Color @Composable get() = MiuixTheme.colorScheme.onPrimary
internal val MediaTextSecondary: Color @Composable get() = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.702f)
internal val MediaOverlay: Color @Composable get() = MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.4f)
internal val MediaScrim: Color @Composable get() = MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.651f)
internal val MediaTrack: Color @Composable get() = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.302f)
internal val MediaBuffered: Color @Composable get() = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.502f)
internal val MediaSegmentIntro: Color @Composable get() = MiuixTheme.colorScheme.error.copy(alpha = 0.502f)
internal val MediaSegmentOutro: Color @Composable get() = MiuixTheme.colorScheme.primary.copy(alpha = 0.502f)
internal val MediaMarkIntro: Color @Composable get() = MiuixTheme.colorScheme.error
internal val MediaMarkOutro: Color @Composable get() = MiuixTheme.colorScheme.primary

private const val DOUBLE_TAP_WINDOW_MS = 280L
private const val HUD_HIDE_MS = 700L
private const val AUTO_NEXT_SECONDS = 5
private const val TOUCH_SLOP = 12f

@androidx.compose.runtime.Stable
private class PlayerFileState(
    initialRecord: PlaybackRecord,
    initialDisableSubtitle: Boolean,
) {
    var activePikPakUri by mutableStateOf<String?>(null)
    var candidateIndex by mutableIntStateOf(0)
    var activeCandidateUrl by mutableStateOf<String?>(null)
    var activeBaiduUaOverride by mutableStateOf<String?>(null)
    var dvProfile by mutableStateOf(DolbyVisionProfile.NONE)
    var dvHasDecoder by mutableStateOf(true)
    var dvCorrectionEnabled by mutableStateOf(true)
    var dvColorSpace by mutableIntStateOf(C.COLOR_SPACE_BT2020)
    var dvColorRange by mutableIntStateOf(C.COLOR_RANGE_FULL)
    var dvDecodedKey by mutableStateOf("")
    var dvShaderAppliedKey by mutableStateOf("")
    var resumeText by mutableStateOf<String>("")
    var autoNextCountdown by mutableIntStateOf(0)
    var autoNextCancelled by mutableStateOf<Boolean>(false)
    var speedBeforeHold by mutableStateOf<Float?>(null)
    var hudHideJob by mutableStateOf<Job?>(null)
    var rippleHideJob by mutableStateOf<Job?>(null)
    var lifecyclePaused by mutableStateOf<Boolean>(false)
    var resumeAfterLifecyclePause by mutableStateOf<Boolean>(false)
    var resolveAttempt by mutableIntStateOf(0)
    var manualScale by mutableFloatStateOf(1f)
    var manualOffsetX by mutableFloatStateOf(0f)
    var manualOffsetY by mutableFloatStateOf(0f)
    var pendingReloadPositionMs by mutableStateOf<Long?>(null)
    var localSubtitles by mutableStateOf<List<PanFile>>(emptyList())
    var onlineSubtitles by mutableStateOf<List<PanFile>>(emptyList())
    var onlineCacheLoaded by mutableStateOf<Boolean>(false)
    var pendingSelectSubtitleId by mutableStateOf<String?>(null)
    var pendingSelectSubtitleLabel by mutableStateOf<String?>(null)
    var introAutoSkipped by mutableStateOf<Boolean>(false)
    var outroAutoSkipped by mutableStateOf<Boolean>(false)
    var subhdDownloadCandidate by mutableStateOf<OnlineSubtitleCandidate?>(null)
    var onlineSearchJob by mutableStateOf<Job?>(null)
    var onlineDownloadJob by mutableStateOf<Job?>(null)
    var aiTranslationMap by mutableStateOf<Map<String, String>>(emptyMap())
    var aiStatusText by mutableStateOf<String>("")
    var aiFailedSignature by mutableStateOf<String>("")
    var aiPretranslating by mutableStateOf<Boolean>(false)
    var aiPretranslateJob by mutableStateOf<Job?>(null)
    var activeExternalCues by mutableStateOf<List<TimedSubtitleCue>>(emptyList())
    var disableSubtitleForFile by mutableStateOf<Boolean>(initialDisableSubtitle)
    var lastStored by mutableStateOf<PlaybackRecord>(initialRecord)
    var lastTapAt by mutableLongStateOf(0L)
    var pendingTap by mutableStateOf<Job?>(null)
}

@androidx.compose.runtime.Stable
private class PlayerSessionState(
    initialInPipMode: Boolean,
) {
    var rippleZone by mutableIntStateOf(0)
    var rippleText by mutableStateOf<String>("")
    var noticeText by mutableStateOf<String>("")
    var sleepMinutes by mutableIntStateOf(0)
    var sleepEndAfterEpisode by mutableStateOf<Boolean>(false)
    var sleepJob by mutableStateOf<Job?>(null)
    var manualZoomEnabled by mutableStateOf<Boolean>(false)
    var manualOrientationOverride by mutableStateOf<Boolean>(false)
    var castSessionGeneration by mutableIntStateOf(0)
    var castScanJob by mutableStateOf<Job?>(null)
    var castPollJob by mutableStateOf<Job?>(null)
    var isInPipMode by mutableStateOf<Boolean>(initialInPipMode)
    var progressAlways by mutableStateOf<Boolean>(PlayerSettings.progressAlways)
    var showCenterSeekButtons by mutableStateOf<Boolean>(PlayerSettings.showCenterSeekButtons)
    var autoSkipIntro by mutableStateOf<Boolean>(PlayerSettings.autoSkipIntro)
    var autoSkipOutro by mutableStateOf<Boolean>(PlayerSettings.autoSkipOutro)
    var subtitleFontSize by mutableIntStateOf(PlayerSettings.subtitleFontSize)
    var subtitlePosition by mutableIntStateOf(PlayerSettings.subtitlePosition)
    var subtitleDelay by mutableIntStateOf(PlayerSettings.subtitleDelayMs)
    var subtitleBackdrop by mutableStateOf<Boolean>(PlayerSettings.subtitleBackdrop)
    var preferredSubtitleLang by mutableStateOf<PlayerLanguage>(PlayerSettings.subtitleLang)
    var rememberSubtitle by mutableStateOf<Boolean>(PlayerSettings.rememberSubtitle)
    var rememberAudio by mutableStateOf<Boolean>(PlayerSettings.rememberAudioTrack)
    var aiSubtitleEnabled by mutableStateOf<Boolean>(PlayerSettings.aiSubtitleEnabled)
    var aiSubtitleBilingual by mutableStateOf<Boolean>(PlayerSettings.aiSubtitleBilingual)
    var aiSubtitleRemoveFillers by mutableStateOf<Boolean>(PlayerSettings.aiSubtitleRemoveFillers)
    var aiSubtitleRemoveSdh by mutableStateOf<Boolean>(PlayerSettings.aiSubtitleRemoveSdh)
    var aiSubtitleTargetLang by mutableStateOf<PlayerLanguage>(PlayerSettings.aiSubtitleTargetLang)
    var resolutionLabel by mutableStateOf<String>("")
    var mediaChips by mutableStateOf<List<String>>(emptyList())
    var clockText by mutableStateOf<String>("")
    var batteryPercent by mutableIntStateOf(-1)
    var batteryCharging by mutableStateOf<Boolean>(false)
    var panMode by mutableIntStateOf(0)
    var panStartX by mutableFloatStateOf(0f)
    var seekBase by mutableLongStateOf(0L)
    var seekTarget by mutableLongStateOf(0L)
    var startBrightness by mutableFloatStateOf(0.5f)
    var startVolume by mutableFloatStateOf(0.5f)
    var lastTapZone by mutableIntStateOf(0)
    var panAreaWidth by mutableFloatStateOf(0f)
    var panAreaHeight by mutableFloatStateOf(0f)
}

/**
 * 播放页入口：外层只负责剧集切换，播放内核与全部 UI 由 PlayerRuntime 承担。
 * 与鸿蒙端 VideoPlayPage 同构：单击切控制层、双击分区快进退、竖滑亮度/音量、
 * 横滑定位、长按 2x；控制层与侧边面板分层，锁定后只留退出与解锁。
 */
@Composable
fun PlayerScreen(
    initial: PanFile,
    parentId: String,
    onClose: () -> Unit,
    audioOnly: Boolean = false,
    provider: CloudProvider = AppGraph.provider.current,
    account: String = com.cloud123.app.core.AccountStorage.namespace,
    prepared: MediaSource? = null,
    sharedPlaylist: com.cloud123.app.data.SharedPlaybackPlaylist? = null,
    onStartup: (Boolean) -> Unit = {},
) {
    var current by remember(initial.id, provider, account) { mutableStateOf(initial) }
    PlayerRuntime(
        file = current,
        providerNow = provider,
        account = account,
        prepared = prepared?.takeIf { current.id == initial.id },
        sharedPlaylist = sharedPlaylist,
        onStartup = onStartup,
        parentId = parentId,
        audioOnly = audioOnly,
        onClose = onClose,
        onSwitchFile = { current = it },
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerRuntime(
    file: PanFile,
    providerNow: CloudProvider,
    account: String,
    prepared: MediaSource?,
    sharedPlaylist: com.cloud123.app.data.SharedPlaybackPlaylist?,
    onStartup: (Boolean) -> Unit,
    parentId: String,
    audioOnly: Boolean,
    onClose: () -> Unit,
    onSwitchFile: (PanFile) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findPlayerActivity() }
    val scope = rememberCoroutineScope()
    val fileIdentity = remember(file.id, file.etag, file.size, file.modifiedAt) { playbackFileIdentity(file) }
    val ui = remember(fileIdentity) { PlayerUi() }

    var source by remember(fileIdentity) { mutableStateOf<MediaSource?>(null) }
    var episodes by remember(fileIdentity) { mutableStateOf<List<PanFile>>(emptyList()) }
    var episodeIndex by remember(fileIdentity) { mutableIntStateOf(-1) }
    var player by remember(fileIdentity) { mutableStateOf<ExoPlayer?>(null) }
    var playerView by remember(fileIdentity) { mutableStateOf<PlayerView?>(null) }
    var subtitleView by remember(fileIdentity) { mutableStateOf<SubtitleView?>(null) }
    var assHandler by remember(fileIdentity) { mutableStateOf<AssHandler?>(null) }
    LaunchedEffect(fileIdentity, player, playerView, audioOnly, account, sharedPlaylist) {
        val engine = player ?: return@LaunchedEffect
        val view = playerView ?: return@LaunchedEffect
        if (audioOnly || sharedPlaylist != null) return@LaunchedEffect
        var attempts = 0
        var saved = false
        while (!saved && attempts < 4) {
            kotlinx.coroutines.delay(1300)
            if (engine.isPlaying && engine.videoSize.width > 0) {
                attempts++
                com.cloud123.app.ui.components.capturePlaybackCover(context.applicationContext, account, file, view.videoSurfaceView) { saved = it }
            }
        }
    }
    val playbackStore = remember(account) { AppGraph.playbackFor(account) }
    var record by remember(fileIdentity, sharedPlaylist) {
        mutableStateOf(
            if (sharedPlaylist != null) PlaybackRecord(
                etag = file.etag.ifEmpty { file.id },
                fileId = file.id,
                name = file.name,
                parentId = parentId,
                size = file.size,
            ) else playbackStore.load(file.etag.ifEmpty { file.id }),
        )
    }
    val ss = remember { PlayerSessionState(initialInPipMode = activity?.isInPictureInPictureMode == true) }
    val fs = remember(fileIdentity) { PlayerFileState(initialRecord = record, initialDisableSubtitle = record.subtitlesDisabled) }
    var menu by remember { mutableStateOf(PlayerMenu.NONE) }
    var locked by remember { mutableStateOf(false) }
    var controlsVisible by remember(fileIdentity) { mutableStateOf(true) }
    var hud by remember(fileIdentity) { mutableStateOf(HudState()) }
    DisposableEffect(fileIdentity) {
        onDispose {
            fs.hudHideJob?.cancel()
            fs.rippleHideJob?.cancel()
        }
    }
    var playMode by remember { mutableStateOf(PlayerSettings.playMode) }
    var fillMode by remember { mutableStateOf(PlayerSettings.fillMode) }
    var aspectRatio by remember { mutableStateOf(PlayerSettings.aspectRatio) }
    var castState by remember { mutableStateOf(CastPanelState()) }
    val latestCastState by rememberUpdatedState(castState)
    DisposableEffect(fileIdentity) {
        onDispose {
            ss.castSessionGeneration += 1
            ss.castScanJob?.cancel()
            ss.castPollJob?.cancel()
        }
    }
    var hwdec by remember { mutableStateOf(PlayerSettings.hwdec) }
    var ffmpegAudioPrefer by remember { mutableStateOf(PlayerSettings.ffmpegAudioPrefer) }
    var stereoDownmix by remember { mutableStateOf(PlayerSettings.stereoDownmix) }
    var audioBoost by remember { mutableIntStateOf(PlayerSettings.audioBoost) }
    // 片头/片尾自动跳过分别生效，不再合并成一个开关。
    // 自动跳只跳一次：手动拖回片头/片尾段内不再立刻被跳走（重播时重置）。
    val subtitleClock = remember { SubtitleClock(ss.subtitleDelay) }
    val speedMeter = remember(fileIdentity) { RealtimeSpeedMeter() }
    val aiConfigRevision = AiSubtitlePrefs.revision
    val aiSubtitleConfig = remember(aiConfigRevision) { AiSubtitlePrefs.load() }
    val onlineConfigRevision = OnlineSubtitlePrefs.revision
    val onlineSubtitleConfig = remember(onlineConfigRevision) { OnlineSubtitlePrefs.load() }
    val aiFileKey = remember(fileIdentity) { fileIdentity.etag.ifBlank { fileIdentity.fileId } }
    val pikpakAuthState by AppGraph.pikpakAuth.state.collectAsStateWithLifecycle()
    val isPikPakLoggedIn = pikpakAuthState is com.cloud123.app.auth.AuthState.LoggedIn
    val pikpakSubtitleAvailable = remember(fileIdentity, isPikPakLoggedIn) {
        com.cloud123.app.data.pikpak.PikPakFileBackend.canQueryCloudSubtitles(
            provider = providerNow,
            pikpakLoggedIn = isPikPakLoggedIn,
            etag = fileIdentity.etag,
            fileId = fileIdentity.fileId,
        )
    }
    var onlineSearchState by remember(fileIdentity) {
        mutableStateOf(
            OnlineSubtitlePanelState(
                query = OnlineSubtitleService.defaultQueryFromFileName(file.name),
                thunderEnabled = onlineSubtitleConfig.thunderEnabled,
                subhdEnabled = onlineSubtitleConfig.subhdEnabled,
                assrtEnabled = onlineSubtitleConfig.assrtEnabled,
                assrtConfigured = onlineSubtitleConfig.isAssrtConfigured,
                pikpakAvailable = pikpakSubtitleAvailable,
            ),
        )
    }
    LaunchedEffect(onlineConfigRevision, fileIdentity, pikpakSubtitleAvailable) {
        onlineSearchState = onlineSearchState.copy(
            thunderEnabled = onlineSubtitleConfig.thunderEnabled,
            subhdEnabled = onlineSubtitleConfig.subhdEnabled,
            assrtEnabled = onlineSubtitleConfig.assrtEnabled,
            assrtConfigured = onlineSubtitleConfig.isAssrtConfigured,
            pikpakAvailable = pikpakSubtitleAvailable,
        )
    }
    LaunchedEffect(fileIdentity, aiFileKey) {
        val cached = OnlineSubtitleCache.loadForVideo(context, aiFileKey)
        fs.onlineSubtitles = cached.map { it.toPanFile() }
        fs.onlineCacheLoaded = true
    }
    DisposableEffect(fileIdentity) {
        onDispose {
            fs.aiPretranslateJob?.cancel()
            fs.onlineSearchJob?.cancel()
            fs.onlineDownloadJob?.cancel()
        }
    }
    val libraryItem = remember(fileIdentity, account, sharedPlaylist) {
        if (sharedPlaylist != null || account.isBlank() || account == "guest") return@remember null
        runCatching {
            AppGraph.mediaLibraryStoreFor(account).load().firstOrNull { item ->
                item.files.any { it.id == file.id } || (item.folderId.isNotEmpty() && item.folderId == file.parentId)
            }
        }.getOrNull()
    }
    val sourceBadge = if (sharedPlaylist != null) "享" else providerNow.shortLabel.take(1)
    val sourceLabel = remember(libraryItem, providerNow, sharedPlaylist) {
        sharedPlaylist?.title?.takeIf { it.isNotBlank() }
            ?: libraryItem?.title?.takeIf { it.isNotBlank() }
            ?: providerNow.displayName
    }
    val mediaDisplayTitle = remember(file.name, libraryItem) {
        val clean = MediaSourceRepository.episodeDisplayName(file.name).ifBlank { file.name }
        if (libraryItem != null && libraryItem.title.isNotBlank() && libraryItem.mediaType != "tv") {
            libraryItem.title
        } else {
            clean
        }
    }

    LaunchedEffect(Unit) {
        val formatter = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        while (isActive) {
            ss.clockText = formatter.format(java.util.Date())
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            if (batteryIntent != null) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                if (level >= 0) ss.batteryPercent = ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
                val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                ss.batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
            delay(30_000L)
        }
    }

    LaunchedEffect(ui.error) {
        if (ui.error.isNotBlank()) onStartup(false)
    }

    // ===== 取源 =====
    LaunchedEffect(fileIdentity, fs.resolveAttempt) {
        ui.reset()
        fs.candidateIndex = 0
        fs.activeCandidateUrl = null
        fs.activeBaiduUaOverride = null
        fs.dvProfile = DolbyVisionProfile.NONE
        fs.dvHasDecoder = true
        fs.dvCorrectionEnabled = true
        fs.dvColorSpace = C.COLOR_SPACE_BT2020
        fs.dvColorRange = C.COLOR_RANGE_FULL
        fs.dvDecodedKey = ""
        fs.dvShaderAppliedKey = ""
        ss.rippleZone = 0
        ss.rippleText = ""
        runCatching {
            when {
                sharedPlaylist != null -> sharedPlaylist.resolve(file, refresh = fs.resolveAttempt > 0)
                prepared != null && fs.resolveAttempt == 0 -> prepared
                else -> MediaSourceRepository.resolve(file, parentId, providerNow)
            }
        }
            .onSuccess {
                source = it
                episodes = it.episodes.ifEmpty { listOf(file) }
                episodeIndex = it.episodeIndex.takeIf { index -> index >= 0 } ?: 0
            }
            .onFailure {
                if (it is CancellationException) throw it
                ui.loading = false
                ui.error = if (sharedPlaylist != null) {
                    com.cloud123.app.data.sharedFailureReason(it).ifBlank { "未找到可播放直链" }
                } else {
                    it.message ?: "未找到可播放直链"
                }
            }
    }

    val progress = remember(fileIdentity, source) {
        PlaybackProgress(
            record,
            skipIntroAtStart = PlayerSettings.autoSkipIntro && PlayerSettings.immediateSkipIntro,
        )
    }
    fun saveProgress(engine: ExoPlayer, explicitSeek: Boolean = false, completionOnly: Boolean = false) {
        if (sharedPlaylist != null) return
        val next = progress.snapshot(
            record, engine.currentPosition, engine.duration, PlayerSettings.completionPercent,
            ready = engine.playbackState == Player.STATE_READY || engine.isPlaying,
            ended = engine.playbackState == Player.STATE_ENDED, explicitSeek = explicitSeek,
        )
        if (completionOnly && next.finished == record.finished) return
        // 即使还没有播放，也可能刚改过片头片尾标记或字幕开关。
        if (next === record && record == fs.lastStored && fs.disableSubtitleForFile == record.subtitlesDisabled) return
        record = next.copy(fileId = file.id, name = file.name, parentId = parentId.ifEmpty { file.parentId },
            size = file.size, subtitlesDisabled = fs.disableSubtitleForFile)
        if (playbackStore.save(record)) fs.lastStored = record
        else ss.noticeText = playbackStore.storageError.ifBlank { "播放记录未保存，原有数据已保留" }
    }

    // ===== 播放内核 =====
    LaunchedEffect(fileIdentity, source, fs.candidateIndex, fs.activeCandidateUrl, fs.activeBaiduUaOverride, fs.onlineCacheLoaded, playerView, subtitleView, hwdec, ffmpegAudioPrefer, stereoDownmix, audioBoost) {
        val src = source ?: return@LaunchedEffect
        if (!fs.onlineCacheLoaded) return@LaunchedEffect
        if (!audioOnly && (playerView == null || subtitleView == null)) return@LaunchedEffect
        ui.loading = true
        val attempts = MediaSourceRepository.buildPlaybackAttempts(src.allUrls(), providerNow)
        val attemptIndex = fs.candidateIndex.coerceIn(0, (attempts.size - 1).coerceAtLeast(0))
        val activeAttempt = attempts.getOrNull(attemptIndex) ?: com.cloud123.app.data.PlaybackAttempt(src.url)
        val isHlsAttempt = MediaSourceRepository.isHlsUrl(activeAttempt.url)
        val reloadPos = fs.pendingReloadPositionMs?.also { fs.pendingReloadPositionMs = null }
        val startMs = reloadPos ?: progress.startMs
        val extSubtitles = src.subtitles + fs.localSubtitles + fs.onlineSubtitles
        // 选择和关闭音轨本身也会触发 onTracksChanged。只在各类轨道首次就绪时自动选择。
        var audioInitialized = false
        var subtitleInitialized = false
        val built = try {
            buildPlayer(
                context = context,
                providerNow = providerNow,
                subtitleView = if (audioOnly) null else subtitleView,
                file = file,
                ui = ui,
                hwdec = hwdec,
                ffmpegAudioPrefer = ffmpegAudioPrefer,
                stereoDownmix = stereoDownmix,
                audioBoostPercent = audioBoost,
                cacheLevel = PlayerSettings.cacheLevel,
                subtitles = extSubtitles,
                subtitleClock = subtitleClock,
                speedMeter = speedMeter,
                fallbackUrl = activeAttempt.url,
                isHlsStream = isHlsAttempt,
                baiduUserAgentOverride = activeAttempt.baiduUserAgentOverride,
                requestHeaders = src.requestHeaders,
                onPlaybackError = { error, currentPosMs ->
                    if (providerNow == com.cloud123.app.core.CloudProvider.BAIDU) {
                        recordBaiduPlaybackDiagnostic(context, activeAttempt, error, attemptIndex, attempts.size)
                    }
                    val canRefreshShared = sharedPlaylist != null && fs.resolveAttempt == 0 &&
                        (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
                    if (canRefreshShared) {
                        if (currentPosMs > 0L) fs.pendingReloadPositionMs = currentPosMs
                        ui.error = ""
                        ui.loading = true
                        ui.buffering = false
                        ss.noticeText = "分享播放地址异常，正在刷新播放线路…"
                        fs.resolveAttempt += 1
                        true
                    } else {
                        val canAdvance = MediaSourceRepository.isRetryablePlaybackErrorCode(error.errorCode) &&
                            attemptIndex + 1 < attempts.size
                        if (canAdvance) {
                            val next = attempts[attemptIndex + 1]
                            if (currentPosMs > 0L) fs.pendingReloadPositionMs = currentPosMs
                            ui.error = ""
                            ui.loading = true
                            ui.buffering = false
                            ss.noticeText = if (MediaSourceRepository.isHlsUrl(next.url) && !isHlsAttempt) {
                                "原画线路不可用，正在切换云端流畅流…"
                            } else {
                                "当前线路不可用，正在切换备用播放源 (${attemptIndex + 2}/${attempts.size})…"
                            }
                            fs.candidateIndex = attemptIndex + 1
                            fs.activeCandidateUrl = next.url
                            fs.activeBaiduUaOverride = next.baiduUserAgentOverride
                            true
                        } else {
                            false
                        }
                    }
                },
                onReady = {
                    onStartup(true)
                    if (ss.noticeText.startsWith("当前线路不可用") || ss.noticeText.startsWith("原画线路不可用")) {
                        ss.noticeText = ""
                    }
                },
                onVideoFormatDetected = { profile, hasDv, colorSpace, colorRange ->
                    fs.dvProfile = profile
                    fs.dvHasDecoder = hasDv
                    if (colorSpace > 0) fs.dvColorSpace = colorSpace
                    if (colorRange > 0) fs.dvColorRange = colorRange
                },
                onEnded = {
                    player?.let { saveProgress(it) }
                    fs.autoNextCancelled = ss.sleepEndAfterEpisode
                    ss.sleepEndAfterEpisode = false
                },
                onVideoSize = { width, height ->
                    if (!ss.manualOrientationOverride && PlayerSettings.orientation == PlayerOrientation.AUTO && ui.videoWidth > 0) {
                        applyAutoOrientation(activity, width, height)
                    }
                },
                onTracksChanged = { tracks ->
                    val currentExternals = (source?.subtitles ?: src.subtitles) + fs.localSubtitles + fs.onlineSubtitles
                    applyTrackState(ui, tracks, currentExternals)
                    ss.resolutionLabel = resolutionLabelOf(ui)
                    ss.mediaChips = mediaChipsOf(ui, hwdec)
                    val targetSubId = fs.pendingSelectSubtitleId
                    val targetSubLabel = fs.pendingSelectSubtitleLabel
                    if (targetSubId != null || targetSubLabel != null) {
                        val importedMatch = findTargetSubtitleTrack(ui.subtitleTracks, targetSubId, targetSubLabel)
                        if (importedMatch != null && selectTrack(player, importedMatch)) {
                            fs.pendingSelectSubtitleId = null
                            fs.pendingSelectSubtitleLabel = null
                            subtitleInitialized = true
                        }
                    } else if (!subtitleInitialized && ui.subtitleTracks.isNotEmpty()) {
                        subtitleInitialized = true
                        if (fs.disableSubtitleForFile) disableSubtitle(player)
                        else autoSelectSubtitle(player, ui, currentExternals, ss.preferredSubtitleLang, file.name, fs.onlineSubtitles)
                    }
                    if (!audioInitialized && ui.audioTracks.isNotEmpty()) {
                        audioInitialized = true
                        autoSelectAudio(player, ui, PlayerSettings.audioLang)
                    }
                },
                onCues = { lines -> ui.cues = lines },
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            recordPikPakPlaybackDiagnostic(context, providerNow, "buildPlayer", error)
            ui.loading = false
            ui.error = error.message ?: "播放器初始化失败"
            return@LaunchedEffect
        }
        val engine = built.player
        val sessionUri = built.pikpakSession?.uri
        try {
            assHandler = built.assHandler
            fs.activePikPakUri = sessionUri
            fs.dvShaderAppliedKey = ""
            player = engine
            val defaultSubId = if (!fs.disableSubtitleForFile) fs.onlineSubtitles.lastOrNull()?.id else null
            val item = buildMediaItem(
                src,
                extSubtitles,
                defaultSubtitleId = defaultSubId,
                overrideVideoUri = sessionUri ?: activeAttempt.url,
                cacheKey = if (sharedPlaylist != null || src.requestHeaders.isNotEmpty()) null else playbackCacheKey(file, account),
                fallbackName = file.name,
            )
            if (defaultSubId != null) {
                engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            }
            engine.setMediaItem(item, startMs)
            engine.prepare()
            engine.playWhenReady = true
            if (startMs > 0 && reloadPos == null) {
                fs.resumeText = "已从上次位置继续播放"
                scope.launch { delay(3600); fs.resumeText = "" }
            }
            awaitCancellation()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            recordPikPakPlaybackDiagnostic(context, providerNow, "preparePlayer", error)
            ui.loading = false
            ui.buffering = false
            ui.error = error.message ?: "播放器初始化失败"
        } finally {
            runCatching { saveProgress(engine) }
            if (player === engine) player = null
            if (fs.activePikPakUri == sessionUri) fs.activePikPakUri = null
            runCatching { engine.release() }
            runCatching { built.cacheUse?.close() }
            runCatching { built.pikpakSession?.close() }
            runCatching { built.assHandler?.release() }
            if (assHandler === built.assHandler) assHandler = null
        }
    }

    // 杜比视界 Profile 5 无原生 DV 解码器时动态挂载 IPTPQc2 → BT.709 GPU 色彩校正；有硬解时保持直通。
    LaunchedEffect(player, fs.dvProfile, fs.dvHasDecoder, fs.dvCorrectionEnabled, fs.dvColorSpace, fs.dvColorRange) {
        val engine = player ?: return@LaunchedEffect
        val applyShader = DolbyVisionSupport.shouldApplyProfile5Shader(
            profile = fs.dvProfile,
            hasDvDecoder = fs.dvHasDecoder,
            correctionEnabled = fs.dvCorrectionEnabled,
        )
        val key = if (applyShader) "${fs.dvColorSpace}:${fs.dvColorRange}" else "off"
        if (fs.dvShaderAppliedKey == key) return@LaunchedEffect
        val prevKey = fs.dvShaderAppliedKey
        fs.dvShaderAppliedKey = key
        // 当播放器首次从未挂特效切换至挂载特效时，记录日志并立即切换。
        runCatching {
            val effects = if (applyShader) {
                listOf<androidx.media3.common.Effect>(
                    DolbyVisionProfile5Effect(
                        colorSpace = fs.dvColorSpace,
                        colorRange = fs.dvColorRange,
                    ),
                )
            } else {
                emptyList()
            }
            engine.setVideoEffects(effects)
            if (fs.dvProfile != DolbyVisionProfile.NONE || prevKey.isNotEmpty()) {
                android.util.Log.i(
                    "DolbyVision",
                    "applyShader=$applyShader key=$key prev=$prevKey profile=${fs.dvProfile} hasDv=${fs.dvHasDecoder}",
                )
            }
        }.onFailure { err ->
            android.util.Log.w("DolbyVision", "setVideoEffects failed: ${err.message}")
        }
    }

    // 兜底监听：确保在线/本地字幕重新准备完成后，即使 onTracksChanged 时机早于状态更新也能立即选中。
    LaunchedEffect(player, fs.pendingSelectSubtitleId, fs.pendingSelectSubtitleLabel, ui.subtitleTracks) {
        val engine = player ?: return@LaunchedEffect
        val targetId = fs.pendingSelectSubtitleId
        val targetLabel = fs.pendingSelectSubtitleLabel
        if (targetId == null && targetLabel == null) return@LaunchedEffect
        val matched = findTargetSubtitleTrack(ui.subtitleTracks, targetId, targetLabel) ?: return@LaunchedEffect
        if (selectTrack(engine, matched)) {
            fs.pendingSelectSubtitleId = null
            fs.pendingSelectSubtitleLabel = null
        }
    }

    // 进度心跳 + 每秒采样一次真实网络吞吐（B/s）
    LaunchedEffect(player) {
        val engine = player ?: return@LaunchedEffect
        speedMeter.reset()
        ui.bandwidth = 0L
        var lastSpeedSampleMs = android.os.SystemClock.elapsedRealtime()
        speedMeter.sampleBytesPerSecond(lastSpeedSampleMs)
        while (isActive) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (nowMs - lastSpeedSampleMs >= 1000L) {
                ui.bandwidth = speedMeter.sampleBytesPerSecond(nowMs)
                lastSpeedSampleMs = nowMs
            }
            val duration = engine.duration
            if (duration > 0) ui.durationMs = duration
            if (engine.playbackState == Player.STATE_READY || engine.isPlaying) {
                ui.positionMs = engine.currentPosition.coerceAtLeast(0)
                ui.bufferedMs = engine.bufferedPosition.coerceAtLeast(0)
            }
            applyAutoSkipIfNeeded(
                engine, record, ui,
                // 自动 + 立即都开启才进段自动跳；只开自动时显示「跳过」按钮手动点。
                skipIntro = ss.autoSkipIntro && PlayerSettings.immediateSkipIntro && !fs.introAutoSkipped,
                skipOutro = ss.autoSkipOutro && PlayerSettings.immediateSkipOutro && !fs.outroAutoSkipped,
                onIntroSkipped = { fs.introAutoSkipped = true },
                onOutroSkipped = { fs.outroAutoSkipped = true },
            )
            saveProgress(engine, completionOnly = true)
            delay(250)
        }
    }

    // 到达阈值后预取下一集头部；退出/切集时随 Compose 协程取消，不抢占当前播放。
    // PikPak 走自身多连接分块缓存，不再额外向 SimpleCache 预取以免重复消耗流量。
    LaunchedEffect(player, episodes, episodeIndex, playMode, sharedPlaylist) {
        val engine = player ?: return@LaunchedEffect
        if (sharedPlaylist != null ||
            providerNow == CloudProvider.PIKPAK ||
            providerNow == CloudProvider.BAIDU ||
            providerNow == CloudProvider.QUARK
        ) return@LaunchedEffect
        val percent = PlayerSettings.preloadNextPercent
        if (percent <= 0 || PlayerSettings.cacheLevel == PlayerCacheLevel.DISABLED) return@LaunchedEffect
        val nextIndex = if (playMode == PlayMode.SHUFFLE) null else nextPlaybackIndex(playMode, episodeIndex, episodes.size)
        val next = nextIndex?.let { episodes.getOrNull(it) }?.takeIf { it.id != file.id } ?: return@LaunchedEffect
        while (isActive) {
            val duration = engine.duration
            if (duration > 0 && engine.isPlaying && engine.currentPosition >= duration * percent / 100) {
                runCatching {
                    val url = next.downloadUrl.takeIf(MediaSourceRepository::isDirectMediaUrl)
                        ?: MediaSourceRepository.downloadInfo(next, providerNow)
                    com.cloud123.app.data.PlaybackCache.preload(context, url, playbackCacheKey(next, account), PlayerSettings.cacheLevel, providerNow)
                }
                break
            }
            delay(1000)
        }
    }

    // 断点保存
    LaunchedEffect(player) {
        val engine = player ?: return@LaunchedEffect
        while (isActive) {
            delay(5000)
            if (engine.isPlaying) saveProgress(engine)
        }
    }

    // 自动隐藏：锁定态 2.5s 自动收起解锁按钮，普通态按设置秒数收起控制层
    LaunchedEffect(controlsVisible, ui.playing, menu, locked, ui.completed, ui.error) {
        if (!controlsVisible || menu != PlayerMenu.NONE || ui.completed || ui.error.isNotEmpty()) {
            return@LaunchedEffect
        }
        if (locked) {
            delay(2_500L)
            if (locked && menu == PlayerMenu.NONE) controlsVisible = false
            return@LaunchedEffect
        }
        if (!ui.playing) return@LaunchedEffect
        val seconds = PlayerSettings.controlsAutoHideSeconds
        if (seconds <= 0) return@LaunchedEffect
        delay(seconds * 1000L)
        if (ui.playing && menu == PlayerMenu.NONE && !locked) controlsVisible = false
    }

    // 窗口状态：常亮 + 方向 + 亮度复位 + 状态栏隐藏（绑定到 activity，切集时不闪烁）
    DisposableEffect(activity) {
        val window = activity?.window
        val initialOrientation = activity?.requestedOrientation
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars(activity, true)
        when (PlayerSettings.orientation) {
            PlayerOrientation.LANDSCAPE -> activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlayerOrientation.PORTRAIT -> activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayerOrientation.AUTO -> Unit
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            resetBrightness(activity)
            activity?.requestedOrientation = initialOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            hideSystemBars(activity, false)
        }
    }

    DisposableEffect(activity) {
        val componentActivity = activity as? ComponentActivity
        if (componentActivity == null) {
            onDispose {}
        } else {
            val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
                ss.isInPipMode = info.isInPictureInPictureMode
            }
            componentActivity.addOnPictureInPictureModeChangedListener(pipListener)
            onDispose { componentActivity.removeOnPictureInPictureModeChangedListener(pipListener) }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player, playerView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    val inPip = activity?.isInPictureInPictureMode == true
                    player?.let { engine ->
                        saveProgress(engine)
                        if (!audioOnly && !inPip) {
                            if (!fs.lifecyclePaused) {
                                fs.resumeAfterLifecyclePause = engine.playWhenReady &&
                                    engine.playbackState != Player.STATE_ENDED
                                fs.lifecyclePaused = true
                            }
                            engine.pause()
                        }
                    }
                    if (!inPip) playerView?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    playerView?.onResume()
                    if (fs.lifecyclePaused) {
                        if (fs.resumeAfterLifecyclePause) player?.play()
                        fs.lifecyclePaused = false
                        fs.resumeAfterLifecyclePause = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    player?.let { engine ->
                        saveProgress(engine)
                        if (!audioOnly) engine.pause()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 以当前文件的 PlayerUi 为唯一完成态。一次完成只选择一次随机目标，卡片和切集共用它。
    val nextOnFinish = remember(fileIdentity, ui.completed, playMode, episodes, episodeIndex) {
        if (!ui.completed || playMode == PlayMode.SINGLE) null
        else episodes.getOrNull(nextPlaybackIndex(playMode, episodeIndex, episodes.size))
    }

    fun replay() {
        val engine = player ?: return
        fs.autoNextCountdown = 0
        ui.completed = false
        fs.introAutoSkipped = false
        fs.outroAutoSkipped = false
        // 与起播一致：自动+立即都开且片头从开头时直接跳过片头；
        // 片头有开始时间或开关关了就从头播（到片头开始处心跳再自动跳）。
        ui.positionMs = if (ss.autoSkipIntro && PlayerSettings.immediateSkipIntro && record.introStartSeconds <= 0) {
            record.introSeconds * 1000L
        } else 0L
        controlsVisible = true
        engine.seekTo(ui.positionMs)
        engine.play()
    }

    fun stopActiveCastForEpisodeSwitch() {
        val active = latestCastState.activeDevice ?: return
        ss.castSessionGeneration += 1
        ss.castScanJob?.cancel()
        ss.castPollJob?.cancel()
        castState = castState.copy(
            busy = false,
            activeDevice = null,
            playing = false,
            positionMs = 0L,
            durationMs = 0L,
            error = "",
        )
        scope.launch(NonCancellable) {
            runCatching { DlnaCaster.stop(active) }
        }
        ss.noticeText = "切换剧集已停止投屏"
        scope.launch {
            delay(1800)
            if (ss.noticeText == "切换剧集已停止投屏") ss.noticeText = ""
        }
    }

    LaunchedEffect(fileIdentity) {
        if (latestCastState.activeDevice != null) {
            stopActiveCastForEpisodeSwitch()
        }
    }

    fun switchEpisode(next: PanFile) {
        if (next.id == file.id) {
            if (ui.completed) replay()
            return
        }
        stopActiveCastForEpisodeSwitch()
        fs.autoNextCancelled = true
        fs.autoNextCountdown = 0
        onSwitchFile(next)
    }

    // 切集、取消、重播、切换模式及离开页面都会取消当前倒计时。
    LaunchedEffect(fileIdentity, ui.completed, playMode, nextOnFinish, fs.autoNextCancelled) {
        fs.autoNextCountdown = 0
        if (!ui.completed || fs.autoNextCancelled) return@LaunchedEffect
        if (playMode == PlayMode.SINGLE) {
            replay()
            return@LaunchedEffect
        }
        val next = nextOnFinish ?: return@LaunchedEffect
        for (second in AUTO_NEXT_SECONDS downTo 1) {
            fs.autoNextCountdown = second
            delay(1000)
        }
        if (ui.completed && !fs.autoNextCancelled) switchEpisode(next)
    }

    // ===== 动作 =====
    fun persist() {
        player?.let { saveProgress(it) }
    }

    fun seekTo(ms: Long) {
        val engine = player ?: return
        val target = ms.coerceIn(0, if (ui.durationMs > 0) ui.durationMs else Long.MAX_VALUE)
        engine.seekTo(target)
        ui.positionMs = target
        saveProgress(engine, explicitSeek = true)
    }

    var resumeAfterScrub by remember(player) { mutableStateOf(false) }
    fun startScrub() {
        resumeAfterScrub = player?.playWhenReady == true
        player?.pause()
    }

    fun finishScrub(ms: Long) {
        seekTo(ms)
        if (resumeAfterScrub) player?.play()
        resumeAfterScrub = false
    }

    fun seekBy(deltaMs: Long) {
        seekTo(ui.positionMs + deltaMs)
    }

    fun togglePlay() {
        val engine = player ?: return
        if (ui.completed) {
            replay()
            return
        }
        if (engine.isPlaying) engine.pause() else engine.play()
        controlsVisible = true
    }

    fun beginLongPress() {
        val engine = player ?: return
        if (locked || !ui.controlsEnabled || ui.completed || fs.speedBeforeHold != null) return
        if (!engine.isPlaying) return
        val currentSpeed = engine.playbackParameters.speed
        if (currentSpeed >= 2f) return
        fs.speedBeforeHold = currentSpeed
        engine.setPlaybackSpeed(2f)
        ui.speed = 2f
        hud = HudState(kind = "speed", value = 1f, text = "2x", detail = "", direction = 1)
        controlsVisible = false
    }

    fun endLongPress() {
        val engine = player ?: return
        val speed = fs.speedBeforeHold ?: return
        fs.speedBeforeHold = null
        engine.setPlaybackSpeed(speed)
        ui.speed = speed
        if (hud.kind == "speed") hud = HudState()
    }

    fun startCastScan() {
        ss.castScanJob?.cancel()
        castState = castState.copy(scanning = true, error = "")
        ss.castScanJob = scope.launch {
            runCatching { DlnaCaster.discoverDevices(context) }
                .onSuccess { list ->
                    castState = castState.copy(scanning = false, devices = list)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    castState = castState.copy(
                        scanning = false,
                        error = err.message ?: "搜索局域网设备失败",
                    )
                }
        }
    }

    fun startCastPolling(device: DlnaDevice, sessionGen: Int) {
        ss.castPollJob?.cancel()
        ss.castPollJob = scope.launch {
            var stoppedCount = 0
            while (isActive && ss.castSessionGeneration == sessionGen && latestCastState.activeDevice?.controlUrl == device.controlUrl) {
                val posResult = runCatching { DlnaCaster.getPositionInfo(device) }
                val posErr = posResult.exceptionOrNull()
                if (posErr is CancellationException) throw posErr
                val stateResult = runCatching { DlnaCaster.getTransportInfo(device) }
                val stateErr = stateResult.exceptionOrNull()
                if (stateErr is CancellationException) throw stateErr
                // Re-verify active device identity and generation after async network calls
                if (!isActive || ss.castSessionGeneration != sessionGen || latestCastState.activeDevice?.controlUrl != device.controlUrl) {
                    break
                }
                posResult.onSuccess { pos ->
                    castState = castState.copy(
                        positionMs = pos.positionMs,
                        durationMs = if (pos.durationMs > 0L) pos.durationMs else ui.durationMs,
                    )
                }
                var shouldStop = false
                stateResult.onSuccess { transportState ->
                    when (transportState) {
                        "PLAYING" -> {
                            stoppedCount = 0
                            if (!castState.playing) castState = castState.copy(playing = true)
                        }
                        "PAUSED_PLAYBACK" -> {
                            stoppedCount = 0
                            if (castState.playing) castState = castState.copy(playing = false)
                        }
                        "STOPPED", "NO_MEDIA_PRESENT" -> {
                            stoppedCount += 1
                            if (stoppedCount >= 2) {
                                castState = castState.copy(
                                    busy = false,
                                    activeDevice = null,
                                    playing = false,
                                    positionMs = 0L,
                                    durationMs = 0L,
                                    error = "",
                                )
                                ss.noticeText = "投屏已在设备端停止"
                                scope.launch {
                                    delay(1800)
                                    if (ss.noticeText == "投屏已在设备端停止") ss.noticeText = ""
                                }
                                shouldStop = true
                            }
                        }
                    }
                }
                if (shouldStop) break
                delay(2000L)
            }
        }
    }

    fun openMenu(target: PlayerMenu) {
        if (target == PlayerMenu.EPISODES && !hasEpisodes(episodes)) return
        menu = target
        controlsVisible = true
        if (target == PlayerMenu.CAST && castState.activeDevice == null && !castState.scanning) {
            startCastScan()
        }
    }

    fun closeMenu() {
        menu = PlayerMenu.NONE
        controlsVisible = true
    }

    fun showNotice(text: String) {
        ss.noticeText = text
        scope.launch {
            delay(1800)
            if (ss.noticeText == text) ss.noticeText = ""
        }
    }

    fun toggleFullscreen() {
        val act = activity ?: return
        ss.manualOrientationOverride = true
        val portrait = context.resources.configuration.screenHeightDp >= context.resources.configuration.screenWidthDp
        act.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    fun toggleLock() {
        locked = !locked
        controlsVisible = true
        if (locked) hud = HudState()
    }

    fun enterPip() {
        val act = activity ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val params = PictureInPictureParams.Builder().apply {
                val natural = computeNaturalAspectRatio(
                    ui.videoWidth,
                    ui.videoHeight,
                    ui.videoPixelWidthHeightRatio,
                    ui.videoRotationDegrees,
                )
                if (natural > 0f) {
                    val ratio = natural.coerceIn(0.45f, 2.35f)
                    val w = (ratio * 1000f).roundToInt().coerceAtLeast(100)
                    setAspectRatio(Rational(w, 1000))
                }
            }.build()
            menu = PlayerMenu.NONE
            controlsVisible = false
            runCatching { act.enterPictureInPictureMode(params) }
                .onFailure { showNotice("当前设备不支持画中画") }
        } else {
            showNotice("当前系统不支持画中画")
        }
    }

    val localSubtitlePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { pickedUri ->
        val uri = pickedUri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val resolvedName = resolvePickedDisplayName(context, uri)
        if (subtitleMimeOf(resolvedName) == null) {
            showNotice("暂不支持该字幕格式，请选择 srt / ass / ssa / vtt / ttml")
            return@rememberLauncherForActivityResult
        }
        val subId = "local-${UUID.randomUUID()}"
        val newSub = PanFile(
            id = subId,
            name = resolvedName,
            isFolder = false,
            size = 0L,
            downloadSize = 0L,
            modifiedAt = 0L,
            createdAt = 0L,
            isSystem = false,
            parentId = "",
            etag = "",
            s3KeyFlag = "",
            downloadUrl = uri.toString(),
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
        )
        val updatedLocals = fs.localSubtitles + newSub
        fs.localSubtitles = updatedLocals
        fs.pendingSelectSubtitleId = subId
        fs.pendingSelectSubtitleLabel = MediaSourceRepository.episodeDisplayName(resolvedName)
        fs.disableSubtitleForFile = false
        record = record.copy(subtitlesDisabled = false)
        val engine = player
        val src = source
        if (engine != null && src != null) {
            val resumePos = engine.currentPosition.coerceAtLeast(0L)
            val wasPlaying = engine.playWhenReady
            val item = buildMediaItem(
                src,
                src.subtitles + updatedLocals + fs.onlineSubtitles,
                defaultSubtitleId = subId,
                overrideVideoUri = fs.activePikPakUri ?: fs.activeCandidateUrl,
                cacheKey = playbackCacheKey(file, account),
            )
            engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            engine.setMediaItem(item, resumePos)
            engine.prepare()
            engine.playWhenReady = wasPlaying
            closeMenu()
            showNotice("已导入字幕：$resolvedName")
        } else {
            showNotice("已添加字幕，起播后自动挂载")
        }
    }

    BackHandler {
        when {
            fs.subhdDownloadCandidate != null -> fs.subhdDownloadCandidate = null
            menu != PlayerMenu.NONE -> closeMenu()
            locked -> toggleLock()
            else -> {
                persist()
                onClose()
            }
        }
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    // ===== 手势 =====
    DisposableEffect(fileIdentity) { onDispose { fs.pendingTap?.cancel() } }

    BoxWithConstraints(Modifier.fillMaxSize().background(MediaBackground)) {
        ss.panAreaWidth = constraints.maxWidth.toFloat()
        ss.panAreaHeight = constraints.maxHeight.toFloat()

        fun onSingleTap(x: Float) {
            if (fs.pendingTap != null) return
            if (menu != PlayerMenu.NONE) {
                closeMenu()
                return
            }
            if (locked) {
                controlsVisible = !controlsVisible
                return
            }
            controlsVisible = !controlsVisible
        }

        fun onTapAt(x: Float, y: Float = ss.panAreaHeight / 2f) {
            if (menu != PlayerMenu.NONE) {
                closeMenu()
                return
            }
            if (locked) {
                controlsVisible = !controlsVisible
                return
            }
            // 控制层已显示时，顶栏/底栏区域的点击交给按钮自己处理，避免手势层抢先收起控制层。
            if (controlsVisible) {
                val bottomBar = 130.dp.value * density.density
                val topBar = 96.dp.value * density.density
                if (y > ss.panAreaHeight - bottomBar || y < topBar) return
            }
            val zone = tapZone(x, ss.panAreaWidth)
            val now = android.os.SystemClock.uptimeMillis()
            if (fs.lastTapAt > 0L && now - fs.lastTapAt <= DOUBLE_TAP_WINDOW_MS && zone == ss.lastTapZone) {
                fs.pendingTap?.cancel()
                fs.pendingTap = null
                fs.lastTapAt = 0
                if (!ui.controlsEnabled) {
                    controlsVisible = true
                    return
                }
                if (zone == 0) {
                    togglePlay()
                } else {
                    val step = if (zone < 0) PlayerSettings.seekBackSeconds else PlayerSettings.seekForwardSeconds
                    // 设置为「关闭」（0 秒）时双击该侧无动作，不 seek 也不弹气泡。
                    if (step <= 0) return
                    val delta = zone * step * 1000L
                    seekBy(delta)
                    ss.rippleZone = zone
                    ss.rippleText = "${if (delta >= 0) "+" else "-"}${abs(delta / 1000)}s"
                    fs.rippleHideJob?.cancel()
                    fs.rippleHideJob = scope.launch {
                        delay(HUD_HIDE_MS)
                        ss.rippleZone = 0
                        ss.rippleText = ""
                    }
                    hud = HudState(kind = "seek", value = ratio(ui.positionMs, ui.durationMs), text = formatClock(ui.positionMs), detail = "", direction = zone)
                    fs.hudHideJob?.cancel()
                    fs.hudHideJob = scope.launch {
                        delay(HUD_HIDE_MS)
                        hud = HudState()
                    }
                }
                return
            }
            fs.lastTapAt = now
            ss.lastTapZone = zone
            fs.pendingTap?.cancel()
            fs.pendingTap = scope.launch {
                delay(DOUBLE_TAP_WINDOW_MS)
                fs.pendingTap = null
                onSingleTap(x)
                fs.lastTapAt = 0
            }
        }

    val activeSubtitleOption = ui.subtitleTracks.getOrNull(subtitleSelectionIndex(ui.subtitleTracks, fs.disableSubtitleForFile))
    val activeSubtitleIsBitmap = activeSubtitleOption != null && isBitmapSubtitle(activeSubtitleOption)
    val allExternalSubtitles = remember(source, fs.localSubtitles, fs.onlineSubtitles) { source?.subtitles.orEmpty() + fs.localSubtitles + fs.onlineSubtitles }
    val activeExternalPanFile = remember(activeSubtitleOption, allExternalSubtitles) {
        val option = activeSubtitleOption ?: return@remember null
        if (!option.external) return@remember null
        allExternalSubtitles.firstOrNull { it.id == option.id }
            ?: allExternalSubtitles.firstOrNull { MediaSourceRepository.episodeDisplayName(it.name) == option.label }
    }
    val aiOptions = remember(ss.aiSubtitleTargetLang, ss.aiSubtitleRemoveFillers, ss.aiSubtitleRemoveSdh) {
        AiTranslationOptions(
            targetLang = ss.aiSubtitleTargetLang,
            removeFillers = ss.aiSubtitleRemoveFillers,
            removeSdh = ss.aiSubtitleRemoveSdh,
        )
    }
    val aiCacheTrackKey = activeSubtitleOption?.id ?: "default"
    val aiErrorSignature = "${aiCacheTrackKey}|${aiOptions}|${aiSubtitleConfig.baseUrl}|${aiSubtitleConfig.model}|${aiSubtitleConfig.apiKey}"

    // 读取本地持久化译文缓存
    LaunchedEffect(aiFileKey, aiCacheTrackKey, aiOptions, aiSubtitleConfig.model, ss.aiSubtitleEnabled) {
        if (!ss.aiSubtitleEnabled) return@LaunchedEffect
        val loaded = AiSubtitleCache.loadMap(context, aiFileKey, aiCacheTrackKey, aiOptions, aiSubtitleConfig.model)
        fs.aiTranslationMap = loaded.toMap()
        if (fs.aiFailedSignature != aiErrorSignature) fs.aiFailedSignature = ""
    }

    // 加载并解析当前外挂/本地字幕文件时间轴（兼容 ASS/SSA 与整份预译）
    LaunchedEffect(ss.aiSubtitleEnabled, activeExternalPanFile?.id, activeExternalPanFile?.downloadUrl) {
        val ext = activeExternalPanFile
        if (!ss.aiSubtitleEnabled || ext == null || ext.downloadUrl.isBlank()) {
            fs.activeExternalCues = emptyList()
            return@LaunchedEffect
        }
        runCatching {
            val raw = AiSubtitleCache.loadSubtitleText(context, ext.downloadUrl)
            SubtitleCleaner.parseSubtitleFile(raw, ext.name)
        }.onSuccess { parsed ->
            fs.activeExternalCues = parsed
        }.onFailure { err ->
            fs.activeExternalCues = emptyList()
            if (err !is CancellationException) {
                fs.aiStatusText = err.message ?: "读取外挂字幕失败"
            }
        }
    }

    val adjustedSubtitlePosMs = (subtitleClock.positionUs(ui.positionMs * 1000L) / 1000L).coerceAtLeast(0L)
    val activeSourceTexts = remember(ss.aiSubtitleEnabled, activeSubtitleIsBitmap, fs.disableSubtitleForFile, fs.activeExternalCues, adjustedSubtitlePosMs, ui.cues) {
        if (!ss.aiSubtitleEnabled || fs.disableSubtitleForFile || activeSubtitleIsBitmap) emptyList()
        else if (fs.activeExternalCues.isNotEmpty()) {
            SubtitleCleaner.findActiveCues(fs.activeExternalCues, adjustedSubtitlePosMs).map { it.text }
        } else {
            ui.cues.map { it.text }
        }
    }

    val aiQueue = remember(fileIdentity, aiErrorSignature) { Channel<List<String>>(Channel.CONFLATED) }
    val aiSaveSignal = remember(fileIdentity, aiErrorSignature) { Channel<Unit>(Channel.CONFLATED) }
    val latestAiMap by rememberUpdatedState(fs.aiTranslationMap)
    val latestAiStatus by rememberUpdatedState(fs.aiStatusText)
    var aiRetryAfterMs by remember(fileIdentity, aiErrorSignature) { mutableLongStateOf(0L) }
    var aiTransientErrors by remember(fileIdentity, aiErrorSignature) { mutableIntStateOf(0) }

    // 生产者：字幕切换时只向队列推送最新行，不取消在飞的翻译请求
    LaunchedEffect(ss.aiSubtitleEnabled, fs.disableSubtitleForFile, activeSubtitleIsBitmap, activeSourceTexts, aiSubtitleConfig, aiOptions, aiErrorSignature, fs.aiPretranslating, fs.aiFailedSignature) {
        if (!ss.aiSubtitleEnabled || fs.disableSubtitleForFile) return@LaunchedEffect
        if (activeSubtitleIsBitmap) {
            fs.aiStatusText = "当前为位图字幕（PGS/VobSub），暂不支持 AI 文本翻译"
            return@LaunchedEffect
        }
        if (!aiSubtitleConfig.isConfigured) {
            fs.aiStatusText = "未配置接口：仅本地规则清洗"
            return@LaunchedEffect
        }
        if (fs.aiPretranslating || fs.aiFailedSignature == aiErrorSignature) return@LaunchedEffect
        val missing = activeSourceTexts
            .map { SubtitleCleaner.cleanSubtitleText(it, aiOptions.removeFillers, aiOptions.removeSdh) }
            .filter { it.isNotBlank() && !latestAiMap.containsKey(it) }
            .distinct()
        if (missing.isNotEmpty()) aiQueue.trySend(missing)
    }

    // 消费者：串行处理实时翻译、瞬态错误退避重试，并防抖写入缓存
    LaunchedEffect(ss.aiSubtitleEnabled, fs.disableSubtitleForFile, activeSubtitleIsBitmap, aiSubtitleConfig, aiOptions, aiErrorSignature) {
        if (!ss.aiSubtitleEnabled || fs.disableSubtitleForFile || activeSubtitleIsBitmap || !aiSubtitleConfig.isConfigured) {
            return@LaunchedEffect
        }
        var cacheDirty = false
        var dirtyRev = 0
        val cacheSaverJob = launch {
            for (@Suppress("UNUSED_VARIABLE") tick in aiSaveSignal) {
                delay(5_000L)
                val revToSave = dirtyRev
                val snapshot = latestAiMap
                if (snapshot.isNotEmpty()) {
                    AiSubtitleCache.saveMap(context, aiFileKey, aiCacheTrackKey, aiOptions, aiSubtitleConfig.model, snapshot)
                    if (dirtyRev == revToSave) cacheDirty = false
                }
            }
        }
        try {
            for (batch in aiQueue) {
                if (fs.aiPretranslating || fs.aiFailedSignature == aiErrorSignature) continue
                val waitMs = aiRetryAfterMs - android.os.SystemClock.elapsedRealtime()
                if (waitMs > 0L) delay(waitMs)
                if (fs.aiPretranslating || fs.aiFailedSignature == aiErrorSignature) continue
                val missing = batch.filter { it.isNotBlank() && !latestAiMap.containsKey(it) }.distinct()
                if (missing.isEmpty()) continue
                try {
                    val translated = AiSubtitleTranslator.translateBatch(
                        config = aiSubtitleConfig,
                        rawTexts = missing,
                        options = aiOptions,
                    )
                    aiTransientErrors = 0
                    aiRetryAfterMs = 0L
                    val updated = HashMap(latestAiMap)
                    missing.forEachIndexed { idx, key -> updated[key] = translated.getOrElse(idx) { "" } }
                    fs.aiTranslationMap = updated
                    if (latestAiStatus.startsWith("连接") || latestAiStatus.startsWith("AI ") || latestAiStatus.startsWith("请求过于")) {
                        fs.aiStatusText = ""
                    }
                    cacheDirty = true
                    dirtyRev += 1
                    aiSaveSignal.trySend(Unit)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    val msg = err.message.orEmpty()
                    val isTransient = "429" in msg || "连接 AI 接口失败" in msg ||
                        "timeout" in msg.lowercase(Locale.ROOT) || "超时" in msg ||
                        Regex("HTTP 5\\d\\d").containsMatchIn(msg)
                    if (isTransient && aiTransientErrors < 4) {
                        aiTransientErrors += 1
                        val backoffMs = (2_000L * (1L shl (aiTransientErrors - 1))).coerceAtMost(30_000L)
                        aiRetryAfterMs = android.os.SystemClock.elapsedRealtime() + backoffMs
                        fs.aiStatusText = "${msg.ifBlank { "AI 接口繁忙" }}（${backoffMs / 1000L}s 后自动重试）"
                        aiQueue.trySend(missing)
                    } else {
                        fs.aiFailedSignature = aiErrorSignature
                        fs.aiStatusText = msg.ifBlank { "AI 翻译失败" }
                    }
                }
            }
        } finally {
            cacheSaverJob.cancel()
            if (cacheDirty) {
                val snapshot = latestAiMap
                if (snapshot.isNotEmpty()) {
                    withContext(NonCancellable) {
                        AiSubtitleCache.saveMap(context, aiFileKey, aiCacheTrackKey, aiOptions, aiSubtitleConfig.model, snapshot)
                    }
                }
            }
        }
    }

    val showAiSubtitleOverlay = ss.aiSubtitleEnabled && !fs.disableSubtitleForFile && !activeSubtitleIsBitmap
    val renderedAiCues = remember(showAiSubtitleOverlay, activeSourceTexts, fs.aiTranslationMap, aiOptions, ss.aiSubtitleBilingual, aiSubtitleConfig.isConfigured) {
        if (!showAiSubtitleOverlay) emptyList()
        else activeSourceTexts.mapNotNull { raw ->
            val cleanedOriginal = SubtitleCleaner.cleanSubtitleText(raw, aiOptions.removeFillers, aiOptions.removeSdh)
            if (cleanedOriginal.isBlank()) return@mapNotNull null
            val translated = fs.aiTranslationMap[cleanedOriginal]
            if (translated != null && translated.isBlank() && aiSubtitleConfig.isConfigured) return@mapNotNull null
            when {
                !translated.isNullOrBlank() && ss.aiSubtitleBilingual -> RenderedSubtitleCue(
                    primaryText = translated,
                    secondaryText = if (translated.equals(cleanedOriginal, ignoreCase = true)) "" else cleanedOriginal,
                )
                !translated.isNullOrBlank() -> RenderedSubtitleCue(primaryText = translated)
                else -> RenderedSubtitleCue(primaryText = cleanedOriginal)
            }
        }
    }

    fun startAiPretranslate() {
        val extCues = fs.activeExternalCues
        if (extCues.isEmpty()) {
            showNotice("请先选择外挂或本地文本字幕")
            return
        }
        if (!aiSubtitleConfig.isConfigured) {
            showNotice("请先在「播放设置 → AI 字幕翻译」填写 API")
            return
        }
        fs.aiPretranslateJob?.cancel()
        fs.aiFailedSignature = ""
        fs.aiPretranslating = true
        val trackKeySnap = aiCacheTrackKey
        val optionsSnap = aiOptions
        val configSnap = aiSubtitleConfig
        fs.aiPretranslateJob = scope.launch {
            try {
                val uniqueCleaned = extCues
                    .map { SubtitleCleaner.cleanSubtitleText(it.text, optionsSnap.removeFillers, optionsSnap.removeSdh) }
                    .filter { it.isNotBlank() }
                    .distinct()
                val cache = HashMap(fs.aiTranslationMap)
                val pending = uniqueCleaned.filter { !cache.containsKey(it) }
                val total = uniqueCleaned.size
                var done = total - pending.size
                if (pending.isEmpty()) {
                    fs.aiStatusText = "已完成预译（共 $total 条，命中缓存）"
                    showNotice(fs.aiStatusText)
                    return@launch
                }
                val batchSize = 20
                for (chunk in pending.chunked(batchSize)) {
                    fs.aiStatusText = "正在预译 $done / $total 条…"
                    val translated = AiSubtitleTranslator.translateBatch(configSnap, chunk, optionsSnap)
                    chunk.forEachIndexed { idx, key -> cache[key] = translated.getOrElse(idx) { "" } }
                    done += chunk.size
                    fs.aiTranslationMap = HashMap(cache)
                    AiSubtitleCache.saveMap(context, aiFileKey, trackKeySnap, optionsSnap, configSnap.model, cache)
                }
                fs.aiStatusText = "预译完成（共 $total 条）"
                showNotice(fs.aiStatusText)
            } catch (cancel: CancellationException) {
                fs.aiStatusText = "已取消预译"
                throw cancel
            } catch (err: Exception) {
                fs.aiStatusText = err.message ?: "预译失败"
                showNotice(fs.aiStatusText)
            } finally {
                fs.aiPretranslating = false
            }
        }
    }

        // 画面层（PlayerView + 手势 + 字幕）
        val captionStyle = remember(ss.subtitleBackdrop) {
            CaptionStyleCompat(
                android.graphics.Color.WHITE,
                if (ss.subtitleBackdrop) android.graphics.Color.argb(153, 0, 0, 0) else android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
                Typeface.DEFAULT,
            )
        }
        Box(Modifier.fillMaxSize().clipToBounds()) {
            // 仅对视频画面层应用手动缩放与平移，字幕层保持原尺寸与位置
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (!audioOnly && ss.manualZoomEnabled && !ss.isInPipMode) {
                            Modifier.graphicsLayer {
                                scaleX = fs.manualScale
                                scaleY = fs.manualScale
                                translationX = fs.manualOffsetX
                                translationY = fs.manualOffsetY
                            }
                        } else Modifier,
                    ),
            ) {
                if (audioOnly) {
                    AudioArtwork(file.name)
                } else key(file.id) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                setKeepContentOnPlayerReset(true)
                                subtitleView?.visibility = View.GONE
                                playerView = this
                            }
                        },
                        update = { view ->
                            if (view.player !== player) view.player = player
                            view.subtitleView?.visibility = View.GONE
                            val contentFrame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
                                ?: (view.getChildAt(0) as? AspectRatioFrameLayout)
                            val liveSize = view.player?.videoSize
                            val w = liveSize?.width?.takeIf { it > 0 } ?: ui.videoWidth
                            val h = liveSize?.height?.takeIf { it > 0 } ?: ui.videoHeight
                            val par = liveSize?.pixelWidthHeightRatio?.takeIf { it > 0f } ?: ui.videoPixelWidthHeightRatio
                            val rot = if (liveSize != null && liveSize.width > 0) liveSize.unappliedRotationDegrees else ui.videoRotationDegrees
                            val naturalRatio = computeNaturalAspectRatio(w, h, par, rot)
                            val viewport = resolveVideoViewport(fillMode, aspectRatio, naturalRatio)
                            val targetResizeMode = when (viewport.resizeKind) {
                                VideoResizeKind.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                VideoResizeKind.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                VideoResizeKind.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            }
                            val prevSpec = contentFrame?.tag as? Pair<*, *>
                            val nextSpec = targetResizeMode to viewport.frameAspectRatio
                            if (prevSpec != nextSpec) {
                                view.resizeMode = targetResizeMode
                                contentFrame?.setResizeMode(targetResizeMode)
                                contentFrame?.setAspectRatio(viewport.frameAspectRatio)
                                contentFrame?.tag = nextSpec
                                contentFrame?.requestLayout()
                                view.videoSurfaceView?.requestLayout()
                                view.requestLayout()
                                view.invalidate()
                            }
                        },
                        onRelease = { view ->
                            view.player = null
                            if (playerView === view) playerView = null
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (!audioOnly) key(file.id) {
                AndroidView(
                    factory = { ctx ->
                        SubtitleView(ctx).apply {
                            visibility = View.VISIBLE
                            subtitleView = this
                        }
                    },
                    update = { view ->
                        view.visibility = if (showAiSubtitleOverlay) View.INVISIBLE else View.VISIBLE
                        view.setApplyEmbeddedStyles(false)
                        view.setApplyEmbeddedFontSizes(false)
                        view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, (ss.subtitleFontSize / 2f).coerceIn(11f, 34f))
                        view.setBottomPaddingFraction(0.03f + (ss.subtitlePosition.coerceIn(0, 100) / 100f) * 0.62f)
                        view.setStyle(captionStyle)
                    },
                    onRelease = { view ->
                        if (subtitleView === view) subtitleView = null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (showAiSubtitleOverlay && renderedAiCues.isNotEmpty()) {
                AiSubtitleOverlay(
                    cues = renderedAiCues,
                    fontSizeSetting = ss.subtitleFontSize,
                    positionPercent = ss.subtitlePosition,
                    backdrop = ss.subtitleBackdrop,
                )
            }
        }

        // 手势层（控制层在其上，按钮优先命中）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (!audioOnly && ss.manualZoomEnabled && !locked && !ui.completed && !ss.isInPipMode) {
                        Modifier.pointerInput(ss.manualZoomEnabled, ss.panAreaWidth, ss.panAreaHeight) {
                            awaitEachGesture {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) break
                                    if (pressedCount >= 2 || fs.manualScale > 1.01f) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        if (zoomChange != 1f || panChange.x != 0f || panChange.y != 0f) {
                                            val nextScale = (fs.manualScale * zoomChange).coerceIn(1f, 4f)
                                            fs.manualScale = nextScale
                                            if (nextScale <= 1.01f) {
                                                fs.manualOffsetX = 0f
                                                fs.manualOffsetY = 0f
                                            } else {
                                                val maxX = (ss.panAreaWidth * (nextScale - 1f)) / 2f
                                                val maxY = (ss.panAreaHeight * (nextScale - 1f)) / 2f
                                                fs.manualOffsetX = (fs.manualOffsetX + panChange.x).coerceIn(-maxX, maxX)
                                                fs.manualOffsetY = (fs.manualOffsetY + panChange.y).coerceIn(-maxY, maxY)
                                            }
                                            event.changes.forEach { if (it.pressed) it.consume() }
                                        }
                                    }
                                }
                            }
                        }
                    } else Modifier,
                )
                .playerGestures(
                    gestureKey = ui,
                    onTap = { x, y -> onTapAt(x, y) },
                    onLongPressStart = { beginLongPress() },
                    onLongPressEnd = { endLongPress() },
                    onPanStart = { x ->
                        fs.pendingTap?.cancel()
                        fs.pendingTap = null
                        ss.panMode = 0
                        ss.panStartX = x
                        ss.seekBase = ui.positionMs
                    },
                    onPan = { totalDx, totalDy, width, height ->
                        if (locked || ui.completed || !ui.controlsEnabled) return@playerGestures
                        if (ss.panMode == 0) {
                            if (abs(totalDx) < TOUCH_SLOP && abs(totalDy) < TOUCH_SLOP) return@playerGestures
                            ss.panMode = if (abs(totalDx) >= abs(totalDy)) 1 else if (ss.panStartX < width / 2) 2 else 3
                            if (ss.panMode == 1) {
                                controlsVisible = true
                            } else {
                                // 调节亮度/音量时不调出顶栏、底栏或中央控制按钮，只显示顶部胶囊 HUD
                                controlsVisible = false
                            }
                            if (ss.panMode == 2) ss.startBrightness = currentBrightness(activity)
                            if (ss.panMode == 3) ss.startVolume = currentVolume(context)
                        }
                        if (ss.panMode == 1) {
                            val deltaMs = (totalDx / width * 100_000f).toLong()
                            ss.seekTarget = (ss.seekBase + deltaMs).coerceIn(0, if (ui.durationMs > 0) ui.durationMs else Long.MAX_VALUE)
                            hud = HudState(
                                kind = "seek",
                                value = ratio(ss.seekTarget, ui.durationMs),
                                text = formatClock(ss.seekTarget),
                                detail = "${if (deltaMs >= 0) "+" else "-"}${abs(deltaMs / 1000)}s · ${formatClock(ui.durationMs)}",
                                direction = if (deltaMs >= 0) 1 else -1,
                            )
                        } else if (ss.panMode == 2) {
                            val value = (ss.startBrightness - totalDy / height).coerceIn(0.05f, 1f)
                            setBrightness(activity, value)
                            hud = HudState("brightness", value, "${(value * 100).roundToInt()}%", "", 1)
                        } else if (ss.panMode == 3) {
                            val value = (ss.startVolume - totalDy / height).coerceIn(0f, 1f)
                            setVolume(context, value)
                            hud = HudState("volume", value, "${(value * 100).roundToInt()}%", "", 1)
                        }
                    },
                    onPanEnd = {
                        if (!locked && !ui.completed && ss.panMode == 1 && ui.controlsEnabled) seekTo(ss.seekTarget)
                        ss.panMode = 0
                        fs.hudHideJob?.cancel()
                        fs.hudHideJob = scope.launch {
                            delay(HUD_HIDE_MS)
                            hud = HudState()
                        }
                    },
                ),
        )

        // 中央转圈：取源 / 准备 / 缓冲
        if (!ss.isInPipMode && (ui.loading || (ui.buffering && !ui.completed && ui.error.isEmpty()))) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(40.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MediaText),
                size = 40.dp,
            )
        }

        val isPortraitPlayer = rememberIsPortraitPlayer()
        // 手势 HUD：长按加速、亮度与音量均固定在顶部居中胶囊，避免与中央控制按钮重叠。
        if (!ss.isInPipMode && hud.kind.isNotEmpty()) {
            if (hud.kind == "speed" || hud.kind == "volume" || hud.kind == "brightness") {
                HudCard(
                    hud,
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = if (isPortraitPlayer && controlsVisible) 156.dp else 20.dp),
                )
            } else {
                HudCard(hud, Modifier.align(Alignment.Center))
            }
        }

        // 双击涟漪
        if (!ss.isInPipMode && ss.rippleZone != 0) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = Space.xxl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ss.rippleZone < 0) RippleBubble(MediaMarkIntro, "快退", ss.rippleText)
                Spacer(Modifier.weight(1f))
                if (ss.rippleZone > 0) RippleBubble(MediaMarkOutro, "快进", ss.rippleText)
            }
        }

        // 提示气泡
        if (!ss.isInPipMode && (ss.noticeText.isNotEmpty() || fs.resumeText.isNotEmpty())) {
            Text(
                text = ss.noticeText.ifEmpty { fs.resumeText },
                color = MediaText,
                fontSize = FontSize.callout,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (isPortraitPlayer && controlsVisible) 156.dp else 72.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MediaScrim)
                    .padding(horizontal = Space.md, vertical = Space.sm),
            )
        } else if (!ss.isInPipMode &&
            controlsVisible &&
            fs.dvProfile == DolbyVisionProfile.PROFILE_5 &&
            !fs.dvHasDecoder &&
            !ui.loading &&
            ui.error.isEmpty()
        ) {
            val hlsFallback = remember(source, fs.activeCandidateUrl) {
                val urls = source?.allUrls().orEmpty()
                val cur = fs.activeCandidateUrl.orEmpty()
                if (MediaSourceRepository.isHlsUrl(cur)) {
                    null
                } else {
                    val attempts = MediaSourceRepository.buildPlaybackAttempts(urls, providerNow)
                    val idx = attempts.indexOfFirst { MediaSourceRepository.isHlsUrl(it.url) }
                    if (idx >= 0) idx to attempts[idx] else null
                }
            }
            DolbyVisionProfile5Pill(
                correctionEnabled = fs.dvCorrectionEnabled,
                showSwitchHwdec = !hwdec,
                showSwitchHls = hlsFallback != null,
                onToggleCorrection = { fs.dvCorrectionEnabled = !fs.dvCorrectionEnabled },
                onSwitchHwdec = {
                    fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                    hwdec = true
                    PlayerSettings.hwdec = true
                },
                onSwitchHls = {
                    val target = hlsFallback ?: return@DolbyVisionProfile5Pill
                    fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                    ui.error = ""
                    ui.loading = true
                    fs.candidateIndex = target.first
                    fs.activeCandidateUrl = target.second.url
                    fs.activeBaiduUaOverride = target.second.baiduUserAgentOverride
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (isPortraitPlayer && controlsVisible) 156.dp else 72.dp),
            )
        }

        // 片头片尾跳过按钮
        val skip = skipButtonLabel(record, ui)
        if (!ss.isInPipMode && skip.isNotEmpty() && ui.controlsEnabled && !locked) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (isPortraitPlayer) {
                            Modifier.navigationBarsPadding().padding(start = 16.dp, bottom = 166.dp)
                        } else {
                            Modifier.padding(end = Space.lg, bottom = 120.dp)
                        },
                    ),
                contentAlignment = if (isPortraitPlayer) Alignment.BottomStart else Alignment.BottomEnd,
            ) {
                TextButton(
                    text = skip,
                    onClick = {
                        // 手动跳过也算跳过一次，拖回段内不再自动跳。
                        if (skip == "跳过片头") fs.introAutoSkipped = true else fs.outroAutoSkipped = true
                        skipCurrentSegment(record, player, ui)
                    },
                    colors = ButtonDefaults.textButtonColors(color = MediaScrim, textColor = MediaText),
                    insideMargin = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            }
        }

        // ===== 控制层 =====
        val toggleFillModeAction = {
            val next = nextQuickFillMode(fillMode)
            fillMode = next
            PlayerSettings.fillMode = next
            if (aspectRatio.isNotEmpty()) {
                aspectRatio = ""
                PlayerSettings.aspectRatio = ""
            }
            showNotice(if (next == FillMode.CROP) "画面：铺满全屏" else "画面：适应屏幕")
        }
        if (!ss.isInPipMode && !locked) {
            if (controlsVisible && ui.error.isEmpty()) {
                PlayerTopBar(
                    title = mediaDisplayTitle,
                    bandwidth = ui.bandwidth,
                    onClose = {
                        persist()
                        onClose()
                    },
                    onToggle = { onTapAt(ss.panAreaWidth / 2, ss.panAreaHeight / 2) },
                    modifier = Modifier.align(Alignment.TopCenter),
                    clockText = ss.clockText,
                    batteryPercent = ss.batteryPercent,
                    batteryCharging = ss.batteryCharging,
                    sourceBadge = sourceBadge,
                    sourceLabel = sourceLabel,
                    hasEpisodes = hasEpisodes(episodes),
                    fillMode = fillMode,
                    castActive = castState.activeDevice != null,
                    showActions = true,
                    onOpenMenu = { openMenu(it) },
                    onToggleFill = toggleFillModeAction,
                    onRotate = { toggleFullscreen() },
                    onPip = { enterPip() },
                    onCast = { openMenu(PlayerMenu.CAST) },
                    onScaleMenu = { openMenu(PlayerMenu.SCALE) },
                )
            }

            if (ss.showCenterSeekButtons &&
                (controlsVisible || !ui.playing) &&
                !ui.completed &&
                !ui.loading &&
                !(ui.buffering && !ui.playing) &&
                ui.error.isEmpty() &&
                menu == PlayerMenu.NONE
            ) {
                val backSeconds = PlayerSettings.seekBackSeconds.takeIf { it > 0 } ?: 10
                val forwardSeconds = PlayerSettings.seekForwardSeconds.takeIf { it > 0 } ?: 10
                PlayerCenterControls(
                    playing = ui.playing,
                    seekBackSeconds = backSeconds,
                    seekForwardSeconds = forwardSeconds,
                    onSeekBack = { seekBy(-backSeconds * 1000L) },
                    onTogglePlay = { togglePlay() },
                    onSeekForward = { seekBy(forwardSeconds * 1000L) },
                    modifier = Modifier.align(Alignment.Center),
                    showSeekButtons = ss.showCenterSeekButtons,
                )
            }

            if (controlsVisible && ui.error.isEmpty() && !ui.completed) {
                if (isPortraitPlayer) {
                    PlayerPortraitSideRail(
                        locked = false,
                        onToggleLock = { toggleLock() },
                        onRotate = { toggleFullscreen() },
                        onScaleMenu = { openMenu(PlayerMenu.SCALE) },
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                } else {
                    // 横屏左中锁定按钮
                    Box(
                        modifier = Modifier.fillMaxSize().padding(start = Space.xl),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        PlayerActionButton(MiuixSymbols.unlock, "锁定") { toggleLock() }
                    }
                }
                PlayerControlBar(
                    ui = ui,
                    episodes = episodes,
                    episodeIndex = episodeIndex,
                    speed = ui.speed,
                    tailText = tailTimeText(ui.positionMs, ui.durationMs, PlayerSettings.progressTimeRemaining),
                    marks = marksOf(record),
                    onTogglePlay = { togglePlay() },
                    onStepEpisode = { direction ->
                        val target = episodeIndex + direction
                        if (target in episodes.indices) switchEpisode(episodes[target])
                    },
                    onOpenMenu = { openMenu(it) },
                    onScrubStart = ::startScrub,
                    onScrubEnd = ::finishScrub,
                    onSeekTap = { ms -> seekTo(ms) },
                    onLongPressProgress = { openMenu(PlayerMenu.INTRO_OUTRO_QUICK) },
                    showTrackButtons = !audioOnly,
                    chips = if (menu == PlayerMenu.NONE) ss.mediaChips else emptyList(),
                    mediaTitle = "",
                    techSummary = playerTechSummary(ui, file.name, hwdec),
                    fillMode = fillMode,
                    onToggleFill = toggleFillModeAction,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

        } else if (!ss.isInPipMode) {
            // 锁定态：仅在唤醒时显示解锁按钮，2.5s 后自动隐藏为纯净全屏。
            if (controlsVisible) {
                if (isPortraitPlayer) {
                    PlayerPortraitSideRail(
                        locked = true,
                        onToggleLock = { toggleLock() },
                        onRotate = { toggleFullscreen() },
                        onScaleMenu = { openMenu(PlayerMenu.SCALE) },
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(start = Space.xl),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        PlayerActionButton(MiuixSymbols.lock, "解锁") { toggleLock() }
                    }
                }
            }
        }

        // 进度条常显
        if (!ss.isInPipMode && ss.progressAlways && !controlsVisible && !locked && menu == PlayerMenu.NONE &&
            ui.error.isEmpty() && !ui.completed
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .background(MediaScrim.copy(alpha = 0.5f))
                    .navigationBarsPadding(),
            ) {
                VideoProgressRow(
                    ui = ui,
                    marks = marksOf(record),
                    tailText = tailTimeText(ui.positionMs, ui.durationMs, PlayerSettings.progressTimeRemaining),
                    barOnly = true,
                    onScrubStart = ::startScrub,
                    onScrubEnd = ::finishScrub,
                    onSeekTap = { ms -> seekTo(ms) },
                    onOpenMarks = { openMenu(PlayerMenu.INTRO_OUTRO) },
                )
            }
        }

        // 播完卡片
        if (ui.completed && ui.error.isEmpty()) {
            CompletionPanel(
                hasNext = nextOnFinish != null,
                nextLabel = nextOnFinish?.let { MediaSourceRepository.episodeDisplayName(it.name) }.orEmpty(),
                countdown = fs.autoNextCountdown,
                onNext = { nextOnFinish?.let { switchEpisode(it) } },
                onCancelAuto = {
                    fs.autoNextCancelled = true
                    fs.autoNextCountdown = 0
                },
                onReplay = { replay() },
                onMark = {
                    replay()
                    openMenu(PlayerMenu.INTRO_OUTRO)
                },
            )
        }

        // 错误面板
        if (ui.error.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().background(MediaBackground),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(MiuixSymbols.error1, null, modifier = Modifier.size(44.dp), tint = MediaTextSecondary)
                Spacer(Modifier.height(Space.md))
                Text(ui.error, color = MediaTextSecondary, fontSize = FontSize.sub, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Space.xl))
                Spacer(Modifier.height(Space.lg))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    TextButton(
                        text = "重试",
                        onClick = {
                            ui.reset()
                            source = null
                            fs.resolveAttempt++
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = Space.xl, vertical = Space.sm),
                        minWidth = 0.dp,
                    )
                    TextButton(
                        text = "返回",
                        onClick = { persist(); onClose() },
                        colors = ButtonDefaults.textButtonColors(color = MediaOverlay, textColor = MediaText),
                        insideMargin = PaddingValues(horizontal = Space.xl, vertical = Space.sm),
                        minWidth = 0.dp,
                        minHeight = 34.dp,
                    )
                }
            }
        }

        // 浮层面板
        if (!ss.isInPipMode && menu != PlayerMenu.NONE) {
            PlayerMenuOverlay(
                menu = menu,
                ui = ui,
                record = record,
                settings = PlayerSettingsSnapshot(
                    hwdec = hwdec,
                    ffmpegAudioPrefer = ffmpegAudioPrefer,
                    stereoDownmix = stereoDownmix,
                    audioBoost = audioBoost,
                    fillMode = fillMode,
                    aspectRatio = aspectRatio,
                    manualZoomEnabled = ss.manualZoomEnabled,
                    playMode = playMode,
                    sleepMinutes = ss.sleepMinutes,
                    endAfterEpisode = ss.sleepEndAfterEpisode,
                    autoSkipIntro = ss.autoSkipIntro,
                    autoSkipOutro = ss.autoSkipOutro,
                    progressAlways = ss.progressAlways,
                    showCenterSeekButtons = ss.showCenterSeekButtons,
                    subtitleFontSize = ss.subtitleFontSize,
                    subtitlePosition = ss.subtitlePosition,
                    subtitleDelay = ss.subtitleDelay,
                    subtitleBackdrop = ss.subtitleBackdrop,
                    preferredSubtitleLang = ss.preferredSubtitleLang,
                    rememberSubtitle = ss.rememberSubtitle,
                    rememberAudio = ss.rememberAudio,
                    disableSubtitleForFile = fs.disableSubtitleForFile,
                    aiSubtitleEnabled = ss.aiSubtitleEnabled,
                    aiSubtitleBilingual = ss.aiSubtitleBilingual,
                    aiSubtitleRemoveFillers = ss.aiSubtitleRemoveFillers,
                    aiSubtitleRemoveSdh = ss.aiSubtitleRemoveSdh,
                    aiSubtitleTargetLang = ss.aiSubtitleTargetLang,
                    aiSubtitleConfigured = aiSubtitleConfig.isConfigured,
                    aiSubtitleCanPretranslate = fs.activeExternalCues.isNotEmpty(),
                    aiSubtitlePretranslating = fs.aiPretranslating,
                    aiSubtitleStatus = fs.aiStatusText,
                    sourceLabel = sourceLabel,
                    mediaTitle = mediaDisplayTitle,
                    fileName = file.name,
                    fileSize = file.size,
                    mediaOverview = libraryItem?.overview.orEmpty(),
                ),
                episodes = episodes,
                episodeIndex = episodeIndex,
                onClose = { closeMenu() },
                onSpeed = { speed -> player?.setPlaybackSpeed(speed); ui.speed = speed; PlayerSettings.defaultSpeed = speed },
                onCustomSpeed = { speed -> player?.setPlaybackSpeed(speed); ui.speed = speed },
                onSelectAudio = { option ->
                    selectTrack(player, option)
                    if (ss.rememberAudio) {
                        val lang = languageFamily(option.language)
                        PlayerLanguage.entries.firstOrNull { it.key == lang }?.let { PlayerSettings.audioLang = it }
                    }
                },
                onRememberAudio = {
                    ss.rememberAudio = !ss.rememberAudio
                    PlayerSettings.rememberAudioTrack = ss.rememberAudio
                },
                onDisableAudio = { disableAudio(player) },
                onSelectSubtitle = { option ->
                    fs.pendingSelectSubtitleId = null
                    fs.pendingSelectSubtitleLabel = null
                    if (option == null) {
                        fs.disableSubtitleForFile = true
                        record = record.copy(subtitlesDisabled = true)
                        disableSubtitle(player)
                    } else {
                        fs.disableSubtitleForFile = false
                        record = record.copy(subtitlesDisabled = false)
                        selectTrack(player, option)
                    }
                    if (ss.rememberSubtitle && option != null) {
                        val lang = languageFamily(option.language)
                        PlayerLanguage.entries.firstOrNull { it.key == lang }?.let {
                            ss.preferredSubtitleLang = it
                            PlayerSettings.subtitleLang = it
                        }
                    }
                },
                onDisableSubtitleForFile = { disabled ->
                    fs.disableSubtitleForFile = disabled
                    record = record.copy(subtitlesDisabled = disabled)
                    if (disabled) disableSubtitle(player) else autoSelectSubtitle(player, ui, allExternalSubtitles, ss.preferredSubtitleLang, file.name, fs.onlineSubtitles)
                },
                onSubtitleBackdrop = {
                    ss.subtitleBackdrop = !ss.subtitleBackdrop
                    PlayerSettings.subtitleBackdrop = ss.subtitleBackdrop
                },
                onSubtitleFont = { delta ->
                    ss.subtitleFontSize = (ss.subtitleFontSize + delta).coerceIn(20, 72)
                    PlayerSettings.subtitleFontSize = ss.subtitleFontSize
                },
                onSubtitlePosition = { delta ->
                    ss.subtitlePosition = (ss.subtitlePosition + delta).coerceIn(0, 100)
                    PlayerSettings.subtitlePosition = ss.subtitlePosition
                },
                onSubtitleDelay = { delta ->
                    ss.subtitleDelay = (ss.subtitleDelay + delta).coerceIn(-60000, 60000)
                    PlayerSettings.subtitleDelayMs = ss.subtitleDelay
                    subtitleClock.setDelay(ss.subtitleDelay)
                },
                onPreferredSubtitleLang = { lang ->
                    ss.preferredSubtitleLang = lang
                    PlayerSettings.subtitleLang = lang
                    if (!fs.disableSubtitleForFile) autoSelectSubtitle(player, ui, allExternalSubtitles, lang, file.name, fs.onlineSubtitles)
                },
                onRememberSubtitle = {
                    ss.rememberSubtitle = !ss.rememberSubtitle
                    PlayerSettings.rememberSubtitle = ss.rememberSubtitle
                },
                onHwdec = { enabled ->
                    if (hwdec != enabled) {
                        fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                        hwdec = enabled
                        PlayerSettings.hwdec = enabled
                        showNotice(if (enabled) "已切换为硬件解码" else "已切换为软件解码")
                    }
                },
                onFfmpegAudioPrefer = { enabled ->
                    if (ffmpegAudioPrefer != enabled) {
                        fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                        ffmpegAudioPrefer = enabled
                        PlayerSettings.ffmpegAudioPrefer = enabled
                        showNotice(if (enabled) "已开启 FFmpeg 音频软解优先" else "已切换为系统默认音频解码")
                    }
                },
                onStereoDownmix = { enabled ->
                    if (stereoDownmix != enabled) {
                        fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                        stereoDownmix = enabled
                        PlayerSettings.stereoDownmix = enabled
                        showNotice(if (enabled) "已开启立体声下混" else "已关闭立体声下混（原声道输出）")
                    }
                },
                onAudioBoost = { boost ->
                    val clamped = boost.coerceIn(100, 300)
                    if (audioBoost != clamped) {
                        fs.pendingReloadPositionMs = player?.currentPosition?.coerceAtLeast(0L)
                        audioBoost = clamped
                        PlayerSettings.audioBoost = clamped
                    }
                },
                onImportLocalSubtitle = {
                    localSubtitlePicker.launch(arrayOf("*/*"))
                },
                onToggleAiSubtitle = {
                    ss.aiSubtitleEnabled = !ss.aiSubtitleEnabled
                    PlayerSettings.aiSubtitleEnabled = ss.aiSubtitleEnabled
                    fs.aiFailedSignature = ""
                    aiRetryAfterMs = 0L
                    aiTransientErrors = 0
                    if (ss.aiSubtitleEnabled && !aiSubtitleConfig.isConfigured) {
                        showNotice("已开启 AI 字幕（未填 API，当前仅本地规则清洗）")
                    } else if (ss.aiSubtitleEnabled) {
                        showNotice("已开启 AI 字幕翻译")
                    } else {
                        fs.aiPretranslateJob?.cancel()
                        showNotice("已关闭 AI 字幕翻译")
                    }
                },
                onAiSubtitleBilingual = { bilingual ->
                    ss.aiSubtitleBilingual = bilingual
                    PlayerSettings.aiSubtitleBilingual = bilingual
                },
                onAiSubtitleRemoveFillers = { enabled ->
                    ss.aiSubtitleRemoveFillers = enabled
                    PlayerSettings.aiSubtitleRemoveFillers = enabled
                    fs.aiPretranslateJob?.cancel()
                    fs.aiFailedSignature = ""
                    aiRetryAfterMs = 0L
                    aiTransientErrors = 0
                },
                onAiSubtitleRemoveSdh = { enabled ->
                    ss.aiSubtitleRemoveSdh = enabled
                    PlayerSettings.aiSubtitleRemoveSdh = enabled
                    fs.aiPretranslateJob?.cancel()
                    fs.aiFailedSignature = ""
                    aiRetryAfterMs = 0L
                    aiTransientErrors = 0
                },
                onAiSubtitleTargetLang = { lang ->
                    ss.aiSubtitleTargetLang = lang
                    PlayerSettings.aiSubtitleTargetLang = lang
                    fs.aiPretranslateJob?.cancel()
                    fs.aiFailedSignature = ""
                    aiRetryAfterMs = 0L
                    aiTransientErrors = 0
                },
                onAiSubtitlePretranslate = { startAiPretranslate() },
                onAiSubtitleCancelPretranslate = { fs.aiPretranslateJob?.cancel() },
                onlineSubtitleState = onlineSearchState,
                onOnlineSubtitleQueryChange = { q ->
                    onlineSearchState = onlineSearchState.copy(query = q)
                },
                onOnlineSubtitleSearch = { rawQuery ->
                    fs.onlineSearchJob?.cancel()
                    val q = rawQuery.trim()
                    if (q.isEmpty() && !pikpakSubtitleAvailable) {
                        onlineSearchState = onlineSearchState.copy(error = "请输入搜索关键词", searching = false)
                        return@PlayerMenuOverlay
                    }
                    onlineSearchState = onlineSearchState.copy(
                        query = q,
                        searching = true,
                        searchedOnce = true,
                        error = "",
                        warnings = emptyList(),
                        archiveEntries = emptyList(),
                        archiveName = "",
                        thunderEnabled = onlineSubtitleConfig.thunderEnabled,
                        subhdEnabled = onlineSubtitleConfig.subhdEnabled,
                        assrtEnabled = onlineSubtitleConfig.assrtEnabled,
                        assrtConfigured = onlineSubtitleConfig.isAssrtConfigured,
                        pikpakAvailable = pikpakSubtitleAvailable,
                    )
                    fs.onlineSearchJob = scope.launch {
                        try {
                            val currentVideoUrl = source?.url.orEmpty()
                            val videoHeaders = when {
                                providerNow == com.cloud123.app.core.CloudProvider.BAIDU && currentVideoUrl.isNotBlank() ->
                                    AppGraph.baiduHttp.downloadHeaders(
                                        forStreaming = currentVideoUrl.contains("/api/streaming", ignoreCase = true),
                                    )
                                providerNow == com.cloud123.app.core.CloudProvider.QUARK &&
                                    currentVideoUrl.isNotBlank() &&
                                    AppGraph.quarkHttp.isQuarkUrl(currentVideoUrl) ->
                                    AppGraph.quarkHttp.downloadHeaders(
                                        forStreaming = currentVideoUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
                                    )
                                else -> emptyMap()
                            }
                            val result = OnlineSubtitleService.searchAll(
                                query = q,
                                config = onlineSubtitleConfig,
                                videoUrl = currentVideoUrl,
                                fileSize = file.size,
                                pikpakFetcher = if (pikpakSubtitleAvailable) {
                                    {
                                        if (providerNow == com.cloud123.app.core.CloudProvider.PIKPAK) {
                                            AppGraph.pikpakFiles.cloudSubtitles(file.id, file.etag)
                                        } else {
                                            val gcid = com.cloud123.app.data.pikpak.PikPakFileBackend.normalizeGcid(file.etag)
                                                ?: com.cloud123.app.data.pikpak.PikPakFileBackend.normalizeGcid(
                                                    try {
                                                        AppGraph.guangyaFiles.info(file.id)?.etag.orEmpty()
                                                    } catch (cancel: CancellationException) {
                                                        throw cancel
                                                    } catch (err: Exception) {
                                                        throw com.cloud123.app.core.ApiException("获取光鸭视频 GCID 失败：${err.message ?: "网络异常"}")
                                                    },
                                                )
                                            if (gcid != null) {
                                                AppGraph.pikpakFiles.cloudSubtitlesByGcid(gcid)
                                            } else {
                                                emptyList()
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                                videoRequestHeaders = videoHeaders,
                            )
                            onlineSearchState = onlineSearchState.copy(
                                searching = false,
                                items = result.items,
                                computedCid = result.computedCid,
                                warnings = result.warnings,
                            )
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            throw cancel
                        } catch (err: Exception) {
                            onlineSearchState = onlineSearchState.copy(
                                searching = false,
                                error = err.message ?: "在线搜索失败",
                            )
                        }
                    }
                },
                onOnlineSubtitleDownload = { candidate ->
                    if (candidate.source == com.cloud123.app.data.OnlineSubtitleSource.SUBHD) {
                        fs.subhdDownloadCandidate = candidate
                        return@PlayerMenuOverlay
                    }
                    fs.onlineDownloadJob?.cancel()
                    onlineSearchState = onlineSearchState.copy(downloadingId = candidate.id, error = "")
                    fs.onlineDownloadJob = scope.launch {
                        try {
                            when (val result = OnlineSubtitleService.downloadSubtitle(candidate, onlineSubtitleConfig.assrtApiToken)) {
                                is OnlineSubtitleDownloadResult.Single -> {
                                    val saved = OnlineSubtitleCache.save(
                                        context = context,
                                        fileKey = aiFileKey,
                                        displayName = result.fileName,
                                        format = result.format,
                                        sourceLabel = candidate.source.label,
                                        language = candidate.language,
                                        utf8Bytes = result.utf8Bytes,
                                    )
                                    val savedPan = saved.toPanFile()
                                    val updatedOnline = fs.onlineSubtitles.filterNot { it.id == savedPan.id } + savedPan
                                    fs.onlineSubtitles = updatedOnline
                                    fs.pendingSelectSubtitleId = savedPan.id
                                    fs.pendingSelectSubtitleLabel = MediaSourceRepository.episodeDisplayName(savedPan.name)
                                    fs.disableSubtitleForFile = false
                                    record = record.copy(subtitlesDisabled = false)
                                    val engine = player
                                    val src = source
                                    if (engine != null && src != null) {
                                        val resumePos = engine.currentPosition.coerceAtLeast(0L)
                                        val wasPlaying = engine.playWhenReady
                                        val item = buildMediaItem(
                                            src,
                                            src.subtitles + fs.localSubtitles + updatedOnline,
                                            defaultSubtitleId = savedPan.id,
                                            overrideVideoUri = fs.activePikPakUri ?: fs.activeCandidateUrl,
                                            cacheKey = playbackCacheKey(file, account),
                                        )
                                        engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .build()
                                        engine.setMediaItem(item, resumePos)
                                        engine.prepare()
                                        engine.playWhenReady = wasPlaying
                                    }
                                    onlineSearchState = onlineSearchState.copy(downloadingId = "")
                                    closeMenu()
                                    showNotice("已加载在线字幕：${saved.name}")
                                }
                                is OnlineSubtitleDownloadResult.ArchiveChoices -> {
                                    onlineSearchState = onlineSearchState.copy(
                                        downloadingId = "",
                                        archiveName = result.archiveName,
                                        archiveSourceLabel = candidate.source.label,
                                        archiveLanguage = candidate.language,
                                        archiveEntries = result.entries,
                                    )
                                }
                            }
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            onlineSearchState = onlineSearchState.copy(downloadingId = "")
                            throw cancel
                        } catch (err: Exception) {
                            onlineSearchState = onlineSearchState.copy(
                                downloadingId = "",
                                error = err.message ?: "下载字幕失败",
                            )
                        }
                    }
                },
                onOnlineSubtitlePickArchiveEntry = { entry ->
                    if (fs.onlineDownloadJob?.isActive == true || onlineSearchState.downloadingId.isNotEmpty()) {
                        return@PlayerMenuOverlay
                    }
                    val archiveMarker = "archive:${entry.entryName}"
                    onlineSearchState = onlineSearchState.copy(
                        downloadingId = archiveMarker,
                        error = "",
                    )
                    fs.onlineDownloadJob = scope.launch {
                        try {
                            val saved = OnlineSubtitleCache.save(
                                context = context,
                                fileKey = aiFileKey,
                                displayName = entry.entryName,
                                format = entry.format,
                                sourceLabel = onlineSearchState.archiveSourceLabel.ifBlank { "伪射手" },
                                language = onlineSearchState.archiveLanguage,
                                utf8Bytes = entry.utf8Bytes,
                            )
                            val savedPan = saved.toPanFile()
                            val updatedOnline = fs.onlineSubtitles.filterNot { it.id == savedPan.id } + savedPan
                            fs.onlineSubtitles = updatedOnline
                            fs.pendingSelectSubtitleId = savedPan.id
                            fs.pendingSelectSubtitleLabel = MediaSourceRepository.episodeDisplayName(savedPan.name)
                            fs.disableSubtitleForFile = false
                            record = record.copy(subtitlesDisabled = false)
                            val engine = player
                            val src = source
                            if (engine != null && src != null) {
                                val resumePos = engine.currentPosition.coerceAtLeast(0L)
                                val wasPlaying = engine.playWhenReady
                                val item = buildMediaItem(
                                    src,
                                    src.subtitles + fs.localSubtitles + updatedOnline,
                                    defaultSubtitleId = savedPan.id,
                                    overrideVideoUri = fs.activePikPakUri ?: fs.activeCandidateUrl,
                                    cacheKey = playbackCacheKey(file, account),
                                )
                                engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .build()
                                engine.setMediaItem(item, resumePos)
                                engine.prepare()
                                engine.playWhenReady = wasPlaying
                            }
                            onlineSearchState = onlineSearchState.copy(
                                downloadingId = "",
                                archiveEntries = emptyList(),
                                archiveName = "",
                            )
                            closeMenu()
                            showNotice("已加载在线字幕：${saved.name}")
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (err: Exception) {
                            onlineSearchState = onlineSearchState.copy(error = err.message ?: "缓存字幕失败")
                        } finally {
                            if (onlineSearchState.downloadingId == archiveMarker) {
                                onlineSearchState = onlineSearchState.copy(downloadingId = "")
                            }
                        }
                    }
                },
                onOnlineSubtitleDismissArchive = {
                    onlineSearchState = onlineSearchState.copy(archiveEntries = emptyList(), archiveName = "")
                },
                onFillMode = { mode ->
                    fillMode = mode
                    PlayerSettings.fillMode = mode
                    if (aspectRatio.isNotEmpty()) {
                        aspectRatio = ""
                        PlayerSettings.aspectRatio = ""
                    }
                    fs.manualScale = 1f
                    fs.manualOffsetX = 0f
                    fs.manualOffsetY = 0f
                },
                onAspectRatio = { ratio ->
                    aspectRatio = ratio
                    PlayerSettings.aspectRatio = ratio
                    fs.manualScale = 1f
                    fs.manualOffsetX = 0f
                    fs.manualOffsetY = 0f
                },
                onToggleManualZoom = {
                    val next = !ss.manualZoomEnabled
                    ss.manualZoomEnabled = next
                    if (!next) {
                        fs.manualScale = 1f
                        fs.manualOffsetX = 0f
                        fs.manualOffsetY = 0f
                    }
                    showNotice(if (next) "已启用手动双指缩放" else "已禁用手动缩放")
                },
                onSelectScalePreset = { preset ->
                    fillMode = preset.fillMode
                    aspectRatio = preset.aspectRatio
                    PlayerSettings.fillMode = preset.fillMode
                    PlayerSettings.aspectRatio = preset.aspectRatio
                    fs.manualScale = 1f
                    fs.manualOffsetX = 0f
                    fs.manualOffsetY = 0f
                    showNotice("画面：${preset.label}")
                },
                castState = castState,
                onCastRefresh = { startCastScan() },
                onCastDevice = { device ->
                    val playUrl = source?.url.orEmpty()
                    if (playUrl.isBlank()) {
                        castState = castState.copy(error = "当前播放地址尚未就绪，请稍后重试")
                    } else {
                        val sessionGen = ++ss.castSessionGeneration
                        castState = castState.copy(busy = true, error = "")
                        scope.launch {
                            runCatching {
                                val mime = DlnaCaster.guessVideoMime(file.name, playUrl)
                                DlnaCaster.castMedia(device, playUrl, mediaDisplayTitle, mime)
                            }.onSuccess {
                                if (ss.castSessionGeneration != sessionGen) return@onSuccess
                                player?.pause()
                                castState = castState.copy(
                                    busy = false,
                                    activeDevice = device,
                                    playing = true,
                                    positionMs = ui.positionMs,
                                    durationMs = ui.durationMs,
                                    error = "",
                                )
                                startCastPolling(device, sessionGen)
                                showNotice("已投屏至「${device.name}」")
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                if (ss.castSessionGeneration != sessionGen) return@onFailure
                                castState = castState.copy(
                                    busy = false,
                                    error = err.message ?: "投屏失败，请重试",
                                )
                            }
                        }
                    }
                },
                onCastTogglePlay = {
                    val active = castState.activeDevice ?: return@PlayerMenuOverlay
                    val nextPlay = !castState.playing
                    val sessionGen = ss.castSessionGeneration
                    castState = castState.copy(busy = true, error = "")
                    scope.launch {
                        runCatching {
                            if (nextPlay) DlnaCaster.play(active) else DlnaCaster.pause(active)
                        }.onSuccess {
                            if (ss.castSessionGeneration != sessionGen) return@onSuccess
                            castState = castState.copy(busy = false, playing = nextPlay)
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            if (ss.castSessionGeneration != sessionGen) return@onFailure
                            castState = castState.copy(busy = false, error = err.message ?: "控制失败")
                        }
                    }
                },
                onCastSeekBy = { deltaMs ->
                    val active = castState.activeDevice ?: return@PlayerMenuOverlay
                    val maxDur = castState.durationMs.takeIf { it > 0L } ?: ui.durationMs
                    val target = (castState.positionMs + deltaMs).coerceIn(0L, if (maxDur > 0L) maxDur else Long.MAX_VALUE)
                    val sessionGen = ss.castSessionGeneration
                    castState = castState.copy(busy = true, error = "")
                    scope.launch {
                        runCatching { DlnaCaster.seek(active, target) }
                            .onSuccess {
                                if (ss.castSessionGeneration != sessionGen) return@onSuccess
                                castState = castState.copy(busy = false, positionMs = target)
                            }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                if (ss.castSessionGeneration != sessionGen) return@onFailure
                                castState = castState.copy(busy = false, error = err.message ?: "跳转失败")
                            }
                    }
                },
                onCastStop = {
                    val active = castState.activeDevice ?: return@PlayerMenuOverlay
                    val resumeMs = castState.positionMs
                    val stopGen = ++ss.castSessionGeneration
                    ss.castPollJob?.cancel()
                    castState = castState.copy(busy = true, error = "")
                    scope.launch {
                        val stopErr = runCatching { DlnaCaster.stop(active) }.exceptionOrNull()
                        if (stopErr is CancellationException) throw stopErr
                        if (ss.castSessionGeneration != stopGen) return@launch
                        castState = castState.copy(
                            busy = false,
                            activeDevice = null,
                            playing = false,
                            positionMs = 0L,
                            durationMs = 0L,
                            error = "",
                        )
                        if (resumeMs > 0L) player?.seekTo(resumeMs)
                        player?.play()
                        showNotice(
                            if (stopErr != null) "已本地退出投屏（设备停止失败：${stopErr.message ?: "请在电视端退出"}）"
                            else "已退出投屏",
                        )
                    }
                },
                onOpenSystemCast = {
                    closeMenu()
                    val opened = listOf(
                        Intent(Settings.ACTION_CAST_SETTINGS),
                        Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
                    ).any { intent ->
                        runCatching { context.startActivity(intent); true }.getOrDefault(false)
                    }
                    if (!opened) showNotice("当前系统不支持快捷打开无线投屏，请在系统设置中开启")
                },
                onOpenExternalPlayer = {
                    val playUrl = source?.url.orEmpty()
                    if (playUrl.isBlank()) {
                        showNotice("当前播放地址尚未就绪")
                    } else {
                        closeMenu()
                        player?.pause()
                        val mime = DlnaCaster.guessVideoMime(file.name, playUrl)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(playUrl), mime)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "选择外部播放器"))
                        }.onFailure {
                            showNotice("未找到可用的外部播放器")
                        }
                    }
                },
                onPlayMode = { mode ->
                    playMode = mode
                    PlayerSettings.playMode = mode
                    fs.autoNextCancelled = false
                },
                onSleepMinutes = { minutes ->
                    ss.sleepMinutes = minutes
                    ss.sleepEndAfterEpisode = false
                    ss.sleepJob?.cancel()
                    if (minutes > 0) {
                        ss.sleepJob = scope.launch {
                            delay(minutes * 60_000L)
                            player?.pause()
                            ss.sleepMinutes = 0
                        }
                    }
                },
                onSleepAfterEpisode = {
                    ss.sleepEndAfterEpisode = true
                    ss.sleepMinutes = 0
                    ss.sleepJob?.cancel()
                },
                onMarkIntro = { markIntroHere(record, ui) { updated -> record = updated } },
                onMarkOutro = { markOutroHere(record, ui) { updated -> record = updated } },
                onAdjustIntro = { delta ->
                    record = adjustMarks(record, delta, 0)
                },
                onAdjustOutro = { delta ->
                    record = adjustMarks(record, 0, delta)
                },
                onClearMarks = {
                    record = record.copy(introSeconds = 0, introStartSeconds = 0, outroSeconds = 0)
                },
                onSeekTo = { ms -> seekTo(ms) },
                onOnlineIntro = {
                    closeMenu()
                    // 未填 Key 时 OrganizePrefs 会落到内置 Key 兜底；只有用户主动清空保存后才为空。
                    val apiKey = OrganizePrefs.load(context).apiKey
                    if (apiKey.isBlank()) {
                        showNotice("TMDB Key 已被清空，请在整理设置里填写")
                    } else {
                        scope.launch {
                            showNotice("正在匹配在线片头片尾…")
                            val duration = ui.durationMs
                            runCatching {
                                AppGraph.introOutro.lookup(apiKey, file.name, duration, PlayerSettings.introSource)
                            }.onSuccess { result ->
                                if (result == null) {
                                    showNotice("在线数据源暂未收录这部片")
                                } else {
                                    val parts = buildList {
                                        if (result.introSeconds > 0) {
                                            add(
                                                if (result.introStartSeconds > 0) {
                                                    "片头 ${result.introStartSeconds}–${result.introSeconds}s"
                                                } else "片头 ${result.introSeconds}s",
                                            )
                                        }
                                        if (result.outroSeconds > 0) add("片尾 ${result.outroSeconds}s")
                                    }.joinToString(" · ")
                                    val hasManualMarks = record.introSeconds > 0 || record.outroSeconds > 0
                                    when {
                                        parts.isEmpty() ->
                                            // 只匹配到片尾但时长未加载：原始段已缓存，时长就绪后重查即可写入。
                                            showNotice("已匹配到片尾，时长加载后再次获取即可写入")
                                        !result.confident && hasManualMarks ->
                                            // 匹配靠文件名猜、可能选错条目：不静默覆盖手动标记。
                                            showNotice("在线匹配不确定（$parts），已保留手动标记；清除标记后可再获取")
                                        else -> {
                                            record = record.copy(
                                                introSeconds = result.introSeconds.takeIf { it > 0 } ?: record.introSeconds,
                                                introStartSeconds = if (result.introSeconds > 0) {
                                                    result.introStartSeconds
                                                } else record.introStartSeconds,
                                                outroSeconds = result.outroSeconds.takeIf { it > 0 } ?: record.outroSeconds,
                                            )
                                            if (playbackStore.save(record)) {
                                                fs.lastStored = record
                                                showNotice("${result.source}：$parts")
                                            } else {
                                                showNotice(playbackStore.storageError.ifBlank { "播放记录未保存，原有数据已保留" })
                                            }
                                        }
                                    }
                                }
                            }.onFailure { showNotice(it.message ?: "在线片头片尾匹配失败") }
                        }
                    }
                },
                onEpisode = { index ->
                    if (index in episodes.indices) switchEpisode(episodes[index])
                },
                onToggleAutoSkipIntro = {
                    ss.autoSkipIntro = !ss.autoSkipIntro
                    PlayerSettings.autoSkipIntro = ss.autoSkipIntro
                },
                onToggleAutoSkipOutro = {
                    ss.autoSkipOutro = !ss.autoSkipOutro
                    PlayerSettings.autoSkipOutro = ss.autoSkipOutro
                },
                onToggleProgress = {
                    ss.progressAlways = !ss.progressAlways
                    PlayerSettings.progressAlways = ss.progressAlways
                },
                onToggleCenterSeekButtons = {
                    ss.showCenterSeekButtons = !ss.showCenterSeekButtons
                    PlayerSettings.showCenterSeekButtons = ss.showCenterSeekButtons
                },
                onOpenMenu = { openMenu(it) },
                onShowNotice = { showNotice(it) },
            )
        }

        fs.subhdDownloadCandidate?.let { subhdCandidate ->
            SubhdWebViewOverlay(
                domain = onlineSubtitleConfig.subhdDomain,
                candidate = subhdCandidate,
                onDismiss = { fs.subhdDownloadCandidate = null },
                onDownloaded = { result ->
                    fs.subhdDownloadCandidate = null
                    when (result) {
                        is OnlineSubtitleDownloadResult.Single -> {
                            scope.launch {
                                try {
                                    val saved = OnlineSubtitleCache.save(
                                        context = context,
                                        fileKey = aiFileKey,
                                        displayName = result.fileName,
                                        format = result.format,
                                        sourceLabel = subhdCandidate.source.label,
                                        language = subhdCandidate.language,
                                        utf8Bytes = result.utf8Bytes,
                                    )
                                    val savedPan = saved.toPanFile()
                                    val updatedOnline = fs.onlineSubtitles.filterNot { it.id == savedPan.id } + savedPan
                                    fs.onlineSubtitles = updatedOnline
                                    fs.pendingSelectSubtitleId = savedPan.id
                                    fs.pendingSelectSubtitleLabel = MediaSourceRepository.episodeDisplayName(savedPan.name)
                                    fs.disableSubtitleForFile = false
                                    record = record.copy(subtitlesDisabled = false)
                                    val engine = player
                                    val src = source
                                    if (engine != null && src != null) {
                                        val resumePos = engine.currentPosition.coerceAtLeast(0L)
                                        val wasPlaying = engine.playWhenReady
                                        val item = buildMediaItem(
                                            src,
                                            src.subtitles + fs.localSubtitles + updatedOnline,
                                            defaultSubtitleId = savedPan.id,
                                            overrideVideoUri = fs.activePikPakUri ?: fs.activeCandidateUrl,
                                            cacheKey = playbackCacheKey(file, account),
                                        )
                                        engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .build()
                                        engine.setMediaItem(item, resumePos)
                                        engine.prepare()
                                        engine.playWhenReady = wasPlaying
                                    }
                                    onlineSearchState = onlineSearchState.copy(downloadingId = "")
                                    closeMenu()
                                    showNotice("已加载 SubHD 字幕并保存验证状态：${saved.name}")
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (err: Exception) {
                                    onlineSearchState = onlineSearchState.copy(error = err.message ?: "挂载 SubHD 字幕失败")
                                }
                            }
                        }
                        is OnlineSubtitleDownloadResult.ArchiveChoices -> {
                            onlineSearchState = onlineSearchState.copy(
                                downloadingId = "",
                                archiveName = result.archiveName,
                                archiveSourceLabel = subhdCandidate.source.label,
                                archiveLanguage = subhdCandidate.language,
                                archiveEntries = result.entries,
                            )
                        }
                    }
                },
            )
        }
    }
}

// ===== 播放器构建 =====

private data class BuiltPlayer(
    val player: ExoPlayer,
    val assHandler: AssHandler?,
    val pikpakSession: com.cloud123.app.data.pikpak.PikPakPlaybackSessionHandle? = null,
    val cacheUse: java.io.Closeable? = null,
)

@OptIn(UnstableApi::class)
private fun buildPlayer(
    context: Context,
    providerNow: CloudProvider,
    subtitleView: SubtitleView?,
    file: PanFile,
    ui: PlayerUi,
    hwdec: Boolean,
    ffmpegAudioPrefer: Boolean,
    stereoDownmix: Boolean,
    audioBoostPercent: Int,
    cacheLevel: PlayerCacheLevel,
    subtitles: List<PanFile>,
    subtitleClock: SubtitleClock,
    speedMeter: RealtimeSpeedMeter,
    fallbackUrl: String = "",
    isHlsStream: Boolean = false,
    baiduUserAgentOverride: String? = null,
    requestHeaders: Map<String, String> = emptyMap(),
    onPlaybackError: ((PlaybackException, Long) -> Boolean)? = null,
    onReady: () -> Unit = {},
    onVideoFormatDetected: (DolbyVisionProfile, Boolean, Int, Int) -> Unit = { _, _, _, _ -> },
    onEnded: () -> Unit,
    onVideoSize: (Int, Int) -> Unit,
    onTracksChanged: (Tracks) -> Unit,
    onCues: (List<CueLine>) -> Unit,
): BuiltPlayer {
    val transferListener = object : androidx.media3.datasource.TransferListener {
        override fun onTransferInitializing(
            source: androidx.media3.datasource.DataSource,
            dataSpec: androidx.media3.datasource.DataSpec,
            isNetwork: Boolean,
        ) = Unit

        override fun onTransferStart(
            source: androidx.media3.datasource.DataSource,
            dataSpec: androidx.media3.datasource.DataSpec,
            isNetwork: Boolean,
        ) = Unit

        override fun onBytesTransferred(
            source: androidx.media3.datasource.DataSource,
            dataSpec: androidx.media3.datasource.DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int,
        ) {
            if (isNetwork && bytesTransferred > 0) {
                speedMeter.addBytes(bytesTransferred.toLong())
            }
        }

        override fun onTransferEnd(
            source: androidx.media3.datasource.DataSource,
            dataSpec: androidx.media3.datasource.DataSpec,
            isNetwork: Boolean,
        ) = Unit
    }
    var cacheUse: java.io.Closeable? = null
    var pikpakSession: com.cloud123.app.data.pikpak.PikPakPlaybackSessionHandle? = null
    var assHandler: AssHandler? = null
    var engineForCleanup: ExoPlayer? = null
    try {
    val fallbackDataSourceFactory = if (requestHeaders.isNotEmpty()) {
        OkHttpDataSource.Factory(com.cloud123.app.data.sharedPlaybackHttp(AppGraph.http, requestHeaders)).apply {
            setTransferListener(transferListener)
        }
    } else {
        val lease = com.cloud123.app.data.PlaybackCache.acquire(
            context = context,
            level = cacheLevel,
            transferListener = transferListener,
            provider = providerNow,
            forceBypassCache = isHlsStream,
            baiduHls = isHlsStream,
            baiduUserAgentOverride = baiduUserAgentOverride,
        )
        cacheUse = lease
        lease?.value ?: com.cloud123.app.data.PlaybackCache.factory(
            context = context,
            level = cacheLevel,
            transferListener = transferListener,
            provider = providerNow,
            forceBypassCache = true,
            baiduHls = isHlsStream,
            baiduUserAgentOverride = baiduUserAgentOverride,
        )
    }
    pikpakSession = if (requestHeaders.isEmpty() && providerNow == CloudProvider.PIKPAK) {
        try {
            com.cloud123.app.data.pikpak.PikPakPlaybackSessionHandle.create(
                auth = AppGraph.pikpakAuth,
                file = file,
                cacheLevel = cacheLevel,
                onBackgroundError = { err -> recordPikPakPlaybackDiagnostic(context, providerNow, "sdkIoScope", err) },
            )
        } catch (error: Throwable) {
            recordPikPakPlaybackDiagnostic(context, providerNow, "createPikPakSession", error)
            null
        }
    } else {
        null
    }
    val dataSourceFactory = if (pikpakSession != null) {
        com.cloud123.app.data.pikpak.PikPakMultiConnDataSourceFactory(
            session = pikpakSession.session,
            fallbackFactory = fallbackDataSourceFactory,
            transferListener = transferListener,
            fallbackUrl = fallbackUrl,
            onFallback = { err -> recordPikPakPlaybackDiagnostic(context, providerNow, "fallbackToDirect", err) },
        )
    } else {
        fallbackDataSourceFactory
    }
    // GB 档位落盘缓存；解码前堆内存缓冲独立限制，避免大缓存导致 OOM。
    val maxBufferMs = (cacheLevel.readaheadSeconds * 1000).coerceIn(30_000, 60_000)
    val targetBytes = cacheLevel.maxBytes.coerceAtMost(128L * 1024 * 1024).toInt()
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            15_000,
            maxBufferMs,
            2_500,
            5_000,
        )
        .setTargetBufferBytes(targetBytes)
        .build()
    val renderers = object : NextRenderersFactory(context) {
        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: android.os.Handler,
            eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>,
        ) {
            val videoMode = if (hwdec) EXTENSION_RENDERER_MODE_ON else EXTENSION_RENDERER_MODE_PREFER
            super.buildVideoRenderers(
                context,
                videoMode,
                mediaCodecSelector,
                true,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs,
                out,
            )
        }

        override fun buildAudioRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
            enableDecoderFallback: Boolean,
            audioSink: AudioSink,
            eventHandler: android.os.Handler,
            eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener,
            out: ArrayList<Renderer>,
        ) {
            val audioMode = if (ffmpegAudioPrefer) EXTENSION_RENDERER_MODE_PREFER else EXTENSION_RENDERER_MODE_ON
            super.buildAudioRenderers(
                context,
                audioMode,
                mediaCodecSelector,
                true,
                audioSink,
                eventHandler,
                eventListener,
                out,
            )
        }

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink {
            val builder = DefaultAudioSink.Builder(context)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            if (stereoDownmix || audioBoostPercent != 100) {
                builder
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(false)
                    .setAudioProcessors(arrayOf(buildPlayerMixingProcessor(stereoDownmix, audioBoostPercent)))
            } else if (ffmpegAudioPrefer) {
                builder.setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            }
            return builder.build()
        }

        override fun buildTextRenderers(
            context: Context, output: TextOutput, outputLooper: android.os.Looper,
            extensionRendererMode: Int, out: ArrayList<Renderer>,
        ) {
            val first = out.size
            super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
            for (index in first until out.size) {
                val text = out[index]
                // 仅移动字幕时间轴，保留默认解码器、轨道选择和音视频时钟。
                out[index] = object : Renderer by text {
                    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                        text.render(subtitleClock.positionUs(positionUs), elapsedRealtimeUs)
                    }
                }
            }
        }
    }.apply {
        setEnableDecoderFallback(true)
        setExtensionRendererMode(
            if (ffmpegAudioPrefer) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
        )
        if (!hwdec) {
            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                DolbyVisionSupport.filterDecodersForSoftwareMode(
                    mimeType,
                    requiresSecureDecoder,
                    requiresTunnelingDecoder,
                )
            }
        }
    }
    val trackSelector = DefaultTrackSelector(context)
    // 默认不加载字幕轨：MKV 的 PGS 位图字幕解码会吃大量堆内存，等用户明确选择再开。
    trackSelector.parameters = trackSelector.parameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .build()
    assHandler = subtitleView?.let {
        AssHandler(
            AssRenderType.OVERLAY_OPEN_GL,
            AssHandlerConfig(maxRenderPixels = 1920 * 1080),
        )
    }
    val activeRenderers = assHandler?.let { renderers.withAssRenderersSupport(it) } ?: renderers
    val mediaSourceFactory = assHandler?.let { handler ->
        val parserFactory = AssSubtitleParserFactory(handler)
        DefaultMediaSourceFactory(
            dataSourceFactory,
            DefaultExtractorsFactory().withAssMkvSupport(parserFactory, handler),
        ).apply { setSubtitleParserFactory(parserFactory) }
    } ?: DefaultMediaSourceFactory(dataSourceFactory)
    val engine = ExoPlayer.Builder(context, activeRenderers)
        .setMediaSourceFactory(mediaSourceFactory)
        .setTrackSelector(trackSelector)
        .setLoadControl(loadControl)
        .build()
    engineForCleanup = engine
    if (assHandler != null) {
        subtitleView?.withAssSubtitleSupport(assHandler)
        assHandler.init(engine)
        // Preserve the existing subtitle-sync control for the libass overlay.
        val renderCallback = assHandler.videoTimeCallback
        assHandler.videoTimeCallback = { mediaTimeMs ->
            renderCallback?.invoke(subtitleClock.positionUs(mediaTimeMs * 1000L) / 1000L)
        }
    }
    engine.setAudioAttributes(
        androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(),
        true,
    )
    engine.setPlaybackSpeed(PlayerSettings.defaultSpeed)
    ui.speed = PlayerSettings.defaultSpeed

    engine.addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> ui.buffering = true
                Player.STATE_READY -> {
                    ui.buffering = false
                    ui.loading = false
                    ui.paused = !engine.isPlaying
                    if (engine.duration > 0) ui.durationMs = engine.duration
                    onReady()
                }
                Player.STATE_ENDED -> {
                    ui.completed = true
                    ui.playing = false
                    onEnded()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ui.playing = isPlaying
            ui.paused = !isPlaying && engine.playbackState == Player.STATE_READY
        }

        override fun onPlayerError(error: PlaybackException) {
            if (onPlaybackError?.invoke(error, engine.currentPosition.coerceAtLeast(0L)) == true) {
                return
            }
            ui.loading = false
            ui.buffering = false
            ui.error = if (requestHeaders.isEmpty()) friendlyPlaybackError(error) else {
                val status = extractHttpStatusCode(error)
                val mode = if ("Range" in requestHeaders) "Range 0-" else "普通 GET"
                val http = status?.let { " · HTTP $it" }.orEmpty()
                "${friendlyPlaybackError(error)}\nMedia3 ${error.errorCode} · 起播 $mode$http"
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            ui.videoWidth = videoSize.width
            ui.videoHeight = videoSize.height
            ui.videoPixelWidthHeightRatio = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
            ui.videoRotationDegrees = videoSize.unappliedRotationDegrees
            onVideoSize(videoSize.width, videoSize.height)
        }

        override fun onTracksChanged(tracks: Tracks) {
            onTracksChanged(tracks)
        }

        override fun onCues(cueGroup: CueGroup) {
            subtitleView?.setCues(cueGroup.cues)
            onCues(cueGroup.cues.mapNotNull { cue ->
                val text = cue.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) null else CueLine(text)
            })
        }

    })
    engine.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            ui.videoDecoderName = decoderName
        }

        override fun onAudioDecoderInitialized(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            ui.audioDecoderName = decoderName
        }

        override fun onVideoInputFormatChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) {
            if (!format.codecs.isNullOrBlank() || !format.sampleMimeType.isNullOrBlank()) {
                ui.videoCodec = (format.codecs ?: format.sampleMimeType).orEmpty()
            }
            if (!format.containerMimeType.isNullOrBlank()) {
                ui.container = format.containerMimeType.orEmpty()
            }
            val kbps = extractVideoBitrateKbps(format.averageBitrate, format.bitrate, format.peakBitrate)
            if (kbps > 0) ui.bitrateKbps = kbps
            if (format.frameRate.isFinite() && format.frameRate > 0f && format.frameRate <= 240f) {
                ui.frameRate = format.frameRate
            }
            val hdr = hdrBadgesOf(
                format.sampleMimeType,
                format.codecs,
                format.colorInfo?.colorTransfer ?: Format.NO_VALUE,
            )
            if (hdr.isNotEmpty()) ui.hdrFormats = hdr
        val dvProfile = DolbyVisionSupport.inferProfile(
                mimeType = format.sampleMimeType,
                codecs = format.codecs,
                fileName = file.name,
                colorTransfer = format.colorInfo?.colorTransfer ?: Format.NO_VALUE,
                colorSpace = format.colorInfo?.colorSpace ?: Format.NO_VALUE,
                colorRange = format.colorInfo?.colorRange ?: Format.NO_VALUE,
            )
            val hasDv = if (dvProfile != DolbyVisionProfile.NONE) DolbyVisionSupport.hasDolbyVisionDecoder() else true
            val colorSpace = format.colorInfo?.colorSpace ?: Format.NO_VALUE
            val colorRange = format.colorInfo?.colorRange ?: Format.NO_VALUE
            val initHead = format.initializationData.firstOrNull()?.take(24)
                ?.joinToString("") { "%02x".format(it) }.orEmpty()
            android.util.Log.i(
                "DolbyVision",
                "format container=${format.containerMimeType} mime=${format.sampleMimeType} codecs=${format.codecs} profile=$dvProfile hasDv=$hasDv cs=$colorSpace cr=$colorRange ct=${format.colorInfo?.colorTransfer} initCount=${format.initializationData.size} initHead=$initHead",
            )
            onVideoFormatDetected(dvProfile, hasDv, colorSpace, colorRange)
        }
    })
    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val frameRateEstimator = FrameRateEstimator()
    val lastPostedFpsMilli = java.util.concurrent.atomic.AtomicInteger(0)
    val hasFormatFps = java.util.concurrent.atomic.AtomicBoolean(false)
    val dvMetaLogged = java.util.concurrent.atomic.AtomicBoolean(false)
    engine.setVideoFrameMetadataListener { presentationTimeUs, _, format, mediaFormat ->
        if (!dvMetaLogged.getAndSet(true)) {
            val std = mediaFormat?.takeIf { it.containsKey(android.media.MediaFormat.KEY_COLOR_STANDARD) }
                ?.let { runCatching { it.getInteger(android.media.MediaFormat.KEY_COLOR_STANDARD) }.getOrDefault(-1) } ?: -1
            val rng = mediaFormat?.takeIf { it.containsKey(android.media.MediaFormat.KEY_COLOR_RANGE) }
                ?.let { runCatching { it.getInteger(android.media.MediaFormat.KEY_COLOR_RANGE) }.getOrDefault(-1) } ?: -1
            val trc = mediaFormat?.takeIf { it.containsKey(android.media.MediaFormat.KEY_COLOR_TRANSFER) }
                ?.let { runCatching { it.getInteger(android.media.MediaFormat.KEY_COLOR_TRANSFER) }.getOrDefault(-1) } ?: -1
            val dvP = DolbyVisionSupport.inferProfile(
                mimeType = format.sampleMimeType,
                codecs = format.codecs,
                fileName = file.name,
                colorTransfer = if (trc > 0) trc else (format.colorInfo?.colorTransfer ?: Format.NO_VALUE),
                colorSpace = if (std > 0) std else (format.colorInfo?.colorSpace ?: Format.NO_VALUE),
                colorRange = if (rng > 0) rng else (format.colorInfo?.colorRange ?: Format.NO_VALUE),
            )
            android.util.Log.i(
                "DolbyVision",
                "frameMeta hasMf=${mediaFormat != null} mime=${format.sampleMimeType} codecs=${format.codecs} profile=$dvP std=$std rng=$rng trc=$trc",
            )
            if (dvP == DolbyVisionProfile.PROFILE_5 && (std > 0 || rng > 0)) {
                val hasDv = DolbyVisionSupport.hasDolbyVisionDecoder()
                mainHandler.post { onVideoFormatDetected(dvP, hasDv, std, rng) }
            }
        }
        val mediaFormatFps = mediaFormat?.let { mf ->
            if (mf.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) {
                runCatching { mf.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
                    .getOrElse {
                        runCatching { mf.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() }.getOrDefault(0f)
                    }
            } else {
                0f
            }
        } ?: 0f
        val cleanMediaFormatFps = mediaFormatFps.takeIf { it.isFinite() && it > 0f && it <= 240f } ?: 0f
        val cleanFormatFps = format.frameRate.takeIf { it.isFinite() && it > 0f && it <= 240f } ?: 0f
        val authoritative = when {
            cleanMediaFormatFps > 0f -> cleanMediaFormatFps
            cleanFormatFps > 0f -> cleanFormatFps
            else -> 0f
        }
        val prevFps = lastPostedFpsMilli.get() / 1000f
        val detectedFps = when {
            authoritative > 0f && kotlin.math.abs(authoritative - prevFps) >= 0.1f -> {
                hasFormatFps.set(true)
                authoritative
            }
            !hasFormatFps.get() -> frameRateEstimator.recordFrame(presentationTimeUs)
            else -> null
        }
        if (detectedFps != null && detectedFps.isFinite() && detectedFps > 0f && detectedFps <= 240f &&
            kotlin.math.abs(detectedFps - prevFps) >= 0.1f
        ) {
            lastPostedFpsMilli.set((detectedFps * 1000f).toInt())
            val isAuthoritative = authoritative > 0f
            mainHandler.post {
                if (ui.frameRate <= 0f || isAuthoritative) {
                    ui.frameRate = detectedFps
                }
            }
        }
    }
    return BuiltPlayer(engine, assHandler, pikpakSession, cacheUse)
    } catch (error: Throwable) {
        runCatching { engineForCleanup?.release() }
        runCatching { cacheUse?.close() }
        runCatching { pikpakSession?.close() }
        runCatching { assHandler?.release() }
        throw error
    }
}

@Composable
private fun DolbyVisionProfile5Pill(
    correctionEnabled: Boolean,
    showSwitchHwdec: Boolean,
    showSwitchHls: Boolean,
    onToggleCorrection: () -> Unit,
    onSwitchHwdec: () -> Unit,
    onSwitchHls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MediaScrim)
            .padding(horizontal = Space.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (correctionEnabled) "杜比 P5 色彩校正已开" else "杜比 P5 未校正",
            color = MediaText,
            fontSize = FontSize.caption,
        )
        Text(
            text = if (correctionEnabled) "关闭" else "开启",
            color = MiuixTheme.colorScheme.primary,
            fontSize = FontSize.caption,
            modifier = Modifier.clickable(onClick = onToggleCorrection),
        )
        if (showSwitchHwdec) {
            Text(
                text = "切硬解",
                color = MiuixTheme.colorScheme.primary,
                fontSize = FontSize.caption,
                modifier = Modifier.clickable(onClick = onSwitchHwdec),
            )
        }
        if (showSwitchHls) {
            Text(
                text = "切转码",
                color = MiuixTheme.colorScheme.primary,
                fontSize = FontSize.caption,
                modifier = Modifier.clickable(onClick = onSwitchHls),
            )
        }
    }
}

@OptIn(UnstableApi::class)
private fun recordPikPakPlaybackDiagnostic(context: Context, provider: CloudProvider, stage: String, error: Throwable) {
    runCatching {
        if (provider != CloudProvider.PIKPAK) return
        val text = "${java.util.Date()} [$stage]\n${error.stackTraceToString()}\n"
        listOfNotNull(context.filesDir, context.getExternalFilesDir(null)).forEach { dir ->
            runCatching { java.io.File(dir, "pikpak_play_error.txt").writeText(text) }
        }
        android.util.Log.e("PikPakPlayback", "stage=$stage", error)
    }
}

@OptIn(UnstableApi::class)
private fun recordBaiduPlaybackDiagnostic(
    context: Context,
    attempt: com.cloud123.app.data.PlaybackAttempt,
    error: PlaybackException,
    attemptIndex: Int,
    totalAttempts: Int,
) {
    runCatching {
        val parsed = runCatching { Uri.parse(attempt.url) }.getOrNull()
        val safeTarget = if (parsed != null) "${parsed.scheme}://${parsed.host}${parsed.encodedPath}" else "unknown"
        val httpErr = findHttpError(error)
        val httpCode = httpErr?.responseCode?.toString() ?: "-"
        val bodySnippet = httpErr?.responseBody?.let { bytes ->
            runCatching { String(bytes, Charsets.UTF_8).replace(Regex("\\s+"), " ").trim().take(180) }.getOrDefault("")
        }.orEmpty()
        val uaMode = when {
            MediaSourceRepository.isHlsUrl(attempt.url) -> "browser-hls"
            !attempt.baiduUserAgentOverride.isNullOrBlank() -> attempt.baiduUserAgentOverride
            else -> "netdisk-p2sp"
        }
        val text = buildString {
            append("${java.util.Date()} [${attemptIndex + 1}/$totalAttempts]\n")
            append("target=$safeTarget\n")
            append("uaMode=$uaMode\n")
            append("errorCode=${error.errorCodeName} (${error.errorCode})\n")
            append("httpStatus=$httpCode\n")
            if (bodySnippet.isNotEmpty()) append("body=$bodySnippet\n")
            append("cause=${error.cause?.javaClass?.simpleName}: ${error.cause?.message.orEmpty().take(240)}\n\n")
        }
        listOfNotNull(context.filesDir, context.getExternalFilesDir(null)).forEach { dir ->
            runCatching { java.io.File(dir, "baidu_play_error.txt").appendText(text) }
        }
        android.util.Log.w("BaiduPlayback", "attempt=${attemptIndex + 1}/$totalAttempts target=$safeTarget ua=$uaMode code=${error.errorCodeName} http=$httpCode body=$bodySnippet")
    }
}

private fun playbackCacheKey(file: PanFile, account: String): String =
    "$account|${file.etag.ifEmpty { file.id }}"

private fun buildMediaItem(
    source: MediaSource,
    subtitles: List<PanFile>,
    defaultSubtitleId: String? = null,
    overrideVideoUri: String? = null,
    cacheKey: String? = null,
    fallbackName: String = "",
): MediaItem {
    val subtitlesConfig = subtitles.mapNotNull { subtitle ->
        val mime = subtitleMimeOf(subtitle.name) ?: return@mapNotNull null
        if (subtitle.downloadUrl.isEmpty()) return@mapNotNull null
        val isDefault = defaultSubtitleId != null && subtitle.id == defaultSubtitleId
        runCatching {
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.downloadUrl))
                .setMimeType(mime)
                .setLanguage(languageOfSubtitle(subtitle.name))
                .setLabel(MediaSourceRepository.episodeDisplayName(subtitle.name))
                .setId(subtitle.id)
                .setSelectionFlags(if (isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }.getOrNull()
    }
    val finalUri = overrideVideoUri ?: source.url
    val isHls = MediaSourceRepository.isHlsUrl(finalUri)
    val name = source.episodes.getOrNull(source.episodeIndex)?.name ?: fallbackName
    val resolvedMime = when {
        !source.mimeType.isNullOrBlank() -> source.mimeType
        isHls -> MimeTypes.APPLICATION_M3U8
        else -> playbackMimeTypeOf(name)
    }
    return MediaItem.Builder()
        .setUri(finalUri)
        .apply {
            if (!resolvedMime.isNullOrBlank()) {
                setMimeType(resolvedMime)
            }
            if (!isHls && source.mimeType != MimeTypes.APPLICATION_M3U8 && !cacheKey.isNullOrBlank()) {
                setCustomCacheKey(cacheKey)
            }
        }
        .setSubtitleConfigurations(subtitlesConfig)
        .build()
}

private fun subtitleMimeOf(name: String): String? = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "vtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "ttml" -> MimeTypes.APPLICATION_TTML
    else -> null
}

private fun languageOfSubtitle(name: String): String {
    val lower = name.lowercase(Locale.ROOT)
    return when {
        Regex("(zh|chs|cht|chi|简|繁|中字)").containsMatchIn(lower) -> "zh"
        Regex("(en|eng)").containsMatchIn(lower) -> "en"
        Regex("(ja|jpn|日)").containsMatchIn(lower) -> "ja"
        Regex("(ko|kor|韩)").containsMatchIn(lower) -> "ko"
        else -> ""
    }
}

// ===== 轨道 =====

@OptIn(UnstableApi::class)
private fun applyTrackState(ui: PlayerUi, tracks: Tracks, external: List<PanFile>) {
    val audio = mutableListOf<TrackOption>()
    val subtitle = mutableListOf<TrackOption>()
    var videoCount = 0
    var activeVideoFormat: androidx.media3.common.Format? = null
    var activeAudioFormat: androidx.media3.common.Format? = null
    tracks.groups.forEachIndexed { groupIndex, group ->
        val type = group.type
        for (index in 0 until group.length) {
            val supported = group.isTrackSupported(index)
            if (!supported && type != C.TRACK_TYPE_AUDIO) continue
            val format = group.getTrackFormat(index)
            val selected = group.isTrackSelected(index)
            when (type) {
                C.TRACK_TYPE_VIDEO -> {
                    videoCount += 1
                    if (selected || activeVideoFormat == null) activeVideoFormat = format
                }
                C.TRACK_TYPE_AUDIO -> {
                    if ((selected || activeAudioFormat == null) && supported) activeAudioFormat = format
                    val isDefault = (format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0
                    val langDetail = playerLanguageDisplay(format.language)
                    audio += TrackOption(
                        id = format.id ?: "audio-$groupIndex-$index",
                        label = formatAudioTrackTitle(
                            formatLabel = format.label,
                            language = format.language,
                            codecs = format.codecs,
                            mime = format.sampleMimeType,
                            channelCount = format.channelCount,
                            isDefault = isDefault,
                            fallbackIndex = audio.size + 1,
                        ),
                        detail = if (supported) langDetail else "$langDetail · 不支持硬解",
                        type = type,
                        groupIndex = groupIndex,
                        trackIndex = index,
                        language = format.language.orEmpty(),
                        selected = selected,
                        external = false,
                        mime = format.sampleMimeType.orEmpty(),
                        codecs = format.codecs.orEmpty(),
                        channelCount = format.channelCount.coerceAtLeast(0),
                        sampleRate = format.sampleRate.coerceAtLeast(0),
                        isDefault = isDefault,
                        supported = supported,
                    )
                }
                C.TRACK_TYPE_TEXT -> {
                    val isExternal = external.any { it.id == format.id } ||
                        external.any { MediaSourceRepository.episodeDisplayName(it.name) == format.label }
                    val isLocal = format.id?.startsWith("local-") == true ||
                        external.any { it.id.startsWith("local-") && it.id == format.id }
                    subtitle += TrackOption(
                        id = format.id ?: "text-$groupIndex-$index",
                        label = format.label ?: subtitleLabel(format, subtitle.size + 1),
                        detail = when {
                            isLocal -> "本地导入字幕"
                            isExternal -> "外挂字幕"
                            else -> playerLanguageDisplay(format.language)
                        },
                        type = type,
                        groupIndex = groupIndex,
                        trackIndex = index,
                        language = format.language.orEmpty(),
                        selected = selected,
                        external = isExternal,
                        mime = format.sampleMimeType.orEmpty(),
                    )
                }
            }
        }
    }
    ui.audioTracks = audio
    ui.subtitleTracks = subtitle
    ui.videoTrackCount = videoCount
    ui.audioTrackCount = audio.size
    ui.subtitleTrackCount = subtitle.size
    activeVideoFormat?.let { fmt ->
        ui.videoCodec = (fmt.codecs ?: fmt.sampleMimeType).orEmpty()
        ui.container = fmt.containerMimeType.orEmpty()
        val kbps = extractVideoBitrateKbps(fmt.averageBitrate, fmt.bitrate, fmt.peakBitrate)
        if (kbps > 0) ui.bitrateKbps = kbps
        if (fmt.frameRate.isFinite() && fmt.frameRate > 0f && fmt.frameRate <= 240f) ui.frameRate = fmt.frameRate
        ui.hdrFormats = hdrBadgesOf(
            fmt.sampleMimeType,
            fmt.codecs,
            fmt.colorInfo?.colorTransfer ?: Format.NO_VALUE,
        )
    }
    activeAudioFormat?.let { fmt ->
        ui.audioCodec = (fmt.codecs ?: fmt.sampleMimeType).orEmpty()
        ui.audioChannels = fmt.channelCount.coerceAtLeast(0)
        ui.audioSampleRate = fmt.sampleRate.coerceAtLeast(0)
    }
    videoCount
}

@OptIn(UnstableApi::class)
private fun selectTrack(player: ExoPlayer?, option: TrackOption): Boolean {
    val engine = player ?: return false
    val groups = engine.currentTracks.groups
    val indexed = groups.getOrNull(option.groupIndex)?.takeIf { it.type == option.type && option.trackIndex in 0 until it.length }
    val group = indexed ?: groups.firstOrNull { g ->
        if (g.type != option.type) return@firstOrNull false
        (0 until g.length).any { idx ->
            val f = g.getTrackFormat(idx)
            f.id == option.id || (option.label.isNotEmpty() && f.label == option.label)
        }
    } ?: return false
    val trackIdx = if (group === indexed) {
        option.trackIndex
    } else {
        (0 until group.length).firstOrNull { idx ->
            val f = group.getTrackFormat(idx)
            f.id == option.id || (option.label.isNotEmpty() && f.label == option.label)
        } ?: return false
    }
    if (option.type != C.TRACK_TYPE_AUDIO && !group.isTrackSupported(trackIdx)) return false
    engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(option.type, false)
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIdx))
        .build()
    return true
}

@OptIn(UnstableApi::class)
private fun disableAudio(player: ExoPlayer?) {
    val engine = player ?: return
    engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
        .build()
}

@OptIn(UnstableApi::class)
private fun disableSubtitle(player: ExoPlayer?) {
    val engine = player ?: return
    engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .build()
}

private fun isBitmapSubtitle(option: TrackOption): Boolean {
    val mime = option.mime.lowercase(Locale.ROOT)
    return mime == MimeTypes.APPLICATION_PGS ||
        mime == MimeTypes.APPLICATION_VOBSUB ||
        mime == MimeTypes.APPLICATION_DVBSUBS ||
        "pgs" in mime || "vobsub" in mime || "dvbsub" in mime
}

@OptIn(UnstableApi::class)
private fun autoSelectSubtitle(
    player: ExoPlayer?,
    ui: PlayerUi,
    subtitles: List<PanFile>,
    preferred: com.cloud123.app.core.PlayerLanguage,
    videoName: String,
    onlineSubtitles: List<PanFile> = emptyList(),
) {
    val engine = player ?: return
    val options = ui.subtitleTracks
    if (options.isEmpty()) return
    // 用户此前为当前视频下载并选择的在线字幕优先自动恢复（即使其文件名是哈希串）。
    val recentOnline = onlineSubtitles.lastOrNull()
    if (recentOnline != null) {
        val onlineMatch = findTargetSubtitleTrack(
            options = options,
            targetId = recentOnline.id,
            targetLabel = MediaSourceRepository.episodeDisplayName(recentOnline.name),
        )
        if (onlineMatch != null && selectTrack(engine, onlineMatch)) {
            return
        }
    }
    // 同名外挂字幕优先：只有匹配分 >= 80 才自动挂载，避免把别的剧集字幕挂上来。
    val best = subtitles.maxByOrNull { MediaSourceRepository.subtitleMatchScore(videoName, it.name) }
        ?.takeIf { MediaSourceRepository.subtitleMatchScore(videoName, it.name) >= 80 }
    if (best != null) {
        val label = MediaSourceRepository.episodeDisplayName(best.name)
        val externalOption = options.firstOrNull { it.external && it.label == label }
        if (externalOption != null) {
            selectTrack(engine, externalOption)
            return
        }
    }
    if (preferred != com.cloud123.app.core.PlayerLanguage.AUTO) {
        val match = options.firstOrNull { languageFamily(it.language) == preferred.key }
        if (match != null) {
            selectTrack(engine, match)
            return
        }
        // 内嵌轨语言未标注/非标准标记认不出来时不要直接关：
        // 先按标题关键词找，再退到第一条内嵌文本轨；位图轨（PGS/VobSub）仍不自动选，避免吃内存。
        val internalText = options.filter { !it.external && !isBitmapSubtitle(it) }
        val keywords = when (preferred.key) {
            "zh" -> listOf("中文", "简体", "繁体", "简中", "繁中", "中字", "chs", "cht", "chi", "zho")
            "en" -> listOf("english", "eng", "英语", "英文")
            "ja" -> listOf("japanese", "jpn", "日语", "日文")
            "ko" -> listOf("korean", "kor", "韩语", "韩文")
            else -> emptyList()
        }
        val byKeyword = internalText.firstOrNull { option ->
            val text = (option.label + " " + option.detail + " " + option.language).lowercase(Locale.ROOT)
            keywords.any { it in text }
        }
        val fallback = byKeyword ?: internalText.firstOrNull()
        if (fallback != null) {
            selectTrack(engine, fallback)
            return
        }
    }
    // 没有可用外挂字幕且未指定语言，或只有位图轨：保持关闭，避免 MKV 内嵌位图字幕吃内存。
    disableSubtitle(engine)
}

@OptIn(UnstableApi::class)
private fun autoSelectAudio(player: ExoPlayer?, ui: PlayerUi, preferred: com.cloud123.app.core.PlayerLanguage) {
    if (preferred == com.cloud123.app.core.PlayerLanguage.AUTO) return
    val engine = player ?: return
    val match = ui.audioTracks.firstOrNull { it.supported && languageFamily(it.language) == preferred.key }
        ?: ui.audioTracks.firstOrNull { languageFamily(it.language) == preferred.key }
        ?: return
    selectTrack(engine, match)
}

private fun languageFamily(code: String): String {
    val value = code.lowercase(Locale.ROOT).replace('_', '-')
    return when {
        value == "en" || value == "eng" || value.startsWith("en-") -> "en"
        value == "ja" || value == "jpn" || value.startsWith("ja-") -> "ja"
        value == "ko" || value == "kor" || value.startsWith("ko-") -> "ko"
        value == "zh" || value == "chi" || value == "zho" || value == "cn" || value == "cmn" || value.startsWith("zh-") -> "zh"
        else -> ""
    }
}

private fun languageLabel(language: String?): String = when (languageFamily(language.orEmpty())) {
    "zh" -> "中文"
    "en" -> "英语"
    "ja" -> "日语"
    "ko" -> "韩语"
    else -> language.orEmpty().ifEmpty { "未标注" }
}

private fun audioLabel(format: Format, index: Int): String {
    val label = format.label
    if (!label.isNullOrEmpty()) return label
    val lang = languageLabel(format.language)
    return "音轨 $index · $lang"
}

private fun subtitleLabel(format: Format, index: Int): String {
    val lang = languageLabel(format.language)
    return "字幕 $index · $lang"
}

// ===== 记录与时间 =====

private fun ratio(position: Long, duration: Long): Float =
    if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

private fun tapZone(x: Float, width: Float): Int = when {
    width <= 0 || x < 0 -> 0
    x < width / 3 -> -1
    x > width * 2 / 3 -> 1
    else -> 0
}

private fun hasEpisodes(episodes: List<PanFile>): Boolean = episodes.size > 1

private fun nextPlaybackIndex(mode: PlayMode, current: Int, count: Int): Int {
    if (count <= 0 || current < 0) return -1
    return when (mode) {
        PlayMode.SINGLE -> current
        PlayMode.LOOP -> (current + 1) % count
        PlayMode.SHUFFLE -> if (count <= 1) -1 else {
            val slot = (Math.random() * (count - 1)).toInt()
            if (slot >= current) slot + 1 else slot
        }
        PlayMode.SEQUENCE -> if (current + 1 < count) current + 1 else -1
        PlayMode.OFF -> -1
    }
}

// ===== 片头片尾 =====

private fun marksOf(record: PlaybackRecord): IntroOutroMarks = IntroOutroMarks(
    introStartMs = record.introStartSeconds.coerceAtLeast(0) * 1000L,
    introMs = record.introSeconds.coerceAtLeast(0) * 1000L,
    outroMs = record.outroSeconds.coerceAtLeast(0) * 1000L,
)

data class IntroOutroMarks(val introStartMs: Long, val introMs: Long, val outroMs: Long)

internal fun marksSummary(record: PlaybackRecord): String {
    if (record.introSeconds <= 0 && record.outroSeconds <= 0) return "未设置"
    val intro = if (record.introSeconds > 0) {
        if (record.introStartSeconds > 0) "片头 ${record.introStartSeconds}–${record.introSeconds}s"
        else "片头 ${record.introSeconds}s"
    } else ""
    val outro = if (record.outroSeconds > 0) "片尾 ${record.outroSeconds}s" else ""
    return listOf(intro, outro).filter { it.isNotEmpty() }.joinToString(" · ")
}

private fun skipButtonLabel(record: PlaybackRecord, ui: PlayerUi): String {
    if (!ui.controlsEnabled || ui.completed || !ui.playing) return ""
    val marks = marksOf(record)
    // 只在片头段内（开始~结束）显示，片头前的正片不显示也不跳。
    if (marks.introMs > 0 && ui.positionMs >= marks.introStartMs && ui.positionMs < marks.introMs) {
        return "跳过片头"
    }
    val outroStart = if (ui.durationMs > 0 && marks.outroMs > 0) ui.durationMs - marks.outroMs else -1
    if (outroStart > 0 && ui.positionMs >= outroStart) return "跳过片尾"
    return ""
}

private fun skipCurrentSegment(record: PlaybackRecord, player: ExoPlayer?, ui: PlayerUi) {
    val marks = marksOf(record)
    val target = when {
        marks.introMs > 0 && ui.positionMs >= marks.introStartMs && ui.positionMs < marks.introMs -> marks.introMs
        // 跳过片尾是跳到结尾（触发播完/自动下一集），不是拉回片尾开头。
        ui.durationMs > 0 && marks.outroMs > 0 -> ui.durationMs
        else -> return
    }
    player?.seekTo(target)
    ui.positionMs = target
}

/**
 * 心跳自动跳过：片头段内跳到片头结束；进片尾段跳到结尾，
 * 由既有播完逻辑接自动下一集/循环/完成卡片（按播放模式）。
 * [skipIntro]/[skipOutro] 已包含各自的自动+立即开关与「只跳一次」状态。
 */
private fun applyAutoSkipIfNeeded(
    player: ExoPlayer,
    record: PlaybackRecord,
    ui: PlayerUi,
    skipIntro: Boolean,
    skipOutro: Boolean,
    onIntroSkipped: () -> Unit,
    onOutroSkipped: () -> Unit,
) {
    if (!player.isPlaying) return
    val marks = marksOf(record)
    val position = player.currentPosition
    if (skipIntro && marks.introMs > 0 && position >= marks.introStartMs && position < marks.introMs) {
        onIntroSkipped()
        player.seekTo(marks.introMs)
        ui.positionMs = marks.introMs
        return
    }
    if (skipOutro && marks.outroMs > 0 && ui.durationMs > 0) {
        val outroStart = ui.durationMs - marks.outroMs
        if (outroStart > 0 && position >= outroStart && position < ui.durationMs) {
            onOutroSkipped()
            player.seekTo(ui.durationMs)
            ui.positionMs = ui.durationMs
        }
    }
}

private fun markIntroHere(record: PlaybackRecord, ui: PlayerUi, update: (PlaybackRecord) -> Unit) {
    if (ui.durationMs <= 0 || ui.completed) return
    val limit = (ui.durationMs - record.outroSeconds * 1000L - 1000).coerceAtLeast(0)
    val seconds = (ui.positionMs.coerceIn(0, limit) / 1000).toInt()
    // 手动标记只标结束，开始按从头算，清掉在线数据的旧开始时间。
    update(record.copy(introSeconds = seconds, introStartSeconds = 0))
}

private fun markOutroHere(record: PlaybackRecord, ui: PlayerUi, update: (PlaybackRecord) -> Unit) {
    if (ui.durationMs <= 0) return
    val start = (record.introSeconds * 1000L + 1000).coerceAtMost(ui.positionMs.coerceIn(0, ui.durationMs))
    val seconds = ((ui.durationMs - start) / 1000).toInt().coerceAtLeast(0)
    update(record.copy(outroSeconds = seconds))
}

private fun adjustMarks(record: PlaybackRecord, introDelta: Int, outroDelta: Int): PlaybackRecord {
    val intro = (record.introSeconds + introDelta).coerceAtLeast(0)
    return record.copy(
        introSeconds = intro,
        // 结束调到 0 视为清除片头（含开始）；开始不越过结束。
        introStartSeconds = if (intro == 0) 0 else record.introStartSeconds.coerceIn(0, intro),
        outroSeconds = (record.outroSeconds + outroDelta).coerceAtLeast(0),
    )
}

// ===== 小工具 =====

@OptIn(UnstableApi::class)
private fun findHttpError(error: Throwable?): androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException? {
    var cursor = error
    repeat(6) {
        if (cursor == null) return null
        if (cursor is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
            return cursor
        }
        cursor = cursor.cause
    }
    return null
}

@OptIn(UnstableApi::class)
private fun extractHttpStatusCode(error: Throwable?): Int? = findHttpError(error)?.responseCode

private fun friendlyPlaybackError(error: PlaybackException): String {
    val httpCode = extractHttpStatusCode(error)
    return when {
        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && httpCode != null ->
            if (httpCode == 403) "播放失败（HTTP 403）：网盘拒绝访问，请重试或检查登录状态"
            else "播放失败（HTTP $httpCode）：视频地址已失效或暂不可用，请重试"
        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "播放失败：视频地址已失效，请返回重试"
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            "播放失败：视频格式可能不受支持，或播放链接无效，请检查格式或链接后重试"
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "播放失败：解码器无法播放该视频，可切换软解后重试"
        else -> "播放失败：${error.errorCodeName}"
    }
}

private fun resolutionLabelOf(ui: PlayerUi): String {
    val height = ui.videoHeight
    return when {
        height >= 2160 -> "2160P"
        height >= 1440 -> "1440P"
        height >= 1080 -> "1080P"
        height >= 720 -> "720P"
        height >= 480 -> "480P"
        height > 0 -> "${height}P"
        else -> ""
    }
}

internal fun mediaChipsOf(ui: PlayerUi, hwdec: Boolean): List<String> {
    val chips = mutableListOf<String>()
    chips += if (hwdec) "HW" else "SW"
    codecLabel(ui.videoCodec).takeIf { it.isNotEmpty() }?.let { chips += it }
    resolutionLabelOf(ui).takeIf { it.isNotEmpty() }?.let { chips += it }
    if (ui.frameRate > 0) chips += "${ui.frameRate.roundToInt()}FPS"
    if (ui.bitrateKbps > 0) chips += "${ui.bitrateKbps}kbps"
    return chips.take(5)
}

private fun codecLabel(codecs: String): String {
    val value = codecs.lowercase(Locale.ROOT)
    return when {
        value.startsWith("avc") || value.startsWith("h264") -> "H264"
        value.startsWith("hev") || value.startsWith("hvc") || value.startsWith("h265") -> "H265"
        value.startsWith("av01") -> "AV1"
        value.startsWith("vp09") || value.startsWith("vp9") -> "VP9"
        value.startsWith("mp4a") -> "AAC"
        value.startsWith("opus") -> "OPUS"
        value.startsWith("flac") -> "FLAC"
        else -> codecs.substringBefore('.').uppercase(Locale.ROOT).take(8)
    }
}

private fun Context.findPlayerActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private fun hideSystemBars(activity: Activity?, hidden: Boolean) {
    val act = activity ?: return
    val controller = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
    if (hidden) {
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    } else {
        controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }
}

private fun currentBrightness(activity: Activity?): Float {
    val value = activity?.window?.attributes?.screenBrightness ?: -1f
    return if (value < 0f) 0.5f else value.coerceIn(0.05f, 1f)
}

private fun setBrightness(activity: Activity?, value: Float) {
    val window = activity?.window ?: return
    val attributes = window.attributes
    attributes.screenBrightness = value.coerceIn(0.05f, 1f)
    window.attributes = attributes
}

private fun resetBrightness(activity: Activity?) {
    val window = activity?.window ?: return
    val attributes = window.attributes
    attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    window.attributes = attributes
}

private fun currentVolume(context: Context): Float {
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return manager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
}

private fun setVolume(context: Context, value: Float) {
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    manager.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).roundToInt().coerceIn(0, max), 0)
}

private fun applyAutoOrientation(activity: Activity?, width: Int, height: Int) {
    val act = activity ?: return
    if (width <= 0 || height <= 0) return
    act.requestedOrientation = if (width >= height) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
}

internal fun buildStereoDownmixMatrix(inputChannels: Int): ChannelMixingMatrix {
    if (inputChannels <= 1) return ChannelMixingMatrix.create(1, 1)
    if (inputChannels == 2) return ChannelMixingMatrix.create(2, 2)
    return runCatching { ChannelMixingMatrix.createForConstantPower(inputChannels, 2) }.getOrElse {
        // 非常规奇声道数兜底：左/中 -> L，右/中 -> R，保持恒定总功率系数。
        val coeffs = FloatArray(inputChannels * 2)
        for (ch in 0 until inputChannels) {
            when {
                ch == 0 -> coeffs[ch * 2] = 1f
                ch == 1 -> coeffs[ch * 2 + 1] = 1f
                ch == 2 -> {
                    coeffs[ch * 2] = 0.7071f
                    coeffs[ch * 2 + 1] = 0.7071f
                }
                ch % 2 == 1 -> coeffs[ch * 2] = 0.5f
                else -> coeffs[ch * 2 + 1] = 0.5f
            }
        }
        ChannelMixingMatrix(inputChannels, 2, coeffs)
    }
}

internal fun buildIdentityMixingMatrix(channels: Int): ChannelMixingMatrix {
    val count = channels.coerceAtLeast(1)
    val coeffs = FloatArray(count * count) { idx -> if (idx / count == idx % count) 1f else 0f }
    return ChannelMixingMatrix(count, count, coeffs)
}

internal fun buildPlayerMixingMatrices(
    stereoDownmix: Boolean,
    audioBoostPercent: Int,
): List<ChannelMixingMatrix> {
    val gain = audioBoostPercent.coerceIn(50, 300) / 100f
    return (1..8).map { ch ->
        val base = if (stereoDownmix && ch >= 3) {
            buildStereoDownmixMatrix(ch)
        } else {
            buildIdentityMixingMatrix(ch)
        }
        base.scaleBy(gain)
    }
}

@OptIn(UnstableApi::class)
internal fun buildPlayerMixingProcessor(
    stereoDownmix: Boolean,
    audioBoostPercent: Int,
): ChannelMixingAudioProcessor = ChannelMixingAudioProcessor().apply {
    buildPlayerMixingMatrices(stereoDownmix, audioBoostPercent).forEach(::putChannelMixingMatrix)
}

private fun resolvePickedDisplayName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)?.trim().orEmpty()
                    if (name.isNotEmpty()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
        ?: "local_subtitle.srt"
}
