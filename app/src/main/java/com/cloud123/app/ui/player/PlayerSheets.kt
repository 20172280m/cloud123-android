package com.cloud123.app.ui.player

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import androidx.compose.ui.unit.DpSize
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.PlayMode
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerSettings
import com.cloud123.app.data.PlaybackRecord
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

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
) {
    if (menu == PlayerMenu.EPISODES) {
        EpisodeSheet(
            episodes = episodes,
            episodeIndex = episodeIndex,
            onEpisode = onEpisode,
            onClose = onClose,
        )
        return
    }
    OverlayDialog(
        show = true,
        title = menuTitle(menu),
        onDismissRequest = onClose,
        insideMargin = DpSize(12.dp, 16.dp),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            when (menu) {
                PlayerMenu.SPEED -> SpeedSheet(ui.speed, onSpeed, onCustomSpeed)
                PlayerMenu.SUBTITLE -> SubtitleSheet(ui, settings, onSelectSubtitle, onDisableSubtitleForFile,
                    onSubtitleBackdrop, onSubtitleFont, onSubtitlePosition, onSubtitleDelay,
                    onPreferredSubtitleLang, onRememberSubtitle)
                PlayerMenu.AUDIO -> AudioSheet(ui, settings, onSelectAudio, onDisableAudio, onRememberAudio)
                PlayerMenu.DECODE -> DecodeSheet(settings.hwdec, onHwdec)
                PlayerMenu.SCALE -> ScaleSheet(settings.fillMode, settings.aspectRatio, onFillMode, onAspectRatio, settings.progressAlways, onToggleProgress)
                PlayerMenu.PLAY_MODE -> PlayModeSheet(settings.playMode, onPlayMode)
                PlayerMenu.SLEEP -> SleepSheet(settings.sleepMinutes, settings.endAfterEpisode, onSleepMinutes, onSleepAfterEpisode)
                PlayerMenu.INTRO_OUTRO -> IntroOutroSheet(record, settings.autoSkipIntro, settings.autoSkipOutro, onMarkIntro, onMarkOutro, onAdjustIntro, onAdjustOutro, onClearMarks, onSeekTo, onOnlineIntro, onToggleAutoSkipIntro, onToggleAutoSkipOutro)
                PlayerMenu.MEDIA_INFO -> MediaInfoSheet(ui, settings.hwdec)
                else -> Unit
            }
        }
    }
}

internal fun menuTitle(menu: PlayerMenu): String = when (menu) {
    PlayerMenu.SPEED -> "播放速度"
    PlayerMenu.SUBTITLE -> "字幕"
    PlayerMenu.AUDIO -> "音轨"
    PlayerMenu.VARIANT -> "清晰度"
    PlayerMenu.EPISODES -> "选集"
    PlayerMenu.DECODE -> "解码方式"
    PlayerMenu.SCALE -> "画面缩放"
    PlayerMenu.PLAY_MODE -> "播放模式"
    PlayerMenu.SLEEP -> "定时关闭"
    PlayerMenu.INTRO_OUTRO -> "片头片尾"
    PlayerMenu.MEDIA_INFO -> "媒体信息"
    else -> ""
}

@Composable
internal fun SpeedSheet(
    current: Float,
    onSpeed: (Float) -> Unit,
    onCustom: (Float) -> Unit,
    initialCustom: () -> Float = { PlayerSettings.defaultSpeed },
) {
    var custom by remember { mutableStateOf(initialCustom()) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.xs)) {
        item {
            Text(
                "播放速度对所有视频生效；长按画面可临时 2x 加速。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = FontSize.caption,
                modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
            )
        }
        items(PlayerSettings.SPEEDS.size) { index ->
            val speed = PlayerSettings.SPEEDS[index]
            SelectRow(
                title = speedMenuLabel(speed),
                selected = current == speed,
                onClick = { onSpeed(speed) },
            )
        }
        item {
            Column(Modifier.padding(Space.sm)) {
                Text("自定义（0.25x ~ 8.0x）", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
                Spacer(Modifier.height(Space.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundMinus { custom = (custom - 0.05f).coerceIn(0.25f, 8f) }
                    Text(
                        "${formatSpeedValue(custom)}x",
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = FontSize.title,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    RoundPlus { custom = (custom + 0.05f).coerceIn(0.25f, 8f) }
                }
                Spacer(Modifier.height(Space.sm))
                TextButton(
                    text = "应用 ${formatSpeedValue(custom)}x",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onCustom(custom) },
                )
            }
        }
    }
}

@Composable
internal fun SubtitleSheet(
    ui: PlayerUi,
    settings: PlayerSettingsSnapshot,
    onSelect: (TrackOption?) -> Unit,
    onDisableForFile: (Boolean) -> Unit,
    onBackdrop: () -> Unit,
    onFont: (Int) -> Unit,
    onPosition: (Int) -> Unit,
    onDelay: (Int) -> Unit,
    onPreferredLang: (PlayerLanguage) -> Unit,
    onRemember: () -> Unit,
) {
    val selectedIndex = subtitleSelectionIndex(ui.subtitleTracks, settings.disableSubtitleForFile)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.xs)) {
        item {
            SelectRow(
                title = "关闭字幕",
                selected = selectedIndex == -1,
                onClick = { onDisableForFile(true) },
            )
        }
        items(ui.subtitleTracks.size) { index ->
            val track = ui.subtitleTracks[index]
            SelectRow(
                title = track.label,
                detail = track.detail,
                selected = selectedIndex == index,
                onClick = { onSelect(track) },
            )
        }
        if (ui.subtitleTracks.isEmpty() && ui.subtitleTrackCount == 0) {
            item {
                Text(
                    "本片没有字幕轨；同目录同名 .srt/.ass/.vtt 会自动作为外挂字幕加载。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.caption,
                    modifier = Modifier.padding(Space.sm),
                )
            }
        }
        item { SectionTitle("字幕设置") }
        item { ToggleRow("字幕遮挡（半透明底色）", settings.subtitleBackdrop, onBackdrop) }
        item { StepperRow("字幕大小", "${settings.subtitleFontSize}", onMinus = { onFont(-2) }, onPlus = { onFont(2) }) }
        item { StepperRow("字幕位置", "${settings.subtitlePosition}%", onMinus = { onPosition(-5) }, onPlus = { onPosition(5) }) }
        item { StepperRow("字幕同步", "${settings.subtitleDelay} ms", onMinus = { onDelay(-100) }, onPlus = { onDelay(100) }) }
        item {
            Column(Modifier.padding(horizontal = Space.sm, vertical = Space.xs)) {
                Text("首选字幕语言", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
                Spacer(Modifier.height(Space.xxs))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    PlayerLanguage.entries.forEach { language ->
                        LanguageChip(language.label, settings.preferredSubtitleLang == language) { onPreferredLang(language) }
                    }
                }
            }
        }
        item { ToggleRow("记住所选字幕语言", settings.rememberSubtitle, onRemember) }
    }
}

@Composable
internal fun AudioSheet(
    ui: PlayerUi,
    settings: PlayerSettingsSnapshot,
    onSelect: (TrackOption) -> Unit,
    onDisable: () -> Unit,
    onRemember: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.xs)) {
        item { SelectRow("关闭音轨", selected = ui.audioTracks.isNotEmpty() && ui.audioTracks.none { it.selected }, onClick = onDisable) }
        items(ui.audioTracks.size) { index ->
            val track = ui.audioTracks[index]
            SelectRow(track.label, track.detail, track.selected, onClick = { onSelect(track) })
        }
        if (ui.audioTracks.isEmpty()) {
            item { Text("暂无可选音轨", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption, modifier = Modifier.padding(Space.sm)) }
        }
        item { SectionTitle("音轨设置") }
        item { ToggleRow("记住所选音轨语言", settings.rememberAudio, onRemember) }
        item {
            Text(
                "开启后，手动选择的音轨语言会设为首选语言。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = FontSize.caption,
                modifier = Modifier.padding(Space.sm),
            )
        }
    }
}

@Composable
internal fun DecodeSheet(hwdec: Boolean, onHwdec: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.xs)) {
        SelectRow("硬件解码", "优先使用系统解码器，功耗低、发热小", hwdec) { onHwdec(true) }
        SelectRow("软件解码", "花屏 / 解码异常时使用，兼容性更好", !hwdec) { onHwdec(false) }
        Text(
            "切换后在下次进入播放页生效。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = FontSize.caption,
            modifier = Modifier.padding(Space.sm),
        )
    }
}

@Composable
internal fun ScaleSheet(
    fillMode: FillMode,
    aspectRatio: String,
    onFillMode: (FillMode) -> Unit,
    onAspectRatio: (String) -> Unit,
    progressAlways: Boolean,
    onToggleProgress: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.xs)) {
        item { SectionTitle("画面缩放") }
        items(FillMode.entries.size) { index ->
            val mode = FillMode.entries[index]
            SelectRow(
                title = mode.label,
                detail = when (mode) {
                    FillMode.FIT -> "完整显示画面，黑边填充"
                    FillMode.CROP -> "铺满屏幕，裁掉多余部分"
                    FillMode.STRETCH -> "拉伸铺满，画面可能变形"
                },
                selected = fillMode == mode && aspectRatio.isEmpty(),
            ) { onFillMode(mode) }
        }
        item { SectionTitle("画面比例") }
        item {
            val ratios = listOf("" to "跟随片源", "16:9" to "16:9", "4:3" to "4:3", "2.39:1" to "2.39:1", "1:1" to "1:1", "21:9" to "21:9")
            Column {
                ratios.forEach { (value, label) ->
                    SelectRow(label, selected = aspectRatio == value) { onAspectRatio(value) }
                }
            }
        }
        item { SectionTitle("进度条") }
        item { ToggleRow("进度条常显", progressAlways, onToggleProgress) }
    }
}

@Composable
internal fun PlayModeSheet(mode: PlayMode, onPlayMode: (PlayMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.xs)) {
        PlayMode.entries.forEach { item ->
            SelectRow(
                title = item.label,
                detail = when (item) {
                    PlayMode.SEQUENCE -> "播完自动下一集，最后一集停止"
                    PlayMode.OFF -> "播完当前视频即停止"
                    PlayMode.SINGLE -> "当前视频循环播放"
                    PlayMode.LOOP -> "播完回到第一集继续"
                    PlayMode.SHUFFLE -> "随机播放同目录视频"
                },
                selected = mode == item,
            ) { onPlayMode(item) }
        }
    }
}

@Composable
internal fun SleepSheet(minutes: Int, endAfterEpisode: Boolean, onMinutes: (Int) -> Unit, onAfterEpisode: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.xs)) {
        SelectRow("不启用", selected = minutes == 0 && !endAfterEpisode) { onMinutes(0) }
        PlayerSettings.SLEEP_MINUTES.forEach { value ->
            SelectRow("$value 分钟", selected = minutes == value) { onMinutes(value) }
        }
        SelectRow("播完当前视频", "本集结束后停止播放", selected = endAfterEpisode, onClick = onAfterEpisode)
        Text(
            "定时结束只暂停播放，不退出播放页。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = FontSize.caption,
            modifier = Modifier.padding(Space.sm),
        )
    }
}

@Composable
internal fun IntroOutroSheet(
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
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.sm)) {
        Text(marksSummary(record), color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.sub)
        Spacer(Modifier.height(Space.sm))
        ActionRow("标记片头为当前进度", onMarkIntro)
        StepperRow(
            "片头",
            if (record.introStartSeconds > 0) "${record.introStartSeconds}–${record.introSeconds}s" else "${record.introSeconds}s",
            { onAdjustIntro(-5) },
            { onAdjustIntro(5) },
        )
        if (record.introSeconds > 0) {
            ActionRow("跳到片头结束", { onSeekTo(record.introSeconds * 1000L) })
        }
        Spacer(Modifier.height(Space.xs))
        ActionRow("标记片尾为当前进度", onMarkOutro)
        StepperRow("片尾", "${record.outroSeconds}s", { onAdjustOutro(-5) }, { onAdjustOutro(5) })
        Spacer(Modifier.height(Space.xs))
        ActionRow("从在线数据源获取", onOnline)
        ActionRow("清除片头片尾", onClear)
        Spacer(Modifier.height(Space.xs))
        ToggleRow("自动跳过片头", autoSkipIntro, onToggleAutoSkipIntro)
        ToggleRow("自动跳过片尾", autoSkipOutro, onToggleAutoSkipOutro)
        Text(
            "在线匹配默认用内置 TMDB Key，也可在整理设置里填自己的；未匹配时可手动标记，按文件记忆。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = FontSize.caption,
            modifier = Modifier.padding(vertical = Space.xs),
        )
    }
}

@Composable
internal fun MediaInfoSheet(ui: PlayerUi, hwdec: Boolean) {
    val rows = listOf(
        "分辨率" to (if (ui.videoWidth > 0) "${ui.videoWidth} × ${ui.videoHeight}" else "未知"),
        "视频编码" to ui.videoCodec.ifEmpty { "未知" },
        "帧率" to (if (ui.frameRate > 0) "${ui.frameRate} fps" else "未知"),
        "码率" to (if (ui.bitrateKbps > 0) "${ui.bitrateKbps} kbps" else "未知"),
        "封装格式" to ui.container.ifEmpty { "未知" },
        "音频编码" to ui.audioCodec.ifEmpty { "未知" },
        "音轨数" to "${ui.audioTrackCount}",
        "字幕轨数" to "${ui.subtitleTrackCount}",
        "解码方式" to if (hwdec) "硬件解码（HW）" else "软件解码（SW）",
        "实时网速" to if (ui.bandwidth > 0) com.cloud123.app.core.formatSpeed(ui.bandwidth) else "计算中",
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        rows.forEach { (label, value) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.sub, modifier = Modifier.width(84.dp))
                Text(value, color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun EpisodeSheet(
    episodes: List<PanFile>,
    episodeIndex: Int,
    onEpisode: (Int) -> Unit,
    onClose: () -> Unit,
) {
    OverlayDialog(
        show = true,
        title = "选集 · ${episodeIndex + 1} / ${episodes.size}",
        onDismissRequest = onClose,
        insideMargin = DpSize(12.dp, 18.dp),
    ) {
        EpisodeChoices(
            episodes = episodes,
            episodeIndex = episodeIndex,
            onEpisode = onEpisode,
        )
    }
}

private fun MediaSourceRepositoryLabel(name: String, index: Int): String =
    com.cloud123.app.data.MediaSourceRepository.episodeLabel(name, index)

/** 「更多」快捷菜单：6 项，与鸿蒙端 QuickMenu 一致。 */
@Composable
fun QuickMenuOverlay(
    ui: PlayerUi,
    hwdec: Boolean,
    fillMode: FillMode,
    playMode: PlayMode,
    sleepMinutes: Int,
    endAfterEpisode: Boolean,
    autoSkip: Boolean,
    progressAlways: Boolean,
    marksSummary: String,
    onDismiss: () -> Unit,
    onOpenMenu: (PlayerMenu) -> Unit,
    onToggleAutoSkip: () -> Unit,
    onToggleProgress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        OverlayListPopup(show = true, onDismissRequest = onDismiss) {
            ListPopupColumn {
                PlayerQuickChoices(
                    ui = ui,
                    hwdec = hwdec,
                    fillMode = fillMode,
                    playMode = playMode,
                    sleepMinutes = sleepMinutes,
                    endAfterEpisode = endAfterEpisode,
                    autoSkip = autoSkip,
                    progressAlways = progressAlways,
                    marksSummary = marksSummary,
                    onOpenMenu = onOpenMenu,
                    onToggleAutoSkip = onToggleAutoSkip,
                    onToggleProgress = onToggleProgress,
                )
            }
        }
    }
}

@Composable
private fun QuickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String, onClick: () -> Unit) {
    ArrowPreference(
        title = title, summary = value,
        startAction = { Icon(icon, null, Modifier.padding(end = 8.dp), tint = MiuixTheme.colorScheme.primary) },
        onClick = onClick,
    )
}

@Composable
private fun QuickToggleRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, checked: Boolean, onChange: () -> Unit) {
    SwitchPreference(
        title = title, checked = checked, onCheckedChange = { onChange() },
        startAction = { Icon(icon, null, Modifier.padding(end = 8.dp), tint = MiuixTheme.colorScheme.primary) },
    )
}

// ===== 通用行 =====

@Composable
private fun SelectRow(title: String, detail: String = "", selected: Boolean, onClick: () -> Unit) {
    BasicComponent(
        title = title,
        summary = detail.takeIf { it.isNotBlank() },
        titleColor = BasicComponentDefaults.titleColor(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface),
        endActions = { if (selected) Icon(MiuixSymbols.ok, "已选中", tint = MiuixTheme.colorScheme.primary) },
        onClick = onClick,
    )
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: () -> Unit) {
    SwitchPreference(title = title, checked = checked, onCheckedChange = { onChange() })
}

@Composable
private fun StepperRow(title: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    BasicComponent(
        title = title,
        endActions = {
            RoundMinus(onMinus)
            Text(value, textAlign = TextAlign.Center, modifier = Modifier.width(78.dp))
            RoundPlus(onPlus)
        },
    )
}

@Composable
private fun RoundMinus(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Text("−", fontSize = 18.sp) }
}

@Composable
private fun RoundPlus(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Text("+", fontSize = 18.sp) }
}

@Composable
private fun ActionRow(title: String, onClick: () -> Unit) {
    ArrowPreference(title = title, onClick = onClick)
}

@Composable
private fun SectionTitle(title: String) {
    SmallTitle(title)
}

@Composable
private fun LanguageChip(label: String, selected: Boolean, onClick: () -> Unit) {
    TextButton(
        text = label,
        colors = if (selected) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
        minWidth = 0.dp, insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        onClick = onClick,
    )
}

@Composable
internal fun EpisodeChoices(
    episodes: List<PanFile>,
    episodeIndex: Int,
    onEpisode: (Int) -> Unit,
) {
    val state = rememberLazyListState()
    LaunchedEffect(episodeIndex) {
        if (episodeIndex >= 0) state.scrollToItem(episodeIndex.coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        itemsIndexed(episodes) { index, item ->
            val selected = index == episodeIndex
            Card(
                modifier = Modifier.width(132.dp).height(76.dp),
                colors = CardDefaults.defaultColors(color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer),
                onClick = { onEpisode(index) },
                insideMargin = PaddingValues(horizontal = Space.xs, vertical = 8.dp),
            ) {
                Text(
                    MediaSourceRepositoryLabel(item.name, index),
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    com.cloud123.app.data.MediaSourceRepository.episodeDisplayName(item.name),
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun PlayerQuickChoices(
    ui: PlayerUi,
    hwdec: Boolean,
    fillMode: FillMode,
    playMode: PlayMode,
    sleepMinutes: Int,
    endAfterEpisode: Boolean,
    autoSkip: Boolean,
    progressAlways: Boolean,
    marksSummary: String,
    onOpenMenu: (PlayerMenu) -> Unit,
    onToggleAutoSkip: () -> Unit,
    onToggleProgress: () -> Unit,
) {
    QuickRow(MiuixSymbols.processor, "解码方式", if (hwdec) "硬件解码" else "软件解码") { onOpenMenu(PlayerMenu.DECODE) }
    QuickRow(MiuixSymbols.screenSize, "画面缩放", fillMode.label) { onOpenMenu(PlayerMenu.SCALE) }
    QuickRow(MiuixSymbols.cycle, "播放模式", playMode.label) { onOpenMenu(PlayerMenu.PLAY_MODE) }
    QuickRow(
        MiuixSymbols.sleep,
        "定时关闭",
        when {
            sleepMinutes > 0 -> "$sleepMinutes 分钟"
            endAfterEpisode -> "播完当前视频"
            else -> "不启用"
        },
    ) { onOpenMenu(PlayerMenu.SLEEP) }
    QuickRow(MiuixSymbols.info, "媒体信息", mediaChipsOf(ui, hwdec).joinToString(" · ").ifEmpty { "查看" }) {
        onOpenMenu(PlayerMenu.MEDIA_INFO)
    }
    QuickToggleRow(MiuixSymbols.jumpNext, "自动跳过片头片尾", autoSkip, onToggleAutoSkip)
    QuickRow(MiuixSymbols.playlist, "片头片尾标记", marksSummary) { onOpenMenu(PlayerMenu.INTRO_OUTRO) }
    QuickToggleRow(MiuixSymbols.movie, "进度条常显", progressAlways, onToggleProgress)
}
