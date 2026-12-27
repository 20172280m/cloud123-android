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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Shadow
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

private val HudPillFill = Color(0xA61C1D22)
private val HudPillBorder = Color.White.copy(alpha = 0.14f)
private val PortraitIconHalo = Color.Black.copy(alpha = 0.28f)

internal fun isPortraitPlayerLayout(widthDp: Int, heightDp: Int): Boolean = heightDp >= widthDp

@Composable
internal fun rememberIsPortraitPlayer(): Boolean {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    return isPortraitPlayerLayout(config.screenWidthDp, config.screenHeightDp)
}

/** 顶部控制区：竖屏参考光鸭极简布局（大触控返回 / 投屏 / 画中画 / 更多 + 两行大标题 + 轻量状态），横屏保持原有胶囊布局。 */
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
    castActive: Boolean = false,
    showActions: Boolean = onToggle != null,
    onOpenMenu: (PlayerMenu) -> Unit = {},
    onToggleFill: () -> Unit = {},
    onRotate: () -> Unit = {},
    onPip: () -> Unit = {},
    onCast: () -> Unit = { onOpenMenu(PlayerMenu.CAST) },
    onScaleMenu: () -> Unit = { onOpenMenu(PlayerMenu.SCALE) },
) {
    val showSourceFallback = title.isBlank() && sourceLabel.isNotBlank()
    val effectiveTitle = if (title.isNotBlank()) title else if (showSourceFallback) sourceLabel else ""
    val hasStatus = clockText.isNotEmpty() || bandwidth > 0 || batteryPercent >= 0
    val statusStyle = androidx.compose.ui.text.TextStyle(
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.72f),
            offset = Offset(0f, 1f),
            blurRadius = 3f,
        ),
    )
    val isPortrait = rememberIsPortraitPlayer()
    if (isPortrait) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(MediaScrim.copy(alpha = 0.80f), Color.Transparent)))
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PortraitBareIconButton(
                    icon = MiuixSymbols.back,
                    label = "返回",
                    size = 52.dp,
                    iconSize = 29.dp,
                    onClick = onClose,
                )
                Spacer(Modifier.weight(1f))
                if (showActions) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        PortraitBareIconButton(
                            icon = MiuixSymbols.castScreen,
                            label = if (castActive) "投屏中" else "投屏",
                            tint = if (castActive) Color(0xFF4C9BFF) else MediaText,
                            size = 52.dp,
                            iconSize = 27.dp,
                            onClick = onCast,
                        )
                        PortraitBareIconButton(
                            icon = MiuixSymbols.pictureInPicture,
                            label = "画中画",
                            size = 52.dp,
                            iconSize = 27.dp,
                            onClick = onPip,
                        )
                        PortraitBareIconButton(
                            icon = MiuixSymbols.more,
                            label = "播放设置",
                            size = 52.dp,
                            iconSize = 29.dp,
                            onClick = { onOpenMenu(PlayerMenu.SETTINGS) },
                        )
                    }
                }
            }
            if (effectiveTitle.isNotBlank()) {
                Text(
                    text = effectiveTitle,
                    color = MediaText,
                    fontSize = 20.5.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (onToggle != null) Modifier.clickable { onToggle() } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                )
            }
            if (hasStatus) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (bandwidth > 0) {
                        Text(
                            text = formatSpeed(bandwidth),
                            color = MediaText.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = statusStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (clockText.isNotEmpty()) {
                        Text(
                            text = clockText,
                            color = MediaText.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = statusStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (batteryPercent >= 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            PlayerBatteryGlyph(percent = batteryPercent, charging = batteryCharging)
                            Text(
                                text = "$batteryPercent%",
                                color = MediaText.copy(alpha = 0.78f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = statusStyle,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(MediaScrim.copy(alpha = 0.78f), Color.Transparent)))
            .statusBarsPadding()
            .padding(horizontal = Space.md, vertical = 6.dp),
    ) {
        val compact = maxWidth < 520.dp
        val leftBtnSize = if (compact) 34.dp else 38.dp
        val actionIconBtnSize = if (compact) 30.dp else 34.dp
        val leftIconSize = if (compact) 17.dp else 19.dp
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HudCircleButton(
                    icon = MiuixSymbols.close1,
                    label = "关闭",
                    size = leftBtnSize,
                    iconSize = leftIconSize,
                    onClick = onClose,
                )
                if (showActions) {
                    Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
                    Row(
                        modifier = Modifier
                            .height(leftBtnSize)
                            .clip(CircleShape)
                            .background(HudPillFill)
                            .border(0.8.dp, HudPillBorder, CircleShape)
                            .padding(horizontal = if (compact) 3.dp else 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
                    ) {
                        TopActionIcon(
                            icon = MiuixSymbols.castScreen,
                            label = if (castActive) "投屏中" else "投屏",
                            tint = if (castActive) Color(0xFF4C9BFF) else MediaText,
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                            onClick = onCast,
                        )
                        TopActionIcon(
                            icon = MiuixSymbols.aspectRatioCircle,
                            label = "画面比例",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                            onClick = onScaleMenu,
                        )
                        TopActionIcon(
                            icon = MiuixSymbols.rotateScreen,
                            label = "旋转屏幕",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                            onClick = onRotate,
                        )
                    }
                }
                Spacer(Modifier.width(if (compact) 6.dp else 12.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (onToggle != null) Modifier.clickable { onToggle() } else Modifier)
                        .padding(end = if (compact) 4.dp else Space.xs),
                ) {
                    if (!compact && effectiveTitle.isNotBlank()) {
                        Text(
                            text = effectiveTitle,
                            color = MediaText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showActions) {
                    Row(
                        modifier = Modifier
                            .height(leftBtnSize)
                            .clip(CircleShape)
                            .background(HudPillFill)
                            .border(0.8.dp, HudPillBorder, CircleShape)
                            .padding(horizontal = if (compact) 3.dp else 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
                    ) {
                        TopActionIcon(
                            icon = MiuixSymbols.pictureInPicture,
                            label = "画中画",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                            onClick = onPip,
                        )
                        TopActionIcon(
                            icon = MiuixSymbols.skipBoltCircle,
                            label = "片头片尾",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                        ) { onOpenMenu(PlayerMenu.INTRO_OUTRO_QUICK) }
                        TopActionIcon(
                            icon = MiuixSymbols.settings,
                            label = "播放设置",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                        ) { onOpenMenu(PlayerMenu.SETTINGS) }
                        TopActionIcon(
                            icon = MiuixSymbols.info,
                            label = "播放信息",
                            size = actionIconBtnSize,
                            iconSize = leftIconSize,
                        ) { onOpenMenu(PlayerMenu.MEDIA_INFO) }
                    }
                }
            }
            if ((compact && effectiveTitle.isNotBlank()) || hasStatus) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, start = 2.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (compact && effectiveTitle.isNotBlank()) {
                        Text(
                            text = effectiveTitle,
                            color = MediaText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = Space.xs),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (hasStatus) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (bandwidth > 0) {
                                Text(
                                    text = formatSpeed(bandwidth),
                                    color = MediaText.copy(alpha = 0.90f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = statusStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (clockText.isNotEmpty()) {
                                Text(
                                    text = clockText,
                                    color = MediaText.copy(alpha = 0.90f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = statusStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (batteryPercent >= 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    PlayerBatteryGlyph(percent = batteryPercent, charging = batteryCharging)
                                    Text(
                                        text = "$batteryPercent%",
                                        color = MediaText.copy(alpha = 0.90f),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = statusStyle,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    label: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(HudPillFill)
            .border(0.8.dp, HudPillBorder, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize), tint = MediaText)
    }
}

@Composable
private fun TopActionIcon(
    icon: ImageVector,
    label: String,
    tint: Color = MediaText,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(size), minWidth = 0.dp) {
        Icon(icon, label, Modifier.size(iconSize), tint = tint)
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
                .border(0.95.dp, Color.White.copy(alpha = 0.82f), RoundedCornerShape(2.5.dp))
                .padding(1.3.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped / 100f)
                    .height(7.2.dp)
                    .clip(RoundedCornerShape(1.3.dp))
                    .background(fillColor),
            )
        }
        Box(
            modifier = Modifier
                .padding(start = 1.dp)
                .width(1.5.dp)
                .height(3.8.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White.copy(alpha = 0.82f)),
        )
    }
}

@Composable
private fun PortraitBareIconButton(
    icon: ImageVector,
    label: String,
    tint: Color = MediaText,
    size: androidx.compose.ui.unit.Dp = 52.dp,
    iconSize: androidx.compose.ui.unit.Dp = 28.dp,
    withHalo: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(if (withHalo) Modifier.background(PortraitIconHalo) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            null,
            Modifier.size(iconSize),
            tint = if (enabled) tint else tint.copy(alpha = 0.36f),
        )
    }
}

@Composable
private fun PortraitBottomTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = MediaText,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 竖屏右下角垂直操作列：单手拇指区（锁定 / 旋转屏幕 / 画面比例），大图标 + 52dp 触控热区避免误触。 */
@Composable
internal fun PlayerPortraitSideRail(
    locked: Boolean,
    onToggleLock: () -> Unit,
    onRotate: () -> Unit,
    onScaleMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .navigationBarsPadding()
            .padding(end = 10.dp, bottom = 160.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PortraitBareIconButton(
            icon = if (locked) MiuixSymbols.lock else MiuixSymbols.unlock,
            label = if (locked) "解锁" else "锁定",
            size = 52.dp,
            iconSize = 29.dp,
            withHalo = true,
            onClick = onToggleLock,
        )
        if (!locked) {
            PortraitBareIconButton(
                icon = MiuixSymbols.rotateScreen,
                label = "旋转屏幕",
                size = 52.dp,
                iconSize = 28.dp,
                withHalo = true,
                onClick = onRotate,
            )
            PortraitBareIconButton(
                icon = MiuixSymbols.aspectRatioCircle,
                label = "画面比例",
                size = 52.dp,
                iconSize = 28.dp,
                withHalo = true,
                onClick = onScaleMenu,
            )
        }
    }
}

/** 左侧锁定 / 解锁圆形悬浮按钮。 */
@Composable
fun PlayerActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    HudCircleButton(
        icon = icon,
        label = label,
        size = 46.dp,
        iconSize = 21.dp,
        onClick = onClick,
    )
}

internal fun shouldShowRightEdgeActions(menu: PlayerMenu): Boolean = false

/** 中央快退/快进按钮区：仅在设置开启时显示（播放/暂停已移至底栏左下角）。 */
@Composable
internal fun PlayerCenterControls(
    playing: Boolean,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    onSeekBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekForward: () -> Unit,
    modifier: Modifier = Modifier,
    showSeekButtons: Boolean = false,
) {
    if (!showSeekButtons) return
    BoxWithConstraints(modifier = modifier) {
        val wide = maxWidth.value >= 560f
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 120.dp else 72.dp),
        ) {
            SeekStepCircleButton(
                icon = MiuixSymbols.seekBackCircle,
                seconds = seekBackSeconds,
                label = "快退 ${seekBackSeconds} 秒",
                onClick = onSeekBack,
            )
            SeekStepCircleButton(
                icon = MiuixSymbols.seekForwardCircle,
                seconds = seekForwardSeconds,
                label = "快进 ${seekForwardSeconds} 秒",
                onClick = onSeekForward,
            )
        }
    }
}

@Composable
private fun SeekStepCircleButton(
    icon: ImageVector,
    seconds: Int,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(HudPillFill)
            .border(0.8.dp, HudPillBorder, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, modifier = Modifier.size(30.dp), tint = MediaText)
        Text(
            text = seconds.coerceAtLeast(1).toString(),
            color = MediaText,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.offset(y = 1.5.dp),
        )
    }
}

/** 播放器最右边中间操作区（旋转已移至顶栏胶囊，保留签名兼容调用）。 */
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

/** 底部控制层：进度条 + 左（播放/暂停 | 下一集）胶囊 + 右（字幕 / 音轨 / 倍速 | 选集）胶囊。 */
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
    val hasMultipleEpisodes = episodes.size > 1
    val nextEnabled = episodeIndex >= 0 && episodeIndex + 1 < episodes.size
    val isPortrait = rememberIsPortraitPlayer()
    if (isPortrait) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.88f))))
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 18.dp),
        ) {
            if (mediaTitle.isNotBlank()) {
                Text(
                    text = mediaTitle,
                    color = MediaText.copy(alpha = 0.90f),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatClock(ui.positionMs),
                    color = MediaText,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = " / ",
                    color = MediaTextSecondary.copy(alpha = 0.60f),
                    fontSize = 14.5.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = tailText,
                    color = MediaTextSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            VideoProgressBar(
                positionMs = ui.positionMs,
                durationMs = ui.durationMs,
                bufferedMs = ui.bufferedMs,
                marks = marks,
                onScrubStart = onScrubStart,
                onScrubEnd = onScrubEnd,
                onSeekTap = onSeekTap,
                onLongPress = onLongPressProgress,
                touchHeight = 46.dp,
                trackHeightDp = 5.5.dp,
                restingThumbRadius = 9.5.dp,
                draggingThumbRadius = 12.5.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PortraitBareIconButton(
                    icon = if (ui.playing) MiuixSymbols.pause else MiuixSymbols.play,
                    label = if (ui.playing) "暂停" else "播放",
                    size = 52.dp,
                    iconSize = 32.dp,
                    onClick = onTogglePlay,
                )
                if (hasMultipleEpisodes) {
                    PortraitBareIconButton(
                        icon = MiuixSymbols.nextEpisode,
                        label = "下一集",
                        size = 50.dp,
                        iconSize = 28.dp,
                        enabled = nextEnabled,
                        onClick = { onStepEpisode(1) },
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showTrackButtons) {
                        PortraitBottomTextButton(
                            text = "音轨",
                            onClick = { onOpenMenu(PlayerMenu.AUDIO) },
                        )
                    }
                    PortraitBottomTextButton(
                        text = if (speed == 1f) "倍速" else "${formatSpeedValue(speed)}x",
                        onClick = { onOpenMenu(PlayerMenu.SPEED) },
                    )
                    if (showTrackButtons) {
                        PortraitBottomTextButton(
                            text = "字幕",
                            onClick = { onOpenMenu(PlayerMenu.SUBTITLE) },
                        )
                    }
                }
                if (hasMultipleEpisodes) {
                    PortraitBareIconButton(
                        icon = MiuixSymbols.playlist,
                        label = "选集",
                        size = 50.dp,
                        iconSize = 28.dp,
                        onClick = { onOpenMenu(PlayerMenu.EPISODES) },
                    )
                }
            }
        }
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.82f))))
            .navigationBarsPadding()
            .padding(bottom = 8.dp),
    ) {
        if (mediaTitle.isNotBlank()) {
            Text(
                text = mediaTitle,
                color = MediaText.copy(alpha = 0.90f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Space.md, vertical = 2.dp),
            )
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = 4.dp),
        ) {
            val compactBar = maxWidth <= 400.dp
            val pillHeight = if (compactBar) 34.dp else 38.dp
            val pillPadH = if (compactBar) 4.dp else 5.dp
            val iconBtnSize = if (compactBar) 30.dp else 34.dp
            val dividerHeight = if (compactBar) 14.dp else 16.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .height(pillHeight)
                        .clip(CircleShape)
                        .background(HudPillFill)
                        .border(0.8.dp, HudPillBorder, CircleShape)
                        .padding(horizontal = if (hasMultipleEpisodes) pillPadH else 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactBar) 1.dp else 2.dp),
                ) {
                    ControlIcon(
                        icon = if (ui.playing) MiuixSymbols.pause else MiuixSymbols.play,
                        label = if (ui.playing) "暂停" else "播放",
                        size = iconBtnSize,
                        onClick = onTogglePlay,
                    )
                    if (hasMultipleEpisodes) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(0.8.dp)
                                .height(dividerHeight)
                                .background(Color.White.copy(alpha = 0.16f)),
                        )
                        ControlIcon(
                            icon = MiuixSymbols.nextEpisode,
                            label = "下一集",
                            enabled = nextEnabled,
                            size = iconBtnSize,
                            onClick = { onStepEpisode(1) },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .height(pillHeight)
                        .clip(CircleShape)
                        .background(HudPillFill)
                        .border(0.8.dp, HudPillBorder, CircleShape)
                        .padding(horizontal = pillPadH),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactBar) 1.dp else 2.dp),
                ) {
                    if (showTrackButtons) {
                        ControlIcon(icon = MiuixSymbols.subtitleCard, label = "字幕", size = iconBtnSize) { onOpenMenu(PlayerMenu.SUBTITLE) }
                        ControlIcon(icon = MiuixSymbols.audioWaveCircle, label = "音轨", size = iconBtnSize) { onOpenMenu(PlayerMenu.AUDIO) }
                    }
                    Row(
                        modifier = Modifier
                            .height(iconBtnSize)
                            .clip(CircleShape)
                            .clickable { onOpenMenu(PlayerMenu.SPEED) }
                            .semantics { contentDescription = "播放倍速 ${speedChipLabel(speed)}" }
                            .padding(horizontal = if (compactBar) 5.dp else 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.speedGauge,
                            contentDescription = null,
                            tint = MediaText,
                            modifier = Modifier.size(if (compactBar) 18.dp else 19.5.dp),
                        )
                        if (speed != 1f) {
                            Text(
                                text = "${formatSpeedValue(speed)}x",
                                color = MediaText,
                                fontSize = if (compactBar) 11.sp else 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (hasMultipleEpisodes) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(0.8.dp)
                                .height(dividerHeight)
                                .background(Color.White.copy(alpha = 0.16f)),
                        )
                        ControlIcon(
                            icon = MiuixSymbols.playlist,
                            label = "选集",
                            size = iconBtnSize,
                            onClick = { onOpenMenu(PlayerMenu.EPISODES) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomPillChip(
    text: String,
    height: androidx.compose.ui.unit.Dp = 36.dp,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.5.sp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(height)
            .clip(CircleShape)
            .background(HudPillFill)
            .border(0.8.dp, HudPillBorder, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = MediaText,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ControlIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(size), minWidth = 0.dp) {
        Icon(icon, label, Modifier.size(if (size <= 30.dp) 18.dp else 19.5.dp), tint = if (enabled) MediaText else MediaText.copy(alpha = 0.38f))
    }
}

internal fun nextQuickFillMode(current: FillMode): FillMode =
    if (current == FillMode.FIT) FillMode.CROP else FillMode.FIT

/** 进度行：单行「当前时间  [进度条]  总时长或剩余时长」；「常显」模式只画进度条。 */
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
    if (barOnly) {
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
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(
            text = formatClock(ui.positionMs),
            color = MediaText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.defaultMinSize(minWidth = 40.dp),
        )
        VideoProgressBar(
            positionMs = ui.positionMs,
            durationMs = ui.durationMs,
            bufferedMs = ui.bufferedMs,
            marks = marks,
            onScrubStart = onScrubStart,
            onScrubEnd = onScrubEnd,
            onSeekTap = onSeekTap,
            onLongPress = onOpenMarks,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = tailText,
            color = MediaTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.defaultMinSize(minWidth = 42.dp),
        )
    }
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
    touchHeight: androidx.compose.ui.unit.Dp = 28.dp,
    trackHeightDp: androidx.compose.ui.unit.Dp = 4.dp,
    restingThumbRadius: androidx.compose.ui.unit.Dp = 5.5.dp,
    draggingThumbRadius: androidx.compose.ui.unit.Dp = 7.dp,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val duration = durationMs.coerceAtLeast(1)
    val played = if (dragging) dragValue else (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val buffered = (bufferedMs.toFloat() / duration).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val thumbRadius = with(density) { (if (dragging) draggingThumbRadius else restingThumbRadius).toPx() }
    val trackHeight = with(density) { trackHeightDp.toPx() }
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
            .height(touchHeight)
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
        Canvas(Modifier.fillMaxWidth().height(touchHeight).align(Alignment.Center)) {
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

/** 手势 HUD：亮度 / 音量 / 进度 / 长按加速（长按倍速使用顶部极简小胶囊，不遮挡画面）。 */
@Composable
fun HudCard(hud: HudState, modifier: Modifier = Modifier) {
    if (hud.kind == "speed") {
        Row(
            modifier = modifier
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.52f))
                .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(MiuixSymbols.playbackSpeed, null, tint = MediaText.copy(alpha = 0.92f), modifier = Modifier.size(14.dp))
            Text(hud.text, color = MediaText.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    if (hud.kind == "volume" || hud.kind == "brightness") {
        val barIcon = if (hud.kind == "brightness") MiuixSymbols.displayBrightness else MiuixSymbols.volumeUp
        Row(
            modifier = modifier
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f))
                .border(0.9.dp, Color.White.copy(alpha = 0.48f), CircleShape)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(barIcon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(hud.value.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
            Text(
                text = hud.text,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
                modifier = Modifier.width(38.dp),
            )
        }
        return
    }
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

/**
 * AI 字幕覆盖层：支持「双语对照（译文在上、原文在下）」与「仅译文」，
 * 复用现有字号、垂直位置与半透明底板偏好。
 */
@Composable
internal fun AiSubtitleOverlay(
    cues: List<RenderedSubtitleCue>,
    fontSizeSetting: Int,
    positionPercent: Int,
    backdrop: Boolean,
    modifier: Modifier = Modifier,
) {
    if (cues.isEmpty()) return
    val primarySp = (fontSizeSetting / 2f).coerceIn(11f, 34f)
    val secondarySp = (primarySp * 0.78f).coerceAtLeast(10.5f)
    val bottomFraction = 0.03f + (positionPercent.coerceIn(0, 100) / 100f) * 0.62f
    val textShadow = if (backdrop) null else Shadow(
        color = Color.Black.copy(alpha = 0.92f),
        offset = Offset(0f, 1.5f),
        blurRadius = 6f,
    )
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val bottomPad = maxHeight * bottomFraction
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = Space.xl, end = Space.xl, bottom = bottomPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            cues.forEach { cue ->
                Column(
                    modifier = if (backdrop) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.64f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    } else {
                        Modifier
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = cue.primaryText,
                        color = Color.White,
                        fontSize = primarySp.sp,
                        lineHeight = (primarySp * 1.28f).sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        style = androidx.compose.ui.text.TextStyle(shadow = textShadow),
                    )
                    if (cue.secondaryText.isNotBlank()) {
                        Text(
                            text = cue.secondaryText,
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = secondarySp.sp,
                            lineHeight = (secondarySp * 1.25f).sp,
                            fontWeight = FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            style = androidx.compose.ui.text.TextStyle(shadow = textShadow),
                        )
                    }
                }
            }
        }
    }
}
