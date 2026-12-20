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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.PlayMode
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerSettings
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
    val fillMode: FillMode = FillMode.FIT,
    val aspectRatio: String = "",
    val playMode: PlayMode = PlayMode.SEQUENCE,
    val sleepMinutes: Int = 0,
    val endAfterEpisode: Boolean = false,
    val autoSkipIntro: Boolean = true,
    val autoSkipOutro: Boolean = true,
    val progressAlways: Boolean = false,
    val subtitleFontSize: Int = 38,
    val subtitlePosition: Int = 10,
    val subtitleDelay: Int = 0,
    val subtitleBackdrop: Boolean = false,
    val preferredSubtitleLang: PlayerLanguage = PlayerLanguage.AUTO,
    val rememberSubtitle: Boolean = true,
    val rememberAudio: Boolean = true,
    val disableSubtitleForFile: Boolean = false,
)

private val CornerPanelSurface = Color(0xEB1C1D22)
private val CornerPanelBorder = Color.White.copy(alpha = 0.11f)
private val CornerPanelDivider = Color.White.copy(alpha = 0.09f)
private val CornerPanelTagBg = Color.White.copy(alpha = 0.10f)
private val CornerCardRadius = 22.dp

internal data class CornerOverlayLayout(
    val widthDp: Float,
    val maxHeightDp: Float,
    val bottomPaddingDp: Float,
)

internal fun cornerOverlayLayout(maxWidthDp: Float, maxHeightDp: Float): CornerOverlayLayout {
    val landscape = maxWidthDp > maxHeightDp
    return if (landscape) {
        CornerOverlayLayout(
            widthDp = (maxWidthDp * 0.30f).coerceIn(244f, 280f),
            maxHeightDp = (maxHeightDp - 204f).coerceIn(148f, 212f),
            bottomPaddingDp = 128f,
        )
    } else {
        CornerOverlayLayout(
            widthDp = (maxWidthDp * 0.64f).coerceIn(220f, 268f),
            maxHeightDp = (maxHeightDp * 0.34f).coerceIn(180f, 280f),
            bottomPaddingDp = 160f,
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
    onOpenMenu: (PlayerMenu) -> Unit = {},
    onShowNotice: (String) -> Unit = {},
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
        )
        PlayerMenu.AUDIO -> AudioCornerOverlay(
            ui = ui,
            settings = settings,
            onClose = onClose,
            onSelect = onSelectAudio,
            onDisable = onDisableAudio,
            onRemember = onRememberAudio,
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
        )
        PlayerMenu.DECODE -> CornerSubMenuScaffold("解码方式", onBack = { onOpenMenu(PlayerMenu.SETTINGS) }, onClose = onClose) { accent ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DarkCornerSelectRow("硬件解码", "功耗更低、优先硬解", settings.hwdec, accent) { onHwdec(true) }
                DarkCornerSelectRow("软件解码", "兼容性更好，重进播放生效", !settings.hwdec, accent) { onHwdec(false) }
            }
        }
        PlayerMenu.SCALE -> ScaleCornerOverlay(
            fillMode = settings.fillMode,
            aspectRatio = settings.aspectRatio,
            progressAlways = settings.progressAlways,
            onFillMode = onFillMode,
            onAspectRatio = onAspectRatio,
            onToggleProgress = onToggleProgress,
            onBack = { onOpenMenu(PlayerMenu.SETTINGS) },
            onClose = onClose,
        )
        PlayerMenu.PLAY_MODE -> CornerSubMenuScaffold("播放模式", onBack = { onOpenMenu(PlayerMenu.SETTINGS) }, onClose = onClose) { accent ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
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
        PlayerMenu.MEDIA_INFO -> CornerSubMenuScaffold("媒体信息", onBack = { onOpenMenu(PlayerMenu.SETTINGS) }, onClose = onClose) { _ ->
            MediaInfoCornerContent(ui = ui, hwdec = settings.hwdec)
        }
    }
}

@Composable
private fun FloatingCardBackdrop(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScopeAccess.() -> Unit,
) {
    val backdropInteraction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val sizing = cornerOverlayLayout(maxWidth.value, maxHeight.value)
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
private fun FloatingDarkCard(
    modifier: Modifier = Modifier,
    content: @Composable (accentColor: Color) -> Unit,
) {
    val accentColor = lerp(MiuixTheme.colorScheme.primary, Color.White, 0.28f)
    val cardInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(CornerCardRadius))
            .background(CornerPanelSurface)
            .border(0.7.dp, CornerPanelBorder, RoundedCornerShape(CornerCardRadius))
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = {},
            ),
    ) {
        content(accentColor)
    }
}

@Composable
private fun CornerSubMenuScaffold(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    leadingIcon: ImageVector? = null,
    content: @Composable (accentColor: Color) -> Unit,
) {
    FloatingCardBackdrop(onDismiss = onClose) {
        FloatingDarkCard(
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
                    .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.back, "返回", tint = MediaText, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                } else if (leadingIcon != null) {
                    Icon(leadingIcon, null, tint = MediaTextSecondary, modifier = Modifier.padding(start = 4.dp, end = 8.dp).size(16.dp))
                }
                Text(
                    text = title,
                    color = MediaText,
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.close1, "关闭", tint = MediaTextSecondary, modifier = Modifier.size(15.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(CornerPanelDivider))
            content(accentColor)
        }
    }
}

/** 顶部闪电图标展开的「片头/片尾」快捷浮窗：对应截图中的 3 行大圆角黑卡布局。 */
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
        FloatingDarkCard(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 66.dp, end = Space.md)
                .width(sizing.widthDp.dp)
                .wrapContentHeight(),
        ) { _ ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenDetail)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("跳过片头/片尾", color = MediaText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        val detail = if (record.introSeconds > 0 || record.outroSeconds > 0) {
                            "$statusText · ${marksSummary(record)}"
                        } else statusText
                        Text(detail, color = MediaTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(MiuixSymbols.chevronForward, "详情", tint = MediaTextSecondary, modifier = Modifier.size(16.dp))
                }
                DarkCornerActionItem(
                    title = "标记片头",
                    detail = "将当前时间标记为片头结束",
                    onClick = onMarkIntro,
                )
                DarkCornerActionItem(
                    title = "标记片尾",
                    detail = "将当前时间标记为片尾开始",
                    onClick = onMarkOutro,
                )
            }
        }
    }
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
    modifier: Modifier = Modifier,
) {
    var showSettings by remember { mutableStateOf(false) }
    var tracksExpanded by remember { mutableStateOf(true) }
    val selectedIndex = subtitleSelectionIndex(ui.subtitleTracks, settings.disableSubtitleForFile)

    if (showSettings) {
        CornerSubMenuScaffold(
            title = "字幕设置",
            onBack = { showSettings = false },
            onClose = onClose,
        ) { accentColor ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item { CompactCornerToggleRow("字幕遮挡（半透明底）", settings.subtitleBackdrop, accentColor, onBackdrop) }
                item { CompactCornerStepperRow("字幕大小", "${settings.subtitleFontSize}", { onFont(-2) }, { onFont(2) }) }
                item { CompactCornerStepperRow("字幕位置", "${settings.subtitlePosition}%", { onPosition(-5) }, { onPosition(5) }) }
                item { CompactCornerStepperRow("字幕同步", "${settings.subtitleDelay}ms", { onDelay(-100) }, { onDelay(100) }) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("首选字幕语言", color = MediaTextSecondary, fontSize = 11.sp)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PlayerLanguage.entries.forEach { language ->
                                val selected = settings.preferredSubtitleLang == language
                                Text(
                                    text = language.label,
                                    color = if (selected) accentColor else MediaText,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(if (selected) accentColor.copy(alpha = 0.22f) else CornerPanelTagBg)
                                        .clickable { onPreferredLang(language) }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                item { CompactCornerToggleRow("记住所选字幕语言", settings.rememberSubtitle, accentColor, onRemember) }
            }
        }
        return
    }

    FloatingCardBackdrop(onDismiss = onClose, modifier = modifier) {
        FloatingDarkCard(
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
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { tracksExpanded = !tracksExpanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(MiuixSymbols.subtitleCard, null, tint = MediaText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (ui.subtitleTracks.any { it.external }) "字幕轨道" else "内封字幕",
                            color = MediaText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (tracksExpanded) MiuixSymbols.chevronDown else MiuixSymbols.chevronForward,
                            contentDescription = null,
                            tint = MediaTextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                if (tracksExpanded) {
                    if (ui.subtitleTracks.isEmpty() && ui.subtitleTrackCount == 0) {
                        item {
                            Text(
                                "暂无内封或外挂字幕（同目录同名 .srt/.ass/.vtt 会自动挂载）。",
                                color = MediaTextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                        }
                    }
                }
                item {
                    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(0.5.dp).background(CornerPanelDivider))
                }
                item {
                    DarkCornerIconActionRow(
                        icon = MiuixSymbols.hide,
                        title = "关闭字幕",
                        trailingText = if (selectedIndex == -1) "已关闭" else "",
                        selected = selectedIndex == -1,
                        accentColor = accentColor,
                        onClick = { onDisableForFile(!settings.disableSubtitleForFile) },
                    )
                }
                item {
                    DarkCornerIconActionRow(
                        icon = MiuixSymbols.bookmark,
                        title = "记住所选字幕语言",
                        trailingText = if (settings.rememberSubtitle) "开" else "关",
                        selected = settings.rememberSubtitle,
                        accentColor = accentColor,
                        onClick = onRemember,
                    )
                }
                item {
                    DarkCornerIconActionRow(
                        icon = MiuixSymbols.settings,
                        title = "字幕设置",
                        trailingChevron = true,
                        selected = false,
                        accentColor = accentColor,
                        onClick = { showSettings = true },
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
    modifier: Modifier = Modifier,
) {
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        CornerSubMenuScaffold(
            title = "音轨设置",
            onBack = { showSettings = false },
            onClose = onClose,
        ) { accentColor ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactCornerToggleRow("记住所选音轨语言", settings.rememberAudio, accentColor, onRemember)
                Text(
                    "开启后，手动选择的音轨语言会设为首选语言。",
                    color = MediaTextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
        }
        return
    }

    val audioDisabled = ui.audioTracks.isNotEmpty() && ui.audioTracks.none { it.selected }
    FloatingCardBackdrop(onDismiss = onClose, modifier = modifier) {
        FloatingDarkCard(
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
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(MiuixSymbols.audioWaveCircle, null, tint = MediaText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("音轨", color = MediaText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (ui.audioTracks.isNotEmpty()) {
                            Text("${ui.audioTracks.size} 轨", color = MediaTextSecondary, fontSize = 11.sp)
                        }
                    }
                }
                if (ui.audioTracks.isEmpty()) {
                    item {
                        Text(
                            "暂无可选音轨",
                            color = MediaTextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                    }
                }
                item {
                    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(0.5.dp).background(CornerPanelDivider))
                }
                item {
                    DarkCornerIconActionRow(
                        icon = MiuixSymbols.hide,
                        title = "关闭音轨",
                        trailingText = if (audioDisabled) "已静音" else "",
                        selected = audioDisabled,
                        accentColor = accentColor,
                        onClick = onDisable,
                    )
                }
                item {
                    DarkCornerIconActionRow(
                        icon = MiuixSymbols.settings,
                        title = "音轨设置",
                        trailingChevron = true,
                        selected = false,
                        accentColor = accentColor,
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
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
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
            }
            item {
                Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(0.5.dp).background(CornerPanelDivider))
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactCornerStepperRow(
                        title = "自定义倍速",
                        value = "${formatSpeedValue(custom)}x",
                        onMinus = { custom = (custom - 0.05f).coerceIn(0.25f, 8f) },
                        onPlus = { custom = (custom + 0.05f).coerceIn(0.25f, 8f) },
                    )
                    TextButton(
                        text = "应用 ${formatSpeedValue(custom)}x",
                        colors = ButtonDefaults.textButtonColors(color = accentColor.copy(alpha = 0.24f), textColor = accentColor),
                        minHeight = 32.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(episodes) { index, item ->
                val selected = index == episodeIndex
                DarkCornerSelectRow(
                    title = MediaSourceRepositoryLabel(item.name, index),
                    detail = com.cloud123.app.data.MediaSourceRepository.episodeDisplayName(item.name),
                    selected = selected,
                    accentColor = accentColor,
                ) { onEpisode(index) }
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
) {
    CornerSubMenuScaffold(
        title = "播放设置",
        onBack = null,
        onClose = onClose,
        leadingIcon = MiuixSymbols.settings,
    ) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                DarkCornerActionItem("解码方式", if (settings.hwdec) "硬件解码（HW）" else "软件解码（SW）", showChevron = true) {
                    onOpenMenu(PlayerMenu.DECODE)
                }
            }
            item {
                DarkCornerActionItem("画面缩放", settings.fillMode.label, showChevron = true) {
                    onOpenMenu(PlayerMenu.SCALE)
                }
            }
            item {
                DarkCornerActionItem("播放模式", settings.playMode.label, showChevron = true) {
                    onOpenMenu(PlayerMenu.PLAY_MODE)
                }
            }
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
            item {
                DarkCornerActionItem("片头片尾标记", marksSummary(record), showChevron = true) {
                    onOpenMenu(PlayerMenu.INTRO_OUTRO)
                }
            }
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
            item {
                val infoSummary = mediaChipsOf(ui, settings.hwdec).joinToString(" · ").ifEmpty { "查看流媒体信息" }
                DarkCornerActionItem("媒体信息", infoSummary, showChevron = true) {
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
    progressAlways: Boolean,
    onFillMode: (FillMode) -> Unit,
    onAspectRatio: (String) -> Unit,
    onToggleProgress: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val ratios = listOf("" to "跟随片源", "16:9" to "16:9", "4:3" to "4:3", "2.39:1" to "2.39:1", "21:9" to "21:9")
    CornerSubMenuScaffold("画面缩放", onBack = onBack, onClose = onClose) { accentColor ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(FillMode.entries.size) { index ->
                val mode = FillMode.entries[index]
                DarkCornerSelectRow(
                    title = mode.label,
                    detail = when (mode) {
                        FillMode.FIT -> "完整显示画面"
                        FillMode.CROP -> "裁切铺满全屏"
                        FillMode.STRETCH -> "拉伸填满屏幕"
                    },
                    selected = fillMode == mode && aspectRatio.isEmpty(),
                    accentColor = accentColor,
                ) { onFillMode(mode) }
            }
            item {
                Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(0.5.dp).background(CornerPanelDivider))
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("画面比例", color = MediaTextSecondary, fontSize = 11.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ratios.forEach { (value, label) ->
                            val selected = aspectRatio == value
                            Text(
                                text = label,
                                color = if (selected) accentColor else MediaText,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (selected) accentColor.copy(alpha = 0.22f) else CornerPanelTagBg)
                                    .clickable { onAspectRatio(value) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    CompactCornerToggleRow("进度条常显", progressAlways, accentColor, onToggleProgress)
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
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item { DarkCornerSelectRow("不启用", "", minutes == 0 && !endAfterEpisode, accentColor) { onMinutes(0) } }
            items(PlayerSettings.SLEEP_MINUTES.size) { idx ->
                val v = PlayerSettings.SLEEP_MINUTES[idx]
                DarkCornerSelectRow("$v 分钟", "", minutes == v, accentColor) { onMinutes(v) }
            }
            item { DarkCornerSelectRow("播完当前视频", "本集结束后暂停", endAfterEpisode, accentColor, onAfterEpisode) }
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
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { CompactCornerToggleRow("自动跳过片头", autoSkipIntro, accentColor, onToggleAutoSkipIntro) }
            item { CompactCornerToggleRow("自动跳过片尾", autoSkipOutro, accentColor, onToggleAutoSkipOutro) }
            item { Box(Modifier.fillMaxWidth().height(0.5.dp).background(CornerPanelDivider)) }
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

@Composable
private fun MediaInfoCornerContent(ui: PlayerUi, hwdec: Boolean) {
    val rows = listOf(
        "分辨率" to (if (ui.videoWidth > 0) "${ui.videoWidth} × ${ui.videoHeight}" else "未知"),
        "视频编码" to ui.videoCodec.ifEmpty { "未知" },
        "帧率" to (if (ui.frameRate > 0) "${ui.frameRate} fps" else "未知"),
        "码率" to (if (ui.bitrateKbps > 0) "${ui.bitrateKbps} kbps" else "未知"),
        "封装格式" to ui.container.ifEmpty { "未知" },
        "音频编码" to ui.audioCodec.ifEmpty { "未知" },
        "音轨 / 字幕" to "${ui.audioTrackCount} 音轨 · ${ui.subtitleTrackCount} 字幕",
        "解码方式" to if (hwdec) "硬件解码（HW）" else "软件解码（SW）",
        "实时网速" to if (ui.bandwidth > 0) com.cloud123.app.core.formatSpeed(ui.bandwidth) else "计算中",
    )
    LazyColumn(
        modifier = Modifier.fillMaxWidth().wrapContentHeight(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        items(rows.size) { idx ->
            val (label, value) = rows[idx]
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = MediaTextSecondary, fontSize = 11.5.sp, modifier = Modifier.width(72.dp))
                Text(value, color = MediaText, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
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
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MediaText,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = MediaTextSecondary,
                    fontSize = 11.sp,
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
                modifier = Modifier.padding(start = 8.dp).size(16.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MediaText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) {
                Text(detail, color = MediaTextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showChevron) {
            Icon(MiuixSymbols.chevronForward, null, tint = MediaTextSecondary, modifier = Modifier.size(15.dp))
        }
    }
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
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) accentColor else MediaText, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            color = if (selected) accentColor else MediaText,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingText.isNotEmpty()) {
            Text(
                text = trailingText,
                color = if (selected) accentColor else MediaTextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        if (trailingChevron) {
            Icon(MiuixSymbols.chevronForward, null, tint = MediaTextSecondary, modifier = Modifier.padding(start = 4.dp).size(14.dp))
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
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = MediaText,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(if (checked) accentColor.copy(alpha = 0.24f) else CornerPanelTagBg)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                text = if (checked) "开" else "关",
                color = if (checked) accentColor else MediaTextSecondary,
                fontSize = 11.sp,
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
            color = MediaText,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(CornerPanelTagBg)
                    .clickable(onClick = onMinus),
                contentAlignment = Alignment.Center,
            ) {
                Text("−", color = MediaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            Text(
                text = value,
                color = MediaText,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(54.dp),
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(CornerPanelTagBg)
                    .clickable(onClick = onPlus),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = MediaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun MediaSourceRepositoryLabel(name: String, index: Int): String =
    com.cloud123.app.data.MediaSourceRepository.episodeLabel(name, index)
