package com.cloud123.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.PlayMode
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerSettings
import com.cloud123.app.data.DlnaDevice
import com.cloud123.app.data.ExtractedSubtitleEntry
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.data.PlaybackRecord
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 浮层需要的偏好快照（调用方持有可变的 UI 状态）。 */
data class PlayerSettingsSnapshot(
    val hwdec: Boolean = true,
    val ffmpegAudioPrefer: Boolean = true,
    val stereoDownmix: Boolean = true,
    val audioBoost: Int = 100,
    val fillMode: FillMode = FillMode.FIT,
    val aspectRatio: String = "",
    val manualZoomEnabled: Boolean = false,
    val playMode: PlayMode = PlayMode.SEQUENCE,
    val sleepMinutes: Int = 0,
    val endAfterEpisode: Boolean = false,
    val autoSkipIntro: Boolean = true,
    val autoSkipOutro: Boolean = true,
    val progressAlways: Boolean = false,
    val showCenterSeekButtons: Boolean = false,
    val subtitleFontSize: Int = 38,
    val subtitlePosition: Int = 10,
    val subtitleDelay: Int = 0,
    val subtitleBackdrop: Boolean = false,
    val preferredSubtitleLang: PlayerLanguage = PlayerLanguage.AUTO,
    val rememberSubtitle: Boolean = true,
    val rememberAudio: Boolean = true,
    val disableSubtitleForFile: Boolean = false,
    val aiSubtitleEnabled: Boolean = false,
    val aiSubtitleBilingual: Boolean = true,
    val aiSubtitleRemoveFillers: Boolean = true,
    val aiSubtitleRemoveSdh: Boolean = true,
    val aiSubtitleTargetLang: PlayerLanguage = PlayerLanguage.ZH,
    val aiSubtitleConfigured: Boolean = false,
    val aiSubtitleCanPretranslate: Boolean = false,
    val aiSubtitlePretranslating: Boolean = false,
    val aiSubtitleStatus: String = "",
    val sourceLabel: String = "",
    val mediaTitle: String = "",
    val fileName: String = "",
    val fileSize: Long = 0L,
    val mediaOverview: String = "",
)

/** 局域网投屏弹窗状态。 */
data class CastPanelState(
    val scanning: Boolean = false,
    val devices: List<DlnaDevice> = emptyList(),
    val activeDevice: DlnaDevice? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val busy: Boolean = false,
    val error: String = "",
)

private val PopoverSurface = Color(0xF8F7F8FA)
private val PopoverBorder = Color(0x18000000)
private val PopoverDivider = Color(0x12000000)
private val PopoverText = Color(0xFF15171C)
private val PopoverTextSecondary = Color(0xFF6B7280)
internal val PopoverAccent: Color @Composable get() = com.cloud123.app.ui.theme.fixedSurfaceAccent(dark = false)
private val PopoverTagBg = Color(0x0E000000)

private val DrawerSurface = Color(0xF21B1C22)
private val DrawerBorder = Color.White.copy(alpha = 0.12f)
private val DrawerDivider = Color.White.copy(alpha = 0.08f)
private val DrawerChipBg = Color(0xFF2D2F38)
private val DrawerText = Color.White
private val DrawerTextSecondary = Color.White.copy(alpha = 0.60f)

private val CornerCardRadius = 22.dp

internal data class CornerOverlayLayout(
    val widthDp: Float,
    val maxHeightDp: Float,
    val bottomPaddingDp: Float,
)

// 将遮罩和卡片同时限制在控制栏上方，导航栏已包含在实测高度内。
// 子页的 imePadding 只需补足超出控制栏的键盘高度。
internal fun Modifier.abovePortraitControls(height: Dp?): Modifier {
    if (height == null) return this
    val reserved = PaddingValues(bottom = height)
    return padding(reserved).consumeWindowInsets(reserved)
}

internal fun cornerOverlayLayout(
    maxWidthDp: Float,
    maxHeightDp: Float,
    abovePortraitControls: Boolean = false,
): CornerOverlayLayout {
    val landscape = !abovePortraitControls && maxWidthDp > maxHeightDp
    return if (landscape) {
        CornerOverlayLayout(
            widthDp = (maxWidthDp * 0.36f).coerceIn(308f, 368f),
            maxHeightDp = (maxHeightDp - 158f).coerceIn(210f, 300f),
            bottomPaddingDp = 88f,
        )
    } else {
        CornerOverlayLayout(
            widthDp = (maxWidthDp * 0.78f).coerceIn(290f, 356f),
            maxHeightDp = if (abovePortraitControls) (maxHeightDp - 64f).coerceIn(0f, 460f)
                else (maxHeightDp * 0.44f).coerceIn(250f, 390f),
            bottomPaddingDp = if (abovePortraitControls) 0f else 104f,
        )
    }
}

@Composable
fun PlayerMenuOverlay(
    menu: PlayerMenu,
    ui: PlayerUi,
    record: PlaybackRecord,
    settings: PlayerSettingsSnapshot,
    episodes: List<PanFile>,
    episodeIndex: Int,
    onClose: () -> Unit,
    onSpeed: (Float) -> Unit,
    onCustomSpeed: (Float) -> Unit,
    onSelectAudio: (TrackOption) -> Unit,
    onDisableAudio: () -> Unit,
    onRememberAudio: () -> Unit,
    onSelectSubtitle: (TrackOption?) -> Unit,
    onDisableSubtitleForFile: (Boolean) -> Unit,
    onSubtitleBackdrop: () -> Unit,
    onSubtitleFont: (Int) -> Unit,
    onSubtitlePosition: (Int) -> Unit,
    onSubtitleDelay: (Int) -> Unit,
    onPreferredSubtitleLang: (PlayerLanguage) -> Unit,
    onRememberSubtitle: () -> Unit,
    onHwdec: (Boolean) -> Unit,
    onFillMode: (FillMode) -> Unit,
    onAspectRatio: (String) -> Unit,
    onToggleManualZoom: () -> Unit = {},
    onSelectScalePreset: (VideoScalePreset) -> Unit = { preset ->
        onFillMode(preset.fillMode)
        if (preset.aspectRatio.isNotEmpty()) onAspectRatio(preset.aspectRatio)
    },
    castState: CastPanelState = CastPanelState(),
    onCastRefresh: () -> Unit = {},
    onCastDevice: (DlnaDevice) -> Unit = {},
    onCastTogglePlay: () -> Unit = {},
    onCastSeekBy: (Long) -> Unit = {},
    onCastStop: () -> Unit = {},
    onOpenSystemCast: () -> Unit = {},
    onOpenExternalPlayer: () -> Unit = {},
    onPlayMode: (PlayMode) -> Unit,
    onSleepMinutes: (Int) -> Unit,
    onSleepAfterEpisode: () -> Unit,
    onMarkIntro: () -> Unit,
    onMarkOutro: () -> Unit,
    onAdjustIntro: (Int) -> Unit,
    onAdjustOutro: (Int) -> Unit,
    onClearMarks: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOnlineIntro: () -> Unit,
    onEpisode: (Int) -> Unit,
    onToggleAutoSkipIntro: () -> Unit,
    onToggleAutoSkipOutro: () -> Unit,
    onToggleProgress: () -> Unit,
    onToggleCenterSeekButtons: () -> Unit = {},
    onOpenMenu: (PlayerMenu) -> Unit = {},
    onShowNotice: (String) -> Unit = {},
    onFfmpegAudioPrefer: (Boolean) -> Unit = {},
    onStereoDownmix: (Boolean) -> Unit = {},
    onAudioBoost: (Int) -> Unit = {},
    onImportLocalSubtitle: () -> Unit = {},
    onToggleAiSubtitle: () -> Unit = {},
    onAiSubtitleBilingual: (Boolean) -> Unit = {},
    onAiSubtitleRemoveFillers: (Boolean) -> Unit = {},
    onAiSubtitleRemoveSdh: (Boolean) -> Unit = {},
    onAiSubtitleTargetLang: (PlayerLanguage) -> Unit = {},
    onAiSubtitlePretranslate: () -> Unit = {},
    onAiSubtitleCancelPretranslate: () -> Unit = {},
    onlineSubtitleState: OnlineSubtitlePanelState = OnlineSubtitlePanelState(),
    onOnlineSubtitleQueryChange: (String) -> Unit = {},
    onOnlineSubtitleSearch: (String) -> Unit = {},
    onOnlineSubtitleDownload: (OnlineSubtitleCandidate) -> Unit = {},
    onOnlineSubtitlePickArchiveEntry: (ExtractedSubtitleEntry) -> Unit = {},
    onOnlineSubtitleDismissArchive: () -> Unit = {},
    portraitControlsHeight: Dp? = null,
) {
    when (menu) {
        PlayerMenu.NONE, PlayerMenu.VARIANT -> Unit
        PlayerMenu.INTRO_OUTRO_QUICK -> QuickIntroOutroOverlay(
            record = record,
            autoSkipIntro = settings.autoSkipIntro,
            autoSkipOutro = settings.autoSkipOutro,
            onClose = onClose,
            onOpenDetail = { onOpenMenu(PlayerMenu.INTRO_OUTRO) },
            onMarkIntro = {
                onMarkIntro()
                onShowNotice("已标记当前位置为片头结束")
            },
            onMarkOutro = {
                onMarkOutro()
                onShowNotice("已标记当前位置为片尾开始")
            },
        )
        PlayerMenu.SUBTITLE -> SubtitleCornerOverlay(
            portraitControlsHeight = portraitControlsHeight,
            ui = ui,
            settings = settings,
            onClose = onClose,
            onSelect = onSelectSubtitle,
            onDisableForFile = onDisableSubtitleForFile,
            onBackdrop = onSubtitleBackdrop,
            onFont = onSubtitleFont,
            onPosition = onSubtitlePosition,
            onDelay = onSubtitleDelay,
            onPreferredLang = onPreferredSubtitleLang,
            onRemember = onRememberSubtitle,
            onImportLocal = onImportLocalSubtitle,
            onToggleAiSubtitle = onToggleAiSubtitle,
            onAiSubtitleBilingual = onAiSubtitleBilingual,
            onAiSubtitleRemoveFillers = onAiSubtitleRemoveFillers,
            onAiSubtitleRemoveSdh = onAiSubtitleRemoveSdh,
            onAiSubtitleTargetLang = onAiSubtitleTargetLang,
            onAiSubtitlePretranslate = onAiSubtitlePretranslate,
            onAiSubtitleCancelPretranslate = onAiSubtitleCancelPretranslate,
            onlineSubtitleState = onlineSubtitleState,
            onOnlineSubtitleQueryChange = onOnlineSubtitleQueryChange,
            onOnlineSubtitleSearch = onOnlineSubtitleSearch,
            onOnlineSubtitleDownload = onOnlineSubtitleDownload,
            onOnlineSubtitlePickArchiveEntry = onOnlineSubtitlePickArchiveEntry,
            onOnlineSubtitleDismissArchive = onOnlineSubtitleDismissArchive,
        )
        PlayerMenu.AUDIO -> AudioCornerOverlay(
            ui = ui,
            settings = settings,
            onClose = onClose,
            onSelect = onSelectAudio,
            onDisable = onDisableAudio,
            onRemember = onRememberAudio,
            onFfmpegAudioPrefer = onFfmpegAudioPrefer,
            onStereoDownmix = onStereoDownmix,
            onAudioBoost = onAudioBoost,
        )
        PlayerMenu.SPEED -> SpeedCornerOverlay(
            current = ui.speed,
            onClose = onClose,
            onSpeed = onSpeed,
            onCustom = onCustomSpeed,
        )
        PlayerMenu.EPISODES -> EpisodesCornerOverlay(
            episodes = episodes,
            episodeIndex = episodeIndex,
            onEpisode = onEpisode,
            onClose = onClose,
        )
        PlayerMenu.SETTINGS -> SettingsHubCornerOverlay(
            ui = ui,
            record = record,
            settings = settings,
            onClose = onClose,
            onOpenMenu = onOpenMenu,
            onToggleProgress = onToggleProgress,
            onToggleCenterSeekButtons = onToggleCenterSeekButtons,
        )
        PlayerMenu.DECODE -> CornerSubMenuScaffold("解码方式", onBack = { onOpenMenu(PlayerMenu.SETTINGS) }, onClose = onClose) { accent ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DarkCornerSelectRow("硬件解码", "功耗更低、优先硬解", settings.hwdec, accent) { onHwdec(true) }
                DarkCornerSelectRow("软件解码", "兼容性更好，即时重建解码器", !settings.hwdec, accent) { onHwdec(false) }
            }
        }
        PlayerMenu.SCALE -> ScaleCornerOverlay(
            fillMode = settings.fillMode,
            aspectRatio = settings.aspectRatio,
            manualZoomEnabled = settings.manualZoomEnabled,
            onToggleManualZoom = onToggleManualZoom,
            onSelectPreset = { preset ->
                onSelectScalePreset(preset)
                onClose()
            },
            onClose = onClose,
        )
        PlayerMenu.CAST -> CastCornerOverlay(
            state = castState,
            onRefresh = onCastRefresh,
            onCastDevice = onCastDevice,
            onTogglePlay = onCastTogglePlay,
            onSeekBy = onCastSeekBy,
            onStop = onCastStop,
            onOpenSystemCast = onOpenSystemCast,
            onOpenExternalPlayer = onOpenExternalPlayer,
            onClose = onClose,
        )
        PlayerMenu.PLAY_MODE -> CornerSubMenuScaffold("播放模式", onBack = { onOpenMenu(PlayerMenu.SETTINGS) }, onClose = onClose) { accent ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(PlayMode.entries.size) { index ->
                    val mode = PlayMode.entries[index]
                    DarkCornerSelectRow(
                        title = mode.label,
                        detail = when (mode) {
                            PlayMode.SEQUENCE -> "播完自动下一集"
                            PlayMode.OFF -> "播完当前即停止"
                            PlayMode.SINGLE -> "当前视频单集循环"
                            PlayMode.LOOP -> "全部剧集列表循环"
                            PlayMode.SHUFFLE -> "同目录随机播放"
                        },
                        selected = settings.playMode == mode,
                        accentColor = accent,
                    ) { onPlayMode(mode) }
                }
            }
        }
        PlayerMenu.SLEEP -> SleepCornerOverlay(
            minutes = settings.sleepMinutes,
            endAfterEpisode = settings.endAfterEpisode,
            onMinutes = onSleepMinutes,
            onAfterEpisode = onSleepAfterEpisode,
            onBack = { onOpenMenu(PlayerMenu.SETTINGS) },
            onClose = onClose,
        )
        PlayerMenu.INTRO_OUTRO -> IntroOutroCornerOverlay(
            record = record,
            autoSkipIntro = settings.autoSkipIntro,
            autoSkipOutro = settings.autoSkipOutro,
            onMarkIntro = onMarkIntro,
            onMarkOutro = onMarkOutro,
            onAdjustIntro = onAdjustIntro,
            onAdjustOutro = onAdjustOutro,
            onClear = onClearMarks,
            onSeekTo = onSeekTo,
            onOnline = onOnlineIntro,
            onToggleAutoSkipIntro = onToggleAutoSkipIntro,
            onToggleAutoSkipOutro = onToggleAutoSkipOutro,
            onBack = { onOpenMenu(PlayerMenu.INTRO_OUTRO_QUICK) },
            onClose = onClose,
        )
        PlayerMenu.MEDIA_INFO -> MediaInfoDrawerOverlay(
            ui = ui,
            settings = settings,
            onClose = onClose,
        )
    }
}

@Composable
private fun FloatingCardBackdrop(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    portraitControlsHeight: Dp? = null,
    content: @Composable BoxWithConstraintsScopeAccess.() -> Unit,
) {
    val backdropInteraction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier = modifier.abovePortraitControls(portraitControlsHeight).fillMaxSize()) {
        val sizing = cornerOverlayLayout(maxWidth.value, maxHeight.value, abovePortraitControls = portraitControlsHeight != null)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        BoxWithConstraintsScopeAccess(this, sizing).content()
    }
}

private class BoxWithConstraintsScopeAccess(
    scope: androidx.compose.foundation.layout.BoxWithConstraintsScope,
    val sizing: CornerOverlayLayout,
) : androidx.compose.foundation.layout.BoxWithConstraintsScope by scope

@Composable
private fun FloatingPopoverCard(
    modifier: Modifier = Modifier,
    content: @Composable (accentColor: Color) -> Unit,
) {
    val cardInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(CornerCardRadius))
            .background(PopoverSurface)
            .border(0.7.dp, PopoverBorder, RoundedCornerShape(CornerCardRadius))
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = {},
            ),
    ) {
        content(PopoverAccent)
    }
}

@Composable
private fun CornerSubMenuScaffold(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    leadingIcon: ImageVector? = null,
    portraitControlsHeight: Dp? = null,
    content: @Composable (accentColor: Color) -> Unit,
) {
    FloatingCardBackdrop(onDismiss = onClose, portraitControlsHeight = portraitControlsHeight) {
        FloatingPopoverCard(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = Space.md, bottom = sizing.bottomPaddingDp.dp)
                .width(sizing.widthDp.dp)
                .wrapContentHeight()
                .heightIn(max = sizing.maxHeightDp.dp),
        ) { accentColor ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.back, "返回", tint = PopoverText, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                } else if (leadingIcon != null) {
                    Icon(leadingIcon, null, tint = PopoverTextSecondary, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                }
                Text(
                    text = title,
                    color = PopoverText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.close1, "关闭", tint = PopoverTextSecondary, modifier = Modifier.size(17.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(PopoverDivider))
            content(accentColor)
        }
    }
}

/** 顶部闪电图标展开的「片头/片尾」快捷浮窗。 */
@Composable
private fun QuickIntroOutroOverlay(
    record: PlaybackRecord,
    autoSkipIntro: Boolean,
    autoSkipOutro: Boolean,
    onClose: () -> Unit,
    onOpenDetail: () -> Unit,
    onMarkIntro: () -> Unit,
    onMarkOutro: () -> Unit,
) {
    val statusText = when {
        autoSkipIntro && autoSkipOutro -> "开启（片头+片尾）"
        autoSkipIntro -> "仅跳过片头"
        autoSkipOutro -> "仅跳过片尾"
        else -> "关闭"
    }
    FloatingCardBackdrop(onDismiss = onClose) {
        FloatingPopoverCard(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 66.dp, end = Space.md)
                .width(sizing.widthDp.dp)
                .wrapContentHeight(),
        ) { _ ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clickable(onClick = onOpenDetail)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("跳过片头/片尾", color = PopoverText, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        val detail = if (record.introSeconds > 0 || record.outroSeconds > 0) {
                            "$statusText · ${marksSummary(record)}"
                        } else statusText
                        Text(detail, color = PopoverTextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(MiuixSymbols.chevronForward, "详情", tint = PopoverTextSecondary, modifier = Modifier.size(18.dp))
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(PopoverDivider))
                DarkCornerActionItem(
                    title = "标记片头",
                    detail = "将当前时间标记为片头结束",
                    onClick = onMarkIntro,
                )
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(PopoverDivider))
                DarkCornerActionItem(
                    title = "标记片尾",
                    detail = "将当前时间标记为片尾开始",
                    onClick = onMarkOutro,
                )
            }
        }
    }
}

private enum class SubtitlePopoverPage {
    ROOT,
    TRACKS,
    AI_SETTINGS,
    CONTROLS,
    ONLINE_SEARCH,
}

@Composable
internal fun SubtitleCornerOverlay(
    ui: PlayerUi,
    settings: PlayerSettingsSnapshot,
    onClose: () -> Unit,
    onSelect: (TrackOption?) -> Unit,
    onDisableForFile: (Boolean) -> Unit,
    onBackdrop: () -> Unit,
    onFont: (Int) -> Unit,
    onPosition: (Int) -> Unit,
    onDelay: (Int) -> Unit,
    onPreferredLang: (PlayerLanguage) -> Unit,
    onRemember: () -> Unit,
    onImportLocal: () -> Unit = {},
    onToggleAiSubtitle: () -> Unit = {},
    onAiSubtitleBilingual: (Boolean) -> Unit = {},
    onAiSubtitleRemoveFillers: (Boolean) -> Unit = {},
    onAiSubtitleRemoveSdh: (Boolean) -> Unit = {},
    onAiSubtitleTargetLang: (PlayerLanguage) -> Unit = {},
    onAiSubtitlePretranslate: () -> Unit = {},
    onAiSubtitleCancelPretranslate: () -> Unit = {},
    onlineSubtitleState: OnlineSubtitlePanelState = OnlineSubtitlePanelState(),
    onOnlineSubtitleQueryChange: (String) -> Unit = {},
    onOnlineSubtitleSearch: (String) -> Unit = {},
    onOnlineSubtitleDownload: (OnlineSubtitleCandidate) -> Unit = {},
    onOnlineSubtitlePickArchiveEntry: (ExtractedSubtitleEntry) -> Unit = {},
    onOnlineSubtitleDismissArchive: () -> Unit = {},
    portraitControlsHeight: Dp? = null,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf(SubtitlePopoverPage.ROOT) }
    val selectedIndex = subtitleSelectionIndex(ui.subtitleTracks, settings.disableSubtitleForFile)
    val activeTrack = if (selectedIndex >= 0) ui.subtitleTracks.getOrNull(selectedIndex) else null

    if (page == SubtitlePopoverPage.ONLINE_SEARCH) {
        OnlineSubtitleSearchOverlay(
            state = onlineSubtitleState,
            portraitControlsHeight = portraitControlsHeight,
            onBack = { page = SubtitlePopoverPage.ROOT },
            onClose = onClose,
            onQueryChange = onOnlineSubtitleQueryChange,
            onSearch = onOnlineSubtitleSearch,
            onDownload = onOnlineSubtitleDownload,
            onPickArchiveEntry = onOnlineSubtitlePickArchiveEntry,
            onDismissArchive = onOnlineSubtitleDismissArchive,
            modifier = modifier,
        )
        return
    }

    if (page == SubtitlePopoverPage.TRACKS) {
        CornerSubMenuScaffold(
            title = if (ui.subtitleTracks.isEmpty()) "字幕轨道" else "字幕轨道 (${ui.subtitleTracks.size})",
            onBack = { page = SubtitlePopoverPage.ROOT },
            onClose = onClose,
            portraitControlsHeight = portraitControlsHeight,
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                if (ui.subtitleTracks.isEmpty() && ui.subtitleTrackCount == 0) {
                    item {
                        Text(
                            "暂无内封或外挂字幕，可返回点击「导入本地字幕」添加 .srt / .ass / .vtt。",
                            color = PopoverTextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        )
                    }
                } else if (ui.subtitleTracks.isEmpty() && ui.subtitleTrackCount > 0) {
                    item {
                        Text(
                            "检测到 ${ui.subtitleTrackCount} 条字幕轨，但当前设备或解码器暂不支持显示，可尝试导入本地字幕或在线搜索。",
                            color = PopoverTextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        )
                    }
                } else {
                    items(ui.subtitleTracks.size) { index ->
                        val track = ui.subtitleTracks[index]
                        CompactTrackRow(
                            title = track.label,
                            detail = track.detail,
                            selected = selectedIndex == index,
                            accentColor = accentColor,
                            onClick = { onSelect(track) },
                        )
                        if (index < ui.subtitleTracks.lastIndex) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(0.6.dp).background(PopoverDivider))
                        }
                    }
                }
                item {
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(PopoverDivider))
                    CompactTrackRow(
                        title = "关闭字幕",
                        detail = if (selectedIndex == -1) "当前已关闭" else "",
                        selected = selectedIndex == -1,
                        accentColor = accentColor,
                        onClick = { onDisableForFile(!settings.disableSubtitleForFile) },
                    )
                }
            }
        }
        return
    }

    if (page == SubtitlePopoverPage.AI_SETTINGS) {
        val targetLangs = listOf(PlayerLanguage.ZH, PlayerLanguage.EN, PlayerLanguage.JA, PlayerLanguage.KO)
        CornerSubMenuScaffold(
            title = "AI 字幕设置",
            onBack = { page = SubtitlePopoverPage.ROOT },
            onClose = onClose,
            portraitControlsHeight = portraitControlsHeight,
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                item {
                    CompactCornerToggleRow("AI 字幕翻译", settings.aiSubtitleEnabled, accentColor, onToggleAiSubtitle)
                }
                item {
                    CompactCornerToggleRow("去除语气词", settings.aiSubtitleRemoveFillers, accentColor) {
                        onAiSubtitleRemoveFillers(!settings.aiSubtitleRemoveFillers)
                    }
                }
                item {
                    CompactCornerToggleRow("去除听障词（SDH）", settings.aiSubtitleRemoveSdh, accentColor) {
                        onAiSubtitleRemoveSdh(!settings.aiSubtitleRemoveSdh)
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("显示模式", color = PopoverText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        listOf(true to "双语对照", false to "仅译文").forEach { (isBilingual, label) ->
                            val selected = settings.aiSubtitleBilingual == isBilingual
                            Text(
                                text = label,
                                color = if (selected) accentColor else PopoverText,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (selected) accentColor.copy(alpha = 0.14f) else PopoverTagBg)
                                    .clickable { onAiSubtitleBilingual(isBilingual) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("目标语言", color = PopoverTextSecondary, fontSize = 12.5.sp)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            targetLangs.forEach { lang ->
                                val selected = settings.aiSubtitleTargetLang == lang
                                Text(
                                    text = lang.label,
                                    color = if (selected) accentColor else PopoverText,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(if (selected) accentColor.copy(alpha = 0.14f) else PopoverTagBg)
                                        .clickable { onAiSubtitleTargetLang(lang) }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
                if (settings.aiSubtitleCanPretranslate && settings.aiSubtitleConfigured) {
                    item {
                        TextButton(
                            text = if (settings.aiSubtitlePretranslating) "取消整份预译" else "整份预译当前字幕",
                            colors = ButtonDefaults.textButtonColors(
                                color = accentColor.copy(alpha = 0.14f),
                                textColor = accentColor,
                            ),
                            minHeight = 36.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (settings.aiSubtitlePretranslating) onAiSubtitleCancelPretranslate()
                                else onAiSubtitlePretranslate()
                            },
                        )
                    }
                }
                val noteText = when {
                    settings.aiSubtitleStatus.isNotBlank() -> settings.aiSubtitleStatus
                    !settings.aiSubtitleConfigured -> "未配置 AI 接口：当前仅按开关执行本地语气词与听障词清洗，可在「播放设置 → AI 字幕翻译」填写 API。"
                    else -> "已就绪：播放时自动边译边缓存，外挂字幕可整份预译。"
                }
                item {
                    Text(
                        text = noteText,
                        color = PopoverTextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
        return
    }

    if (page == SubtitlePopoverPage.CONTROLS) {
        CornerSubMenuScaffold(
            title = "字幕控制",
            onBack = { page = SubtitlePopoverPage.ROOT },
            onClose = onClose,
            portraitControlsHeight = portraitControlsHeight,
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { CompactCornerToggleRow("字幕背景底板", settings.subtitleBackdrop, accentColor, onBackdrop) }
                item { CompactCornerStepperRow("字幕大小", "${settings.subtitleFontSize}", { onFont(-2) }, { onFont(2) }) }
                item { CompactCornerStepperRow("字幕位置", "${settings.subtitlePosition}%", { onPosition(-5) }, { onPosition(5) }) }
                item { CompactCornerStepperRow("字幕延迟", "${settings.subtitleDelay}ms", { onDelay(-100) }, { onDelay(100) }) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("首选字幕语言", color = PopoverTextSecondary, fontSize = 13.sp)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PlayerLanguage.entries.forEach { language ->
                                val selected = settings.preferredSubtitleLang == language
                                Text(
                                    text = language.label,
                                    color = if (selected) accentColor else PopoverText,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(if (selected) accentColor.copy(alpha = 0.14f) else PopoverTagBg)
                                        .clickable { onPreferredLang(language) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val currentSubtitleSummary = when {
        selectedIndex == -1 -> if (ui.subtitleTracks.isEmpty()) "暂无可用字幕" else "已关闭 · 共 ${ui.subtitleTracks.size} 轨"
        activeTrack != null -> activeTrack.label
        else -> "点击选择字幕"
    }

    FloatingCardBackdrop(onDismiss = onClose, modifier = modifier, portraitControlsHeight = portraitControlsHeight) {
        FloatingPopoverCard(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = Space.md, bottom = sizing.bottomPaddingDp.dp)
                .width(sizing.widthDp.dp)
                .wrapContentHeight()
                .heightIn(max = sizing.maxHeightDp.dp),
        ) { _ ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable { page = SubtitlePopoverPage.TRACKS }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("字幕", color = PopoverText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = currentSubtitleSummary,
                                color = PopoverTextSecondary,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(MiuixSymbols.chevronForward, "选择字幕轨道", tint = PopoverTextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "AI 字幕翻译 · ${if (settings.aiSubtitleEnabled) "开" else "关"}",
                        detail = if (settings.aiSubtitleEnabled) {
                            buildList {
                                add(if (settings.aiSubtitleBilingual) "双语" else "仅译文")
                                if (settings.aiSubtitleRemoveFillers) add("去语气词")
                                if (settings.aiSubtitleRemoveSdh) add("去听障词")
                            }.joinToString(" · ")
                        } else "",
                        onClick = onToggleAiSubtitle,
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "AI 字幕设置",
                        detail = if (!settings.aiSubtitleConfigured) "未配置 API（可本地清洗）" else settings.aiSubtitleStatus,
                        showChevron = true,
                        onClick = { page = SubtitlePopoverPage.AI_SETTINGS },
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "记住所选字幕语言 · ${if (settings.rememberSubtitle) "开" else "关"}",
                        onClick = onRemember,
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "字幕控制",
                        showChevron = true,
                        onClick = { page = SubtitlePopoverPage.CONTROLS },
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "导入本地字幕",
                        onClick = onImportLocal,
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    val onlineDetail = buildList {
                        if (onlineSubtitleState.pikpakAvailable) add("PikPak")
                        if (onlineSubtitleState.thunderEnabled) add("迅雷")
                        if (onlineSubtitleState.subhdEnabled) add("SubHD")
                        if (onlineSubtitleState.assrtEnabled && onlineSubtitleState.assrtConfigured) add("伪射手")
                    }.joinToString(" · ")
                    PopoverActionRow(
                        title = "在线搜索字幕",
                        detail = onlineDetail,
                        showChevron = true,
                        onClick = {
                            page = SubtitlePopoverPage.ONLINE_SEARCH
                            if (!onlineSubtitleState.searchedOnce && !onlineSubtitleState.searching) {
                                onOnlineSubtitleSearch(onlineSubtitleState.query)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun AudioCornerOverlay(
    ui: PlayerUi,
    settings: PlayerSettingsSnapshot,
    onClose: () -> Unit,
    onSelect: (TrackOption) -> Unit,
    onDisable: () -> Unit,
    onRemember: () -> Unit,
    onFfmpegAudioPrefer: (Boolean) -> Unit = {},
    onStereoDownmix: (Boolean) -> Unit = {},
    onAudioBoost: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        CornerSubMenuScaffold(
            title = "音轨与音频解码",
            onBack = { showSettings = false },
            onClose = onClose,
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CompactCornerToggleRow("FFmpeg 音频优先", settings.ffmpegAudioPrefer, accentColor) {
                            onFfmpegAudioPrefer(!settings.ffmpegAudioPrefer)
                        }
                        Text(
                            "优先用内置 FFmpeg 解码 TrueHD / E-AC-3 / Atmos / AC-3 / DTS，解决无声问题。",
                            color = PopoverTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CompactCornerToggleRow("多声道立体声下混", settings.stereoDownmix, accentColor) {
                            onStereoDownmix(!settings.stereoDownmix)
                        }
                        Text(
                            "将 5.1 / 7.1 环绕声转为立体声 PCM，避免外放或蓝牙耳机丢人声。",
                            color = PopoverTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
                item {
                    CompactCornerStepperRow(
                        title = "音量增益",
                        value = "${settings.audioBoost}%",
                        onMinus = { onAudioBoost((settings.audioBoost - 25).coerceIn(100, 300)) },
                        onPlus = { onAudioBoost((settings.audioBoost + 25).coerceIn(100, 300)) },
                    )
                }
                item { CompactCornerToggleRow("记住所选音轨语言", settings.rememberAudio, accentColor, onRemember) }
            }
        }
        return
    }

    val audioDisabled = ui.audioTracks.isNotEmpty() && ui.audioTracks.none { it.selected }
    FloatingCardBackdrop(onDismiss = onClose, modifier = modifier) {
        FloatingPopoverCard(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = Space.md, bottom = sizing.bottomPaddingDp.dp)
                .width(sizing.widthDp.dp)
                .wrapContentHeight()
                .heightIn(max = sizing.maxHeightDp.dp),
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                if (ui.audioTracks.isEmpty()) {
                    item {
                        Text(
                            "暂无可选音轨",
                            color = PopoverTextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        )
                    }
                } else {
                    items(ui.audioTracks.size) { index ->
                        val track = ui.audioTracks[index]
                        CompactTrackRow(
                            title = track.label,
                            detail = track.detail,
                            selected = track.selected,
                            accentColor = accentColor,
                            onClick = { onSelect(track) },
                        )
                        if (index < ui.audioTracks.lastIndex) {
                            PopoverHairlineDivider()
                        }
                    }
                }
                item { PopoverHairlineDivider() }
                item {
                    CompactTrackRow(
                        title = "关闭音轨",
                        detail = if (audioDisabled) "当前已静音" else "",
                        selected = audioDisabled,
                        accentColor = accentColor,
                        onClick = onDisable,
                    )
                }
                item { PopoverHairlineDivider() }
                item {
                    PopoverActionRow(
                        title = "音轨与音频解码设置",
                        showChevron = true,
                        onClick = { showSettings = true },
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedCornerOverlay(
    current: Float,
    onClose: () -> Unit,
    onSpeed: (Float) -> Unit,
    onCustom: (Float) -> Unit,
    initialCustom: () -> Float = { PlayerSettings.defaultSpeed },
) {
    var custom by remember { mutableStateOf(initialCustom()) }
    CornerSubMenuScaffold(
        title = "播放速度",
        onBack = null,
        onClose = onClose,
        leadingIcon = MiuixSymbols.speedGauge,
    ) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(PlayerSettings.SPEEDS.size) { index ->
                val speed = PlayerSettings.SPEEDS[index]
                DarkCornerSelectRow(
                    title = speedMenuLabel(speed),
                    detail = "",
                    selected = current == speed,
                    accentColor = accentColor,
                    onClick = { onSpeed(speed) },
                )
                if (index < PlayerSettings.SPEEDS.lastIndex) {
                    PopoverHairlineDivider()
                }
            }
            item {
                PopoverHairlineDivider()
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CompactCornerStepperRow(
                        title = "自定义倍速",
                        value = "${formatSpeedValue(custom)}x",
                        onMinus = { custom = (custom - 0.05f).coerceIn(0.25f, 8f) },
                        onPlus = { custom = (custom + 0.05f).coerceIn(0.25f, 8f) },
                    )
                    TextButton(
                        text = "应用 ${formatSpeedValue(custom)}x",
                        colors = ButtonDefaults.textButtonColors(color = accentColor.copy(alpha = 0.14f), textColor = accentColor),
                        minHeight = 38.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onCustom(custom) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodesCornerOverlay(
    episodes: List<PanFile>,
    episodeIndex: Int,
    onEpisode: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val state = rememberLazyListState()
    LaunchedEffect(episodeIndex) {
        if (episodeIndex >= 0) state.scrollToItem(episodeIndex.coerceAtLeast(0))
    }
    CornerSubMenuScaffold(
        title = "选集 · ${episodeIndex + 1} / ${episodes.size}",
        onBack = null,
        onClose = onClose,
        leadingIcon = MiuixSymbols.playlist,
    ) { accentColor ->
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            itemsIndexed(episodes) { index, item ->
                val selected = index == episodeIndex
                DarkCornerSelectRow(
                    title = MediaSourceRepositoryLabel(item.name, index),
                    detail = com.cloud123.app.data.MediaSourceRepository.episodeDisplayName(item.name),
                    selected = selected,
                    accentColor = accentColor,
                ) { onEpisode(index) }
                if (index < episodes.lastIndex) PopoverHairlineDivider()
            }
        }
    }
}

@Composable
private fun SettingsHubCornerOverlay(
    ui: PlayerUi,
    record: PlaybackRecord,
    settings: PlayerSettingsSnapshot,
    onClose: () -> Unit,
    onOpenMenu: (PlayerMenu) -> Unit,
    onToggleProgress: () -> Unit,
    onToggleCenterSeekButtons: () -> Unit = {},
) {
    CornerSubMenuScaffold(
        title = "播放设置",
        onBack = null,
        onClose = onClose,
        leadingIcon = MiuixSymbols.settings,
    ) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            item {
                DarkCornerActionItem("解码方式", if (settings.hwdec) "硬件解码（HW）" else "软件解码（SW）", showChevron = true) {
                    onOpenMenu(PlayerMenu.DECODE)
                }
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerActionItem(
                    "音轨与 FFmpeg 解码",
                    if (settings.ffmpegAudioPrefer) "FFmpeg 优先 · ${if (settings.stereoDownmix) "立体声下混" else "原声道"}" else "系统解码",
                    showChevron = true,
                ) { onOpenMenu(PlayerMenu.AUDIO) }
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerActionItem("画面缩放", currentScalePresetLabel(settings.fillMode, settings.aspectRatio), showChevron = true) {
                    onOpenMenu(PlayerMenu.SCALE)
                }
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerActionItem("播放模式", settings.playMode.label, showChevron = true) {
                    onOpenMenu(PlayerMenu.PLAY_MODE)
                }
            }
            item { PopoverHairlineDivider() }
            item {
                val sleepSummary = when {
                    settings.sleepMinutes > 0 -> "${settings.sleepMinutes} 分钟后暂停"
                    settings.endAfterEpisode -> "播完当前视频"
                    else -> "不启用"
                }
                DarkCornerActionItem("定时关闭", sleepSummary, showChevron = true) {
                    onOpenMenu(PlayerMenu.SLEEP)
                }
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerActionItem("片头片尾标记", marksSummary(record), showChevron = true) {
                    onOpenMenu(PlayerMenu.INTRO_OUTRO)
                }
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerIconActionRow(
                    icon = MiuixSymbols.movie,
                    title = "进度条常显",
                    trailingText = if (settings.progressAlways) "开" else "关",
                    selected = settings.progressAlways,
                    accentColor = accentColor,
                    onClick = onToggleProgress,
                )
            }
            item { PopoverHairlineDivider() }
            item {
                DarkCornerIconActionRow(
                    icon = MiuixSymbols.seekForwardCircle,
                    title = "中央快退/快进按钮",
                    trailingText = if (settings.showCenterSeekButtons) "开" else "关",
                    selected = settings.showCenterSeekButtons,
                    accentColor = accentColor,
                    onClick = onToggleCenterSeekButtons,
                )
            }
            item { PopoverHairlineDivider() }
            item {
                val infoSummary = mediaChipsOf(ui, settings.hwdec).joinToString(" · ").ifEmpty { "查看流媒体信息" }
                DarkCornerActionItem("播放信息", infoSummary, showChevron = true) {
                    onOpenMenu(PlayerMenu.MEDIA_INFO)
                }
            }
        }
    }
}

@Composable
private fun ScaleCornerOverlay(
    fillMode: FillMode,
    aspectRatio: String,
    manualZoomEnabled: Boolean,
    onToggleManualZoom: () -> Unit,
    onSelectPreset: (VideoScalePreset) -> Unit,
    onClose: () -> Unit,
) {
    FloatingCardBackdrop(onDismiss = onClose) {
        val portrait = maxHeight >= maxWidth
        val startPad = if (portrait) Space.md else 90.dp
        val topPad = 68.dp
        FloatingPopoverCard(
            modifier = if (portrait) {
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 68.dp, bottom = 160.dp)
                    .width(216.dp)
                    .wrapContentHeight()
                    .heightIn(max = (maxHeight - 210.dp).coerceAtLeast(220.dp))
            } else {
                Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = startPad, top = topPad)
                    .width(216.dp)
                    .wrapContentHeight()
                    .heightIn(max = (maxHeight - topPad - 20.dp).coerceAtLeast(220.dp))
            },
        ) { accentColor ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleManualZoom() }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (manualZoomEnabled) "手动缩放 [启用]" else "手动缩放 [禁用]",
                        color = if (manualZoomEnabled) accentColor else PopoverText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                PopoverHairlineDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                ) {
                    VIDEO_SCALE_PRESETS.forEach { preset ->
                        val selected = if (preset.aspectRatio.isNotEmpty()) {
                            aspectRatio == preset.aspectRatio
                        } else {
                            aspectRatio.isEmpty() && fillMode == preset.fillMode
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) accentColor.copy(alpha = .08f) else Color.Transparent)
                                .clickable { onSelectPreset(preset) }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.width(20.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (selected) {
                                    Icon(
                                        MiuixSymbols.ok,
                                        contentDescription = "已选中",
                                        tint = accentColor,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            Text(
                                text = preset.label,
                                color = if (selected) accentColor else PopoverText,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CastCornerOverlay(
    state: CastPanelState,
    onRefresh: () -> Unit,
    onCastDevice: (DlnaDevice) -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onStop: () -> Unit,
    onOpenSystemCast: () -> Unit,
    onOpenExternalPlayer: () -> Unit,
    onClose: () -> Unit,
) {
    FloatingCardBackdrop(onDismiss = onClose) {
        val compact = maxWidth < 520.dp
        val startPad = if (compact) Space.md else 48.dp
        val topPad = if (compact) 118.dp else 76.dp
        FloatingPopoverCard(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = startPad, top = topPad)
                .width(if (compact) (maxWidth - 32.dp).coerceAtMost(320.dp) else 312.dp)
                .wrapContentHeight()
                .heightIn(max = (maxHeight - topPad - 24.dp).coerceAtLeast(220.dp)),
        ) { accentColor ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MiuixSymbols.castScreen, null, tint = PopoverText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.activeDevice != null) "正在投屏" else "投屏到电视",
                    color = PopoverText,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (state.activeDevice == null) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !state.scanning && !state.busy, onClick = onRefresh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            MiuixSymbols.refresh,
                            contentDescription = "重新搜索",
                            tint = if (state.scanning) PopoverTextSecondary.copy(alpha = 0.4f) else PopoverTextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.close1, "关闭", tint = PopoverTextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(PopoverDivider))

            val active = state.activeDevice
            if (active != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(MiuixSymbols.tv, null, tint = accentColor, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = active.name,
                                color = PopoverText,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(if (state.playing) "播放中" else "已暂停")
                                    if (state.durationMs > 0L || state.positionMs > 0L) {
                                        append(" · ")
                                        append(formatClock(state.positionMs))
                                        if (state.durationMs > 0L) {
                                            append(" / ")
                                            append(formatClock(state.durationMs))
                                        }
                                    }
                                },
                                color = PopoverTextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    if (state.error.isNotBlank()) {
                        Text(state.error, color = Color(0xFFD93025), fontSize = 12.sp, maxLines = 2)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            text = "-15s",
                            onClick = { onSeekBy(-15_000L) },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors(
                                color = PopoverTagBg,
                                textColor = PopoverText,
                            ),
                            minWidth = 0.dp,
                            minHeight = 36.dp,
                        )
                        TextButton(
                            text = if (state.playing) "暂停" else "播放",
                            onClick = onTogglePlay,
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors(
                                color = accentColor,
                                textColor = Color.White,
                            ),
                            minWidth = 0.dp,
                            minHeight = 36.dp,
                        )
                        TextButton(
                            text = "+15s",
                            onClick = { onSeekBy(15_000L) },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors(
                                color = PopoverTagBg,
                                textColor = PopoverText,
                            ),
                            minWidth = 0.dp,
                            minHeight = 36.dp,
                        )
                    }
                    TextButton(
                        text = "退出投屏",
                        onClick = onStop,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(
                            color = Color(0x18D93025),
                            textColor = Color(0xFFD93025),
                        ),
                        minHeight = 38.dp,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                ) {
                    if (state.error.isNotBlank()) {
                        Text(
                            text = state.error,
                            color = Color(0xFFD93025),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            maxLines = 2,
                        )
                    }
                    when {
                        state.scanning && state.devices.isEmpty() -> {
                            Text(
                                text = "正在搜索同一 Wi-Fi 下的 DLNA 电视 / 盒子…",
                                color = PopoverTextSecondary,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                        state.devices.isEmpty() -> {
                            Text(
                                text = "暂未发现局域网 DLNA 设备。\n请确认电视/盒子与手机连接同一 Wi-Fi，或改用下方系统无线投屏。",
                                color = PopoverTextSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp),
                            ) {
                                itemsIndexed(state.devices, key = { _, d -> d.controlUrl }) { idx, device ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !state.busy) { onCastDevice(device) }
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(MiuixSymbols.tv, null, tint = accentColor, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = device.name,
                                                color = PopoverText,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val subtitle = listOf(device.manufacturer, device.host)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                            if (subtitle.isNotBlank()) {
                                                Text(
                                                    text = subtitle,
                                                    color = PopoverTextSecondary,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (idx < state.devices.lastIndex) PopoverHairlineDivider()
                                }
                            }
                        }
                    }
                    PopoverHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSystemCast() }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "系统无线投屏（Miracast）",
                            color = PopoverText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(MiuixSymbols.chevronForward, null, tint = PopoverTextSecondary, modifier = Modifier.size(16.dp))
                    }
                    PopoverHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenExternalPlayer() }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "外部播放器打开",
                            color = PopoverText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(MiuixSymbols.chevronForward, null, tint = PopoverTextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepCornerOverlay(
    minutes: Int,
    endAfterEpisode: Boolean,
    onMinutes: (Int) -> Unit,
    onAfterEpisode: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    CornerSubMenuScaffold("定时关闭", onBack = onBack, onClose = onClose) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            item { DarkCornerSelectRow("不启用", "", minutes == 0 && !endAfterEpisode, accentColor) { onMinutes(0) } }
            items(PlayerSettings.SLEEP_MINUTES.size) { idx ->
                PopoverHairlineDivider()
                val v = PlayerSettings.SLEEP_MINUTES[idx]
                DarkCornerSelectRow("$v 分钟", "", minutes == v, accentColor) { onMinutes(v) }
            }
            item {
                PopoverHairlineDivider()
                DarkCornerSelectRow("播完当前视频", "本集结束后暂停", endAfterEpisode, accentColor, onAfterEpisode)
            }
        }
    }
}

@Composable
private fun IntroOutroCornerOverlay(
    record: PlaybackRecord,
    autoSkipIntro: Boolean,
    autoSkipOutro: Boolean,
    onMarkIntro: () -> Unit,
    onMarkOutro: () -> Unit,
    onAdjustIntro: (Int) -> Unit,
    onAdjustOutro: (Int) -> Unit,
    onClear: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOnline: () -> Unit,
    onToggleAutoSkipIntro: () -> Unit,
    onToggleAutoSkipOutro: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    CornerSubMenuScaffold("片头片尾", onBack = onBack, onClose = onClose) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { CompactCornerToggleRow("自动跳过片头", autoSkipIntro, accentColor, onToggleAutoSkipIntro) }
            item { CompactCornerToggleRow("自动跳过片尾", autoSkipOutro, accentColor, onToggleAutoSkipOutro) }
            item { Box(Modifier.fillMaxWidth().height(0.6.dp).background(PopoverDivider)) }
            item {
                CompactCornerStepperRow(
                    "片头",
                    if (record.introStartSeconds > 0) "${record.introStartSeconds}–${record.introSeconds}s" else "${record.introSeconds}s",
                    { onAdjustIntro(-5) },
                    { onAdjustIntro(5) },
                )
            }
            item { CompactCornerStepperRow("片尾", "${record.outroSeconds}s", { onAdjustOutro(-5) }, { onAdjustOutro(5) }) }
            item { DarkCornerActionItem("标记片头为当前位置", "将当前时间设为片头结束", onClick = onMarkIntro) }
            item { DarkCornerActionItem("标记片尾为当前位置", "将当前时间设为片尾开始", onClick = onMarkOutro) }
            if (record.introSeconds > 0) {
                item { DarkCornerActionItem("跳到片头结束", "", onClick = { onSeekTo(record.introSeconds * 1000L) }) }
            }
            item { DarkCornerActionItem("从在线数据源匹配", "TMDB 片头片尾时间点", onClick = onOnline) }
            item { DarkCornerActionItem("清除片头片尾", "", onClick = onClear) }
        }
    }
}

/** 右侧深色圆角「播放信息」抽屉：对齐截图 1 样式与信息层级。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaInfoDrawerOverlay(
    ui: PlayerUi,
    settings: PlayerSettingsSnapshot,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fileName = settings.fileName
    val (effectiveBitrate, bitrateEstimated) = effectiveBitrateKbps(
        trackBitrateKbps = ui.bitrateKbps,
        fileSizeBytes = settings.fileSize,
        durationMs = ui.durationMs,
    )
    val bitrateLabel = formatBitrateTag(effectiveBitrate).let { base ->
        when {
            base.isEmpty() -> "未知"
            bitrateEstimated -> "~$base（平均）"
            else -> base
        }
    }
    val badges = buildList {
        containerTagOf(ui.container, fileName).takeIf { it.isNotEmpty() }?.let { add(it) }
        formatBitrateTag(effectiveBitrate).takeIf { it.isNotEmpty() }?.let { add(it) }
        formatExactFpsTag(ui.frameRate).takeIf { it.isNotEmpty() }?.let { add(it) }
        addAll(ui.hdrFormats)
        if (isEmpty()) {
            videoCodecTagOf(ui.videoCodec).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
    }
    val resLabel = when {
        ui.videoHeight > 0 && ui.videoWidth > 0 -> "${ui.videoHeight}p (${ui.videoWidth}×${ui.videoHeight})"
        ui.videoHeight > 0 -> "${ui.videoHeight}p"
        else -> "未知"
    }
    val videoCodecName = when {
        videoCodecTagOf(ui.videoCodec) == "H265" -> "HEVC"
        videoCodecTagOf(ui.videoCodec).isNotEmpty() -> videoCodecTagOf(ui.videoCodec)
        ui.videoCodec.isNotBlank() -> ui.videoCodec
        else -> "未知"
    }
    val audioCodecName = audioCodecDisplayName(ui.audioCodec, "").ifBlank { "未知" }
    val audioChannelsLabel = channelLayoutLabel(ui.audioChannels).ifBlank { "未知" }

    FloatingCardBackdrop(onDismiss = onClose, modifier = modifier) {
        val landscape = maxWidth > maxHeight
        val drawerWidth = if (landscape) (maxWidth * 0.42f).coerceIn(330.dp, 390.dp) else (maxWidth * 0.88f).coerceAtMost(380.dp)
        val drawerInteraction = remember { MutableInteractionSource() }
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .navigationBarsPadding()
                .statusBarsPadding()
                .padding(top = 12.dp, bottom = 12.dp, end = 12.dp)
                .width(drawerWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(24.dp))
                .background(DrawerSurface)
                .border(0.8.dp, DrawerBorder, RoundedCornerShape(24.dp))
                .clickable(interactionSource = drawerInteraction, indication = null, onClick = {}),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播放信息",
                    color = DrawerText,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.close1, "关闭", tint = DrawerText, modifier = Modifier.size(18.dp))
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (badges.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("显示", color = DrawerTextSecondary, fontSize = 13.5.sp)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                badges.forEach { badge ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(DrawerChipBg)
                                            .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                            .padding(horizontal = 13.dp, vertical = 6.dp),
                                    ) {
                                        Text(badge, color = DrawerText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    DrawerSection(title = "基本信息") {
                        DrawerKeyValueRow("时长", formatDurationHuman(ui.durationMs))
                        DrawerKeyValueRow("标题", settings.mediaTitle.ifBlank { fileName.ifBlank { "未知" } })
                        if (fileName.isNotBlank()) {
                            DrawerKeyValueRow("版本", fileName)
                        }
                        if (settings.sourceLabel.isNotBlank()) {
                            DrawerKeyValueRow("来源", settings.sourceLabel)
                        }
                    }
                }
                item {
                    DrawerSection(title = "视频信息") {
                        DrawerKeyValueRow("分辨率", resLabel)
                        DrawerKeyValueRow("编码", videoCodecName)
                        DrawerKeyValueRow("帧率", formatExactFpsTag(ui.frameRate).ifBlank { "未知" })
                        DrawerKeyValueRow("码率", bitrateLabel)
                        DrawerKeyValueRow("解码方式", decoderDisplayLabel(ui.videoDecoderName, settings.hwdec))
                    }
                }
                item {
                    DrawerSection(title = "音频信息") {
                        DrawerKeyValueRow("编码", audioCodecName)
                        DrawerKeyValueRow("声道", audioChannelsLabel)
                        if (ui.audioSampleRate > 0) {
                            DrawerKeyValueRow("采样率", "${ui.audioSampleRate} Hz")
                        }
                        DrawerKeyValueRow("解码方式", audioDecoderDisplayLabel(ui.audioDecoderName, settings.ffmpegAudioPrefer))
                        DrawerKeyValueRow("轨道 / 网速", "${ui.audioTrackCount} 音轨 · ${ui.subtitleTrackCount} 字幕")
                        if (ui.bandwidth > 0) {
                            DrawerKeyValueRow("实时网速", com.cloud123.app.core.formatSpeed(ui.bandwidth))
                        }
                    }
                }
                if (settings.mediaOverview.isNotBlank()) {
                    item {
                        DrawerSection(title = "剧情简介") {
                            Text(
                                text = settings.mediaOverview,
                                color = DrawerText.copy(alpha = 0.84f),
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(DrawerDivider))
        Text(title, color = DrawerTextSecondary, fontSize = 13.5.sp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
private fun DrawerKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DrawerText, fontSize = 15.sp, modifier = Modifier.width(84.dp))
        Text(
            text = value,
            color = DrawerText.copy(alpha = 0.90f),
            fontSize = 15.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PopoverHairlineDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(0.6.dp)
            .background(PopoverDivider),
    )
}

@Composable
private fun PopoverActionRow(
    title: String,
    detail: String = "",
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = PopoverText, fontSize = 16.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) {
                Text(detail, color = PopoverTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showChevron) {
            Icon(MiuixSymbols.chevronForward, null, tint = PopoverTextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun CompactTrackRow(
    title: String,
    detail: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .background(if (selected) accentColor.copy(alpha = .08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = PopoverText,
                fontSize = 15.5.sp,
                lineHeight = 21.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = PopoverTextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = MiuixSymbols.ok,
                contentDescription = "已选中",
                tint = accentColor,
                modifier = Modifier.padding(start = 10.dp).size(20.dp),
            )
        }
    }
}

@Composable
private fun DarkCornerSelectRow(
    title: String,
    detail: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    CompactTrackRow(title = title, detail = detail, selected = selected, accentColor = accentColor, onClick = onClick)
}

@Composable
private fun DarkCornerActionItem(
    title: String,
    detail: String,
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    PopoverActionRow(title = title, detail = detail, showChevron = showChevron, onClick = onClick)
}

@Composable
private fun DarkCornerIconActionRow(
    icon: ImageVector,
    title: String,
    trailingText: String = "",
    trailingChevron: Boolean = false,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) accentColor else PopoverText, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = if (selected) accentColor else PopoverText,
            fontSize = 15.5.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingText.isNotEmpty()) {
            Text(
                text = trailingText,
                color = if (selected) accentColor else PopoverTextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        if (trailingChevron) {
            Icon(MiuixSymbols.chevronForward, null, tint = PopoverTextSecondary, modifier = Modifier.padding(start = 4.dp).size(16.dp))
        }
    }
}

@Composable
private fun CompactCornerToggleRow(
    title: String,
    checked: Boolean,
    accentColor: Color,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = PopoverText,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(if (checked) accentColor.copy(alpha = 0.16f) else PopoverTagBg)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                text = if (checked) "开" else "关",
                color = if (checked) accentColor else PopoverTextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CompactCornerStepperRow(
    title: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = PopoverText,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(PopoverTagBg)
                    .clickable(onClick = onMinus),
                contentAlignment = Alignment.Center,
            ) {
                Text("−", color = PopoverText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Text(
                text = value,
                color = PopoverText,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(64.dp),
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(PopoverTagBg)
                    .clickable(onClick = onPlus),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = PopoverText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun MediaSourceRepositoryLabel(name: String, index: Int): String =
    com.cloud123.app.data.MediaSourceRepository.episodeLabel(name, index)
