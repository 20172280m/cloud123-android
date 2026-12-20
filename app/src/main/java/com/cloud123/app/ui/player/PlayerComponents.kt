package com.cloud123.app.ui.player

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onLongClick
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.FillMode
import com.cloud123.app.core.formatSpeed
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** 音频封面占位：与鸿蒙端 FileAudioStage 的圆形封面同构。 */
@Composable
fun AudioArtwork(fileName: String) {
    Column(
        modifier = Modifier.fillMaxSize().background(MediaBackground),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(180.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.122f))
                .border(1.dp, MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.149f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixSymbols.music1, null, tint = MediaText, modifier = Modifier.size(64.dp))
        }
        Spacer(Modifier.height(Space.xl))
        Text(
            fileName,
            color = MediaText,
            fontSize = FontSize.body,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Space.xxl),
        )
    }
}

/** 顶部控制区：状态信息行 + 返回/来源徽章 + 顶部快捷按钮（选集 / 片头片尾 / 铺满全屏 / 播放设置）。 */
@Composable
fun PlayerTopBar(
    title: String,
    bandwidth: Long,
    onClose: () -> Unit,
    onToggle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    clockText: String = "",
    batteryPercent: Int = -1,
    batteryCharging: Boolean = false,
    sourceBadge: String = "",
    sourceLabel: String = "",
    hasEpisodes: Boolean = false,
    fillMode: FillMode = FillMode.FIT,
    showActions: Boolean = onToggle != null,
    onOpenMenu: (PlayerMenu) -> Unit = {},
    onToggleFill: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(MediaScrim.copy(alpha = 0.85f), Color.Transparent)))
            .statusBarsPadding()
            .padding(horizontal = Space.sm, vertical = Space.xxs),
    ) {
        if (clockText.isNotEmpty() || bandwidth > 0 || batteryPercent >= 0) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.xs, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (clockText.isNotEmpty()) {
                    Text(clockText, color = MediaText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.weight(1f))
                if (bandwidth > 0) {
                    Text(
                        formatSpeed(bandwidth),
                        color = MediaText,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = Space.xs),
                    )
                }
                if (batteryPercent >= 0) {
                    Text(
                        "$batteryPercent%",
                        color = MediaText,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    PlayerBatteryGlyph(percent = batteryPercent, charging = batteryCharging)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(MiuixSymbols.close1, "关闭", tint = MediaText, modifier = Modifier.size(22.dp))
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (onToggle != null) Modifier.clickable { onToggle() } else Modifier)
                    .padding(horizontal = Space.xs),
            ) {
                Text(
                    text = title,
                    color = MediaText,
                    fontSize = FontSize.callout,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showActions) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (hasEpisodes) {
                        TopActionIcon(MiuixSymbols.playlist, "选集") { onOpenMenu(PlayerMenu.EPISODES) }
                    }
                    TopActionIcon(MiuixSymbols.skipBoltCircle, "片头片尾") { onOpenMenu(PlayerMenu.INTRO_OUTRO_QUICK) }
                    TopActionIcon(
                        icon = if (fillMode == FillMode.FIT) MiuixSymbols.expandDiagonal else MiuixSymbols.collapseDiagonal,
                        label = if (fillMode == FillMode.FIT) "铺满全屏" else "适应画面",
                        onClick = onToggleFill,
                    )
                    TopActionIcon(MiuixSymbols.settings, "播放设置") { onOpenMenu(PlayerMenu.SETTINGS) }
                }
            }
        }
        if (sourceLabel.isNotBlank()) {
            Row(
                modifier = Modifier.padding(start = 42.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34C759)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = sourceBadge.ifBlank { "1" },
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = sourceLabel,
                    color = MediaTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TopActionIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, label, Modifier.size(21.dp), tint = MediaText)
    }
}

@Composable
private fun PlayerBatteryGlyph(percent: Int, charging: Boolean) {
    val clamped = percent.coerceIn(0, 100)
    val fillColor = when {
        charging -> Color(0xFF34C759)
        clamped <= 20 -> Color(0xFFFF453A)
        clamped <= 50 -> Color(0xFFFF9F0A)
        else -> Color.White
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(2.5.dp))
                .border(1.dp, Color.White.copy(alpha = 0.78f), RoundedCornerShape(2.5.dp))
                .padding(1.5.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped / 100f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(fillColor),
            )
        }
        Box(
            modifier = Modifier
                .padding(start = 1.dp)
                .width(1.5.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White.copy(alpha = 0.78f)),
        )
    }
}

/** 锁定、旋转屏幕等两侧边栏悬浮图标（无底框极简样式）。 */
@Composable
fun PlayerActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp), backgroundColor = Color.Transparent) {
        Icon(icon, label, Modifier.size(23.dp), tint = MediaText)
    }
}

internal fun shouldShowRightEdgeActions(menu: PlayerMenu): Boolean =
    menu == PlayerMenu.NONE

/** 播放器最右边中间操作区：显示极简旋转屏幕图标（右中居中，避让右侧完整浮窗）。 */
@Composable
internal fun PlayerRightActionButtons(
    fullscreen: Boolean,
    hasEpisodes: Boolean,
    onRotate: () -> Unit,
    onOpenEpisodes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().padding(end = Space.xl),
        contentAlignment = Alignment.CenterEnd,
    ) {
        PlayerActionButton(
            icon = MiuixSymbols.rotateScreen,
            label = if (fullscreen) "切为竖屏" else "旋转全屏",
            onClick = onRotate,
        )
    }
}

/** 底部控制层：片名与编码参数行 + 进度行 + 左播控右功能（倍速 / 音轨 / 字幕）。 */
@Composable
fun PlayerControlBar(
    ui: PlayerUi,
    episodes: List<com.cloud123.app.model.PanFile>,
    episodeIndex: Int,
    speed: Float,
    tailText: String,
    marks: IntroOutroMarks,
    onTogglePlay: () -> Unit,
    onStepEpisode: (Int) -> Unit,
    onOpenMenu: (PlayerMenu) -> Unit,
    onScrubStart: () -> Unit,
    onScrubEnd: (Long) -> Unit,
    onSeekTap: (Long) -> Unit,
    onLongPressProgress: () -> Unit,
    showTrackButtons: Boolean = true,
    chips: List<String> = emptyList(),
    mediaTitle: String = "",
    techSummary: String = "",
    fillMode: FillMode = FillMode.FIT,
    onToggleFill: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.88f))))
            .navigationBarsPadding()
            .padding(bottom = Space.xs),
    ) {
        if (mediaTitle.isNotBlank() || techSummary.isNotBlank()) {
            Column(
                modifier = Modifier.padding(horizontal = Space.md, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (mediaTitle.isNotBlank()) {
                    Text(
                        text = mediaTitle,
                        color = MediaText,
                        fontSize = FontSize.callout,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val summaryLine = techSummary.ifBlank { chips.joinToString("  ") }
                if (summaryLine.isNotBlank()) {
                    Text(
                        text = summaryLine,
                        color = MediaTextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else if (chips.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.md).padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                chips.forEach { chip ->
                    Text(
                        chip,
                        color = MediaTextSecondary,
                        fontSize = FontSize.caption,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.xs))
                            .background(MediaOverlay)
                            .padding(horizontal = Space.xs, vertical = 2.dp),
                    )
                }
            }
        }
        VideoProgressRow(
            ui = ui,
            marks = marks,
            tailText = tailText,
            barOnly = false,
            onScrubStart = onScrubStart,
            onScrubEnd = onScrubEnd,
            onSeekTap = onSeekTap,
            onOpenMarks = onLongPressProgress,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = if (ui.playing) MiuixSymbols.pause else MiuixSymbols.play,
                    contentDescription = if (ui.playing) "暂停" else "播放",
                    tint = MediaText,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(2.dp))
            ControlIcon(
                icon = MiuixSymbols.nextEpisode,
                label = "下一集",
                enabled = episodeIndex >= 0 && episodeIndex + 1 < episodes.size,
            ) { onStepEpisode(1) }
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .clickable { onOpenMenu(PlayerMenu.SPEED) }
                        .semantics { contentDescription = "播放倍速 ${speedChipLabel(speed)}" }
                        .padding(horizontal = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = MiuixSymbols.speedGauge,
                        contentDescription = null,
                        tint = MediaText,
                        modifier = Modifier.size(21.dp),
                    )
                    if (speed != 1f) {
                        Text(
                            text = "${formatSpeedValue(speed)}x",
                            color = MediaText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (showTrackButtons) {
                    ControlIcon(icon = MiuixSymbols.audioWaveCircle, label = "音轨") { onOpenMenu(PlayerMenu.AUDIO) }
                    ControlIcon(icon = MiuixSymbols.subtitleCard, label = "字幕") { onOpenMenu(PlayerMenu.SUBTITLE) }
                }
            }
        }
    }
}

@Composable
private fun ControlIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(icon, label, Modifier.size(22.dp), tint = if (enabled) MediaText else MediaText.copy(alpha = 0.38f))
    }
}

internal fun nextQuickFillMode(current: FillMode): FillMode =
    if (current == FillMode.FIT) FillMode.CROP else FillMode.FIT

/** 进度行：起止时间 + 可拖动进度条；「常显」模式只画进度条。 */
@Composable
fun VideoProgressRow(
    ui: PlayerUi,
    marks: IntroOutroMarks,
    tailText: String,
    barOnly: Boolean,
    onScrubStart: () -> Unit,
    onScrubEnd: (Long) -> Unit,
    onSeekTap: (Long) -> Unit,
    onOpenMarks: () -> Unit,
) {
    if (!barOnly) {
        Row(
            modifier = Modifier.fillMaxWidth().height(22.dp).padding(horizontal = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatClock(ui.positionMs), color = MediaText, fontSize = FontSize.caption)
            Spacer(Modifier.weight(1f))
            Text(tailText, color = MediaTextSecondary, fontSize = FontSize.caption)
        }
    }
    VideoProgressBar(
        positionMs = ui.positionMs,
        durationMs = ui.durationMs,
        bufferedMs = ui.bufferedMs,
        marks = marks,
        onScrubStart = onScrubStart,
        onScrubEnd = onScrubEnd,
        onSeekTap = onSeekTap,
        onLongPress = onOpenMarks,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
    )
}

@Composable
private fun VideoProgressBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    marks: IntroOutroMarks,
    onScrubStart: () -> Unit,
    onScrubEnd: (Long) -> Unit,
    onSeekTap: (Long) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val duration = durationMs.coerceAtLeast(1)
    val played = if (dragging) dragValue else (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val buffered = (bufferedMs.toFloat() / duration).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val thumbRadius = with(density) { (if (dragging) 7.dp else 5.5.dp).toPx() }
    val trackHeight = with(density) { 4.dp.toPx() }
    val playedColor = MediaText
    val thumbOutlineColor = MediaText
    val trackColor = MediaTrack
    val bufferedColor = MediaBuffered
    val introColor = MediaSegmentIntro
    val outroColor = MediaSegmentOutro
    val latestDuration by rememberUpdatedState(durationMs.coerceAtLeast(0L))
    val latestPosition by rememberUpdatedState(positionMs)
    val startScrub by rememberUpdatedState(onScrubStart)
    val finishScrub by rememberUpdatedState(onScrubEnd)
    val seek by rememberUpdatedState(onSeekTap)
    val openMarks by rememberUpdatedState(onLongPress)

    Box(
        modifier = modifier
            .height(30.dp)
            .clearAndSetSemantics {
                contentDescription = "播放进度"
                if (durationMs > 0) {
                    stateDescription = "${formatClock((played * durationMs).toLong())}，共 ${formatClock(durationMs)}"
                    progressBarRangeInfo = ProgressBarRangeInfo(played, 0f..1f)
                    setProgress { fraction ->
                        seek((fraction.coerceIn(0f, 1f) * latestDuration).toLong())
                        true
                    }
                }
                onLongClick(label = "标记片头片尾") { openMarks(); true }
            }
            .pointerInput(thumbRadius) {
                detectTapGestures(
                    onTap = { offset ->
                        val inset = thumbRadius.coerceAtMost(size.width / 2f)
                        val fraction = ((offset.x - inset) / (size.width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        if (latestDuration > 0) seek((fraction * latestDuration).toLong())
                    },
                    onLongPress = { openMarks() },
                )
            }
            .pointerInput(thumbRadius) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val inset = thumbRadius.coerceAtMost(size.width / 2f)
                        dragValue = ((offset.x - inset) / (size.width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        startScrub()
                    },
                    onDrag = { change, _ ->
                        val inset = thumbRadius.coerceAtMost(size.width / 2f)
                        dragValue = ((change.position.x - inset) / (size.width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        change.consume()
                    },
                    onDragEnd = {
                        dragging = false
                        finishScrub((dragValue * latestDuration).toLong())
                    },
                    onDragCancel = {
                        dragging = false
                        finishScrub(latestPosition)
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(30.dp).align(Alignment.Center)) {
            val inset = thumbRadius.coerceAtMost(size.width / 2f)
            val trackWidth = (size.width - inset * 2f).coerceAtLeast(0f)
            val centerY = size.height / 2f
            val top = centerY - trackHeight / 2f
            val trackSize = Size(trackWidth, trackHeight)
            val trackOffset = Offset(inset, top)
            val cornerRadius = CornerRadius(trackHeight / 2f)
            drawRoundRect(trackColor, trackOffset, trackSize, cornerRadius)
            if (buffered > 0f) {
                drawRoundRect(bufferedColor, trackOffset, Size(trackWidth * buffered, trackHeight), cornerRadius)
            }
            if (durationMs > 0) {
                if (marks.introMs > 0) {
                    // 片头段画在开始~结束之间，不再默认从 0 画起。
                    val introEnd = (marks.introMs / durationMs.toFloat()).coerceIn(0f, 1f)
                    val introStart = (marks.introStartMs / durationMs.toFloat()).coerceIn(0f, introEnd)
                    drawRoundRect(
                        introColor,
                        Offset(inset + trackWidth * introStart, top),
                        Size(trackWidth * (introEnd - introStart), trackHeight),
                        cornerRadius,
                    )
                }
                if (marks.outroMs > 0) {
                    val outro = (marks.outroMs / durationMs.toFloat()).coerceIn(0f, 1f)
                    drawRoundRect(
                        outroColor,
                        Offset(inset + trackWidth * (1f - outro), top),
                        Size(trackWidth * outro, trackHeight),
                        cornerRadius,
                    )
                }
            }
            val playedX = inset + trackWidth * played
            if (durationMs > 0 && played > 0f) {
                drawRoundRect(playedColor, trackOffset, Size(trackWidth * played, trackHeight), cornerRadius)
            }
            if (durationMs > 0) {
                val thumbCenter = Offset(playedX, centerY)
                drawCircle(thumbOutlineColor, thumbRadius, thumbCenter)
            }
        }
        if (dragging) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(bottom = 0.dp),
            ) {
                Text(
                    formatClock((dragValue * durationMs).toLong()),
                    color = MediaText,
                    fontSize = FontSize.caption,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.xs))
                        .background(MediaScrim)
                        .padding(horizontal = Space.xs, vertical = 2.dp),
                )
            }
        }
    }
}

/** 使用已按字幕时钟同步的文字，布局层仅负责样式。 */
@Composable
fun SubtitleOverlay(
    lines: List<CueLine>,
    fontSize: Int,
    position: Int,
    backdrop: Boolean,
) {
    val text = lines.joinToString("\n") { it.text }
    if (text.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bottomFraction = 0.03f + (position.coerceIn(0, 100) / 100f) * 0.62f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = Space.xxl,
                    end = Space.xxl,
                    bottom = (maxHeight * bottomFraction),
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                text = text,
                color = MiuixTheme.colorScheme.onPrimary,
                fontSize = (fontSize / 2f).coerceIn(11f, 34f).sp,
                lineHeight = (fontSize / 1.6f).sp,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.xs))
                    .then(if (backdrop) Modifier.background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.6f)) else Modifier)
                    .padding(horizontal = if (backdrop) Space.xs else 0.dp, vertical = if (backdrop) 2.dp else 0.dp),
            )
        }
    }
}

/** 手势 HUD：亮度 / 音量 / 进度 / 长按加速。 */
@Composable
fun HudCard(hud: HudState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(200.dp)
            .clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.8f))
            .border(1.dp, MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.122f), RoundedCornerShape(Radius.md))
            .padding(horizontal = Space.md, vertical = Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val icon = when (hud.kind) {
            "brightness" -> MiuixSymbols.displayBrightness
            "volume" -> MiuixSymbols.volumeUp
            "speed" -> MiuixSymbols.playbackSpeed
            else -> if (hud.direction >= 0) MiuixSymbols.forward else MiuixSymbols.back
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Icon(icon, null, tint = MediaText, modifier = Modifier.size(18.dp))
            Text(hud.text, color = MediaText, fontSize = FontSize.sub, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = hud.value.coerceIn(0f, 1f),
            modifier = Modifier.fillMaxWidth(),
            height = 4.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MediaText, backgroundColor = MediaTrack),
        )
        if (hud.detail.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(hud.detail, color = MediaTextSecondary, fontSize = 10.sp)
        }
    }
}

/** 双击两侧的分区反馈气泡。 */
@Composable
fun RippleBubble(color: Color, title: String, text: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = color, fontSize = FontSize.headline, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = MediaTextSecondary, fontSize = FontSize.caption)
    }
}

/** 播完面板：下一集倒计时 / 重播 / 标记片尾。 */
@Composable
fun CompletionPanel(
    hasNext: Boolean,
    nextLabel: String,
    countdown: Int,
    onNext: () -> Unit,
    onCancelAuto: () -> Unit,
    onReplay: () -> Unit,
    onMark: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.padding(Space.md).widthIn(max = 320.dp).fillMaxWidth(),
            insideMargin = PaddingValues(Space.lg),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("播放完成", modifier = Modifier.align(Alignment.CenterHorizontally), color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.title, fontWeight = FontWeight.SemiBold)
            if (hasNext && nextLabel.isNotEmpty()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    if (nextLabel.startsWith("下一集")) nextLabel else "下一集：$nextLabel",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (countdown > 0) {
                Spacer(Modifier.height(Space.xs))
                Text("$countdown 秒后自动播放下一集", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
            }
            Spacer(Modifier.height(Space.lg))
            if (hasNext) {
                PanelButton("下一集", primary = true, onClick = onNext, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(Space.xs))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                PanelButton("重播", primary = !hasNext, onClick = onReplay, modifier = Modifier.weight(1f))
                PanelButton("标记片尾", primary = false, onClick = onMark, modifier = Modifier.weight(1f))
            }
            if (countdown > 0) {
                Spacer(Modifier.height(Space.sm))
                TextButton(
                    text = "取消自动播放",
                    onClick = { onCancelAuto() },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(Space.xs),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            }
            }
        }
    }
}

@Composable
private fun PanelButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier) {
    TextButton(
        text = text,
        modifier = modifier,
        onClick = onClick,
        colors = if (primary) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
    )
}



/**
 * 播放页手势：单击 / 双击（由调用方判定）/ 长按 / 横竖滑。
 * 超过系统触摸阈值后拖动。静止按住也会在系统长按超时后触发。
 */
fun Modifier.playerGestures(
    gestureKey: Any,
    onTap: (x: Float, y: Float) -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressEnd: () -> Unit,
    onPanStart: (Float) -> Unit,
    onPan: (totalDx: Float, totalDy: Float, width: Float, height: Float) -> Unit,
    onPanEnd: () -> Unit,
): Modifier = this.then(
    Modifier.pointerInput(gestureKey) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = down.position
            onPanStart(start.x)
            var panning = false
            var held = false
            var tapped = false
            try {
                // 使用 AwaitPointerEventScope 的超时。细小抖动不会重新计时。
                val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (!panning) {
                        val changes = awaitPointerEvent().changes
                        val change = changes.singleOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || changes.size != 1) break
                        if (!change.pressed) {
                            tapped = true
                            break
                        }
                        val delta = change.position - start
                        if (delta.getDistance() > viewConfiguration.touchSlop) {
                            panning = true
                            onPan(delta.x, delta.y, size.width.toFloat(), size.height.toFloat())
                            change.consume()
                        }
                    }
                    true
                }
                if (decided == null) {
                    held = true
                    onLongPressStart()
                }
                if (tapped) onTap(start.x, start.y)
                while (panning || held) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || !change.pressed || change.isConsumed) break
                    if (panning) {
                        val delta = change.position - start
                        onPan(delta.x, delta.y, size.width.toFloat(), size.height.toFloat())
                    }
                    change.consume()
                }
            } finally {
                if (held) onLongPressEnd()
                if (panning) onPanEnd()
            }
        }
    }
)

/** 播放页「更多」快捷菜单的展示参数。 */
data class QuickMenuState(
    val hwdec: Boolean,
    val fillMode: com.cloud123.app.core.FillMode,
    val playMode: com.cloud123.app.core.PlayMode,
    val sleepMinutes: Int,
    val endAfterEpisode: Boolean,
    val autoSkip: Boolean,
    val progressAlways: Boolean,
    val marksSummary: String,
)
