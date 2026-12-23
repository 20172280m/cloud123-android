package com.cloud123.app.ui.player

import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.AiSubtitlePrefs
import com.cloud123.app.core.OnlineSubtitlePrefs
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.IntroSource
import com.cloud123.app.core.PlayMode
import com.cloud123.app.core.PlayerCacheLevel
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerOrientation
import com.cloud123.app.core.PlayerSettings
import com.cloud123.app.ui.components.PreferenceEntry
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Search
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/**
 * 播放设置：与鸿蒙端 PlayerSettingsPage 同一组选项、同一默认值。
 * 所有改动即时写档，播放页下一次起播/切换时生效。
 */
@Composable
fun PlaybackSettingsScreen(
    onClose: () -> Unit,
    onOpenAiSubtitle: () -> Unit = {},
    onOpenOnlineSubtitle: () -> Unit = {},
) {
    var revision by remember { mutableIntStateOf(0) }
    fun touch() {
        revision += 1
    }
    BackHandler { onClose() }

    // 读取 revision，保证写档后重组。
    val unused = revision

    PlaybackSettingsContent(
        onClose = onClose,
        hwdec = PlaybackPreference(PlayerSettings.hwdec) { PlayerSettings.hwdec = it; touch() },
        ffmpegAudioPrefer = PlaybackPreference(PlayerSettings.ffmpegAudioPrefer) { PlayerSettings.ffmpegAudioPrefer = it; touch() },
        stereoDownmix = PlaybackPreference(PlayerSettings.stereoDownmix) { PlayerSettings.stereoDownmix = it; touch() },
        orientation = PlaybackPreference(PlayerSettings.orientation) { PlayerSettings.orientation = it; touch() },
        seekBackSeconds = PlaybackPreference(PlayerSettings.seekBackSeconds) { PlayerSettings.seekBackSeconds = it; touch() },
        seekForwardSeconds = PlaybackPreference(PlayerSettings.seekForwardSeconds) { PlayerSettings.seekForwardSeconds = it; touch() },
        showCenterSeekButtons = PlaybackPreference(PlayerSettings.showCenterSeekButtons) { PlayerSettings.showCenterSeekButtons = it; touch() },
        controlsAutoHideSeconds = PlaybackPreference(PlayerSettings.controlsAutoHideSeconds) { PlayerSettings.controlsAutoHideSeconds = it; touch() },
        progressTimeRemaining = PlaybackPreference(PlayerSettings.progressTimeRemaining) { PlayerSettings.progressTimeRemaining = it; touch() },
        cacheLevel = PlaybackPreference(PlayerSettings.cacheLevel) { PlayerSettings.cacheLevel = it; touch() },
        preciseSeek = PlaybackPreference(PlayerSettings.preciseSeek) { PlayerSettings.preciseSeek = it; touch() },
        defaultSpeed = PlaybackPreference(PlayerSettings.defaultSpeed) { PlayerSettings.defaultSpeed = it; touch() },
        audioLang = PlaybackPreference(PlayerSettings.audioLang) { PlayerSettings.audioLang = it; touch() },
        subtitleLang = PlaybackPreference(PlayerSettings.subtitleLang) { PlayerSettings.subtitleLang = it; touch() },
        preloadNextPercent = PlaybackPreference(PlayerSettings.preloadNextPercent) { PlayerSettings.preloadNextPercent = it; touch() },
        introSource = PlaybackPreference(PlayerSettings.introSource) { PlayerSettings.introSource = it; touch() },
        autoSkipIntro = PlaybackPreference(PlayerSettings.autoSkipIntro) { PlayerSettings.autoSkipIntro = it; touch() },
        autoSkipOutro = PlaybackPreference(PlayerSettings.autoSkipOutro) { PlayerSettings.autoSkipOutro = it; touch() },
        immediateSkipIntro = PlaybackPreference(PlayerSettings.immediateSkipIntro) { PlayerSettings.immediateSkipIntro = it; touch() },
        immediateSkipOutro = PlaybackPreference(PlayerSettings.immediateSkipOutro) { PlayerSettings.immediateSkipOutro = it; touch() },
        completionPercent = PlaybackPreference(PlayerSettings.completionPercent) { PlayerSettings.completionPercent = it; touch() },
        onOpenAiSubtitle = onOpenAiSubtitle,
        onOpenOnlineSubtitle = onOpenOnlineSubtitle,
    )
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<String, String>>, current: String, onSelect: (String) -> Unit) {
    OverlayDropdownPreference(
        items = options.map { it.first },
        selectedIndex = options.indexOfFirst { it.second == current }.coerceAtLeast(0),
        title = title,
        titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
        onSelectedIndexChange = { index -> options.getOrNull(index)?.second?.let(onSelect) },
    )
}

@Composable
private fun InfoRow(text: String) {
    Text(
        text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
    )
}

/** One displayed preference and its existing immediate-write callback. */
internal class PlaybackPreference<T>(val value: T, val change: (T) -> Unit)

@Composable
internal fun PlaybackSettingsContent(
    onClose: () -> Unit,
    hwdec: PlaybackPreference<Boolean>,
    ffmpegAudioPrefer: PlaybackPreference<Boolean>,
    stereoDownmix: PlaybackPreference<Boolean>,
    orientation: PlaybackPreference<PlayerOrientation>,
    seekBackSeconds: PlaybackPreference<Int>,
    seekForwardSeconds: PlaybackPreference<Int>,
    showCenterSeekButtons: PlaybackPreference<Boolean> = PlaybackPreference(false) {},
    controlsAutoHideSeconds: PlaybackPreference<Int>,
    progressTimeRemaining: PlaybackPreference<Boolean>,
    cacheLevel: PlaybackPreference<PlayerCacheLevel>,
    preciseSeek: PlaybackPreference<Boolean>,
    defaultSpeed: PlaybackPreference<Float>,
    audioLang: PlaybackPreference<PlayerLanguage>,
    subtitleLang: PlaybackPreference<PlayerLanguage>,
    preloadNextPercent: PlaybackPreference<Int>,
    introSource: PlaybackPreference<IntroSource>,
    autoSkipIntro: PlaybackPreference<Boolean>,
    autoSkipOutro: PlaybackPreference<Boolean>,
    immediateSkipIntro: PlaybackPreference<Boolean>,
    immediateSkipOutro: PlaybackPreference<Boolean>,
    completionPercent: PlaybackPreference<Int>,
    onOpenAiSubtitle: () -> Unit = {},
    onOpenOnlineSubtitle: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "播放设置",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {

            PreferenceGroup("播放器") {
                ChoiceRow(
                    "解码方式",
                    listOf("硬件解码" to "hw", "软件解码" to "sw"),
                    if (hwdec.value) "hw" else "sw",
                ) { key ->
                    hwdec.change(key == "hw")
                }
                SwitchPreference(
                    title = "FFmpeg 音频解码优先",
                    summary = "解决 TrueHD / E-AC-3 / Atmos / AC-3 / DTS 等无声问题",
                    checked = ffmpegAudioPrefer.value,
                    onCheckedChange = {
                        ffmpegAudioPrefer.change(it)
                    },
                )
                SwitchPreference(
                    title = "多声道立体声下混",
                    summary = "将 5.1 / 7.1 环绕声混音为立体声输出",
                    checked = stereoDownmix.value,
                    onCheckedChange = {
                        stereoDownmix.change(it)
                    },
                )
                ChoiceRow("屏幕方向", PlayerOrientation.entries.map { it.label to it.key }, orientation.value.key) {
                    orientation.change(PlayerOrientation.entries.first { item -> item.key == it })
                }
            }

            PreferenceGroup("播放控制") {
                // 0 = 关闭双击快退/快进，左右独立（与下方「不隐藏」「关闭」同一套路）。
                ChoiceRow("快退时间", listOf("关闭" to "0") + PlayerSettings.SEEK_STEPS.map { "${it} 秒" to it.toString() }, seekBackSeconds.value.toString()) {
                    seekBackSeconds.change(it.toInt())
                }
                ChoiceRow("快进时间", listOf("关闭" to "0") + PlayerSettings.SEEK_STEPS.map { "${it} 秒" to it.toString() }, seekForwardSeconds.value.toString()) {
                    seekForwardSeconds.change(it.toInt())
                }
                SwitchPreference(
                    title = "显示中央快退/快进按钮",
                    summary = "关闭后画面中央不显示按钮，可通过左下角播放/暂停及双击或横滑控制",
                    checked = showCenterSeekButtons.value,
                    onCheckedChange = {
                        showCenterSeekButtons.change(it)
                    },
                )
                ChoiceRow("控制层自动隐藏", PlayerSettings.AUTO_HIDE_STEPS.map { if (it == 0) "不隐藏" to "0" else "${it} 秒" to it.toString() }, controlsAutoHideSeconds.value.toString()) {
                    controlsAutoHideSeconds.change(it.toInt())
                }
                ChoiceRow(
                    "进度条时间模式",
                    listOf("总时长" to "total", "剩余时长" to "remaining"),
                    if (progressTimeRemaining.value) "remaining" else "total",
                ) { key ->
                    progressTimeRemaining.change(key == "remaining")
                }
            }

            PreferenceGroup("播放缓存") {
                ChoiceRow("缓存大小", PlayerCacheLevel.entries.map { it.label to it.key }, cacheLevel.value.key) {
                    cacheLevel.change(PlayerCacheLevel.entries.first { item -> item.key == it })
                }
                SwitchPreference(
                    title = "精准定位精度",
                    checked = preciseSeek.value,
                    onCheckedChange = {
                        preciseSeek.change(it)
                    },
                )
            }

            PreferenceGroup("默认播放速度") {
                ChoiceRow("播放速度", PlayerSettings.SPEEDS.map { "${formatSpeedValue(it)}x" to it.toString() }, defaultSpeed.value.toString()) {
                    defaultSpeed.change(it.toFloat())
                }
            }

            PreferenceGroup("音频与字幕") {
                ChoiceRow("首选音频语言", PlayerLanguage.entries.map { (if (it.key == "auto") "不设置" else it.label) to it.key }, audioLang.value.key) {
                    audioLang.change(PlayerLanguage.entries.first { item -> item.key == it })
                }
                ChoiceRow("首选字幕语言", PlayerLanguage.entries.map { (if (it.key == "auto") "不设置" else it.label) to it.key }, subtitleLang.value.key) {
                    subtitleLang.change(PlayerLanguage.entries.first { item -> item.key == it })
                }
                val aiRevision = AiSubtitlePrefs.revision
                val aiConfig = remember(aiRevision) { AiSubtitlePrefs.load() }
                val aiSummary = buildList {
                    if (PlayerSettings.aiSubtitleEnabled) add("已开启") else add("未开启")
                    if (PlayerSettings.aiSubtitleBilingual) add("双语") else add("仅译文")
                    if (PlayerSettings.aiSubtitleRemoveFillers) add("去语气词")
                    if (PlayerSettings.aiSubtitleRemoveSdh) add("去听障词")
                    if (!aiConfig.isConfigured) add("未填接口")
                }.joinToString(" · ")
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Ai,
                    title = "AI 字幕翻译",
                    summary = aiSummary,
                    onClick = onOpenAiSubtitle,
                )
                val onlineRevision = OnlineSubtitlePrefs.revision
                val onlineConfig = remember(onlineRevision) { OnlineSubtitlePrefs.load() }
                val onlineSummary = buildList {
                    if (onlineConfig.thunderEnabled) add("迅雷")
                    if (onlineConfig.assrtEnabled) {
                        if (onlineConfig.isAssrtConfigured) add("伪射手已配置") else add("伪射手待填 Token")
                    }
                    if (isEmpty()) add("已全部关闭")
                }.joinToString(" · ")
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Search,
                    title = "在线字幕搜索",
                    summary = onlineSummary,
                    onClick = onOpenOnlineSubtitle,
                )
            }

            PreferenceGroup("预加载下一集") {
                ChoiceRow("预加载下一集", PlayerSettings.PRELOAD_PERCENTS.map { if (it == 0) "关闭" to "0" else "${it}%" to it.toString() }, preloadNextPercent.value.toString()) {
                    preloadNextPercent.change(it.toInt())
                }
            }

            PreferenceGroup("片头片尾") {
                ChoiceRow("数据源", IntroSource.entries.map { it.label to it.key }, introSource.value.key) {
                    introSource.change(IntroSource.entries.first { item -> item.key == it })
                }
                SwitchPreference(
                    title = "自动跳过片头",
                    checked = autoSkipIntro.value,
                    onCheckedChange = {
                        autoSkipIntro.change(it)
                    },
                )
                SwitchPreference(
                    title = "自动跳过片尾",
                    checked = autoSkipOutro.value,
                    onCheckedChange = {
                        autoSkipOutro.change(it)
                    },
                )
                SwitchPreference(
                    title = "立即跳过片头",
                    checked = immediateSkipIntro.value,
                    onCheckedChange = {
                        immediateSkipIntro.change(it)
                    },
                )
                SwitchPreference(
                    title = "立即跳过片尾",
                    checked = immediateSkipOutro.value,
                    onCheckedChange = {
                        immediateSkipOutro.change(it)
                    },
                )
                InfoRow("自动跳过与立即跳过都开启时，进入片头/片尾段就自动跳；关掉立即跳过则只显示「跳过」按钮手动点。片头、片尾分别生效。")
            }

            PreferenceGroup("观看") {
                ChoiceRow("看完判定", PlayerSettings.COMPLETION_PERCENTS.map { "${it}%" to it.toString() }, completionPercent.value.toString()) {
                    completionPercent.change(it.toInt())
                }
            }
        }
    }
}
