package com.cloud123.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.UpdateRepository
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun UpdateDialog(
    update: UpdateRepository.AppUpdate,
    fastestMirror: String,
    currentMirror: String = "",
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    speedBytesPerSecond: Long = 0L,
    error: String,
    onDismiss: () -> Unit,
    onCancel: () -> Unit = onDismiss,
    onSwitchMirror: () -> Unit = {},
    onDownload: () -> Unit,
) {
    val hasPartialProgress = downloadedBytes > 0L && totalBytes > 0L && downloadedBytes < totalBytes
    val showProgressSection = downloading || hasPartialProgress
    val progress = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val percent = (progress * 100f).roundToInt().coerceIn(0, 100)

    OverlayDialog(
        show = true,
        title = "发现新版本 ${update.versionName}",
        onDismissRequest = { if (!downloading) onDismiss() },
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 顶部固定元信息（版本、大小、镜像）
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (update.sizeBytes > 0) {
                        "当前版本 ${com.cloud123.app.BuildConfig.VERSION_NAME} · APK ${formatUpdateSize(update.sizeBytes)}"
                    } else {
                        "当前版本 ${com.cloud123.app.BuildConfig.VERSION_NAME}"
                    },
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.caption,
                )
                val shownMirror = currentMirror.ifBlank { fastestMirror }
                if (shownMirror.isNotBlank()) {
                    Text(
                        text = if (downloading) "当前镜像：$shownMirror" else "已选择最快镜像：$shownMirror",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.caption,
                    )
                }
            }

            // 中部更新内容：仅此处独立滚动，不再挤占或隐藏下方下载进度条与错误提示
            if (update.changelog.isNotEmpty()) {
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = "更新内容",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(Space.xxs))
                val changelogScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = if (showProgressSection) 180.dp else 240.dp)
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            if (changelogScroll.canScrollForward) {
                                val fadePx = 22.dp.toPx().coerceAtMost(size.height * 0.35f)
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.Black, Color.Transparent),
                                        startY = size.height - fadePx,
                                        endY = size.height,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        }
                        .verticalScroll(changelogScroll),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    update.changelog.forEach { item ->
                        Text(
                            text = "• $item",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = FontSize.sub,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }

            // 底部固定进度区与错误提示：始终停留在按钮上方，无需下滑即可直观看见进度与速率
            if (showProgressSection) {
                Spacer(Modifier.height(Space.sm))
                HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                Spacer(Modifier.height(Space.sm))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val speedPart = if (downloading) formatUpdateSpeed(speedBytesPerSecond) else ""
                    val etaPart = if (downloading) formatUpdateEta(downloadedBytes, totalBytes, speedBytesPerSecond) else ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (downloading) "正在下载" else "已暂停",
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = FontSize.caption,
                                fontWeight = FontWeight.Medium,
                            )
                            if (totalBytes > 0L) {
                                Text(
                                    text = "$percent%",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = FontSize.caption,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (speedPart.isNotBlank()) {
                            Text(
                                text = speedPart,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = FontSize.caption,
                            )
                        }
                    }

                    val progressColors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = MiuixTheme.colorScheme.primary,
                    )
                    if (totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier.fillMaxWidth(),
                            height = 6.dp,
                            colors = progressColors,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            height = 6.dp,
                            colors = progressColors,
                        )
                    }

                    val detail = buildString {
                        if (totalBytes > 0L) {
                            append("${formatUpdateSize(downloadedBytes)} / ${formatUpdateSize(totalBytes)}")
                        } else if (downloadedBytes > 0L) {
                            append("已下载 ${formatUpdateSize(downloadedBytes)}")
                        } else {
                            append("正在连接镜像…")
                        }
                        if (etaPart.isNotBlank()) append(" · $etaPart")
                    }
                    Text(
                        text = detail,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.caption,
                    )
                }
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = error,
                    color = MiuixTheme.colorScheme.error,
                    fontSize = FontSize.caption,
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(top = Space.md),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                if (downloading) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = "取消下载",
                        onClick = onCancel,
                        colors = ButtonDefaults.textButtonColors(),
                        minWidth = 0.dp,
                    )
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = onSwitchMirror,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                        minWidth = 0.dp,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 6.dp),
                            size = 15.dp,
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.onPrimary,
                            ),
                        )
                        Text("换源续传", color = MiuixTheme.colorScheme.onPrimary)
                    }
                } else {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = "稍后再说",
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(),
                        minWidth = 0.dp,
                    )
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = onDownload,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                        minWidth = 0.dp,
                    ) {
                        Text(
                            if (hasPartialProgress) "继续下载" else if (error.isNotBlank()) "重试下载" else "下载并安装",
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

private fun formatUpdateSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index < 0) "$bytes B" else "%.1f %s".format(java.util.Locale.ROOT, value, units[index])
}

internal fun formatUpdateSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return ""
    return "${formatUpdateSize(bytesPerSecond)}/s"
}

internal fun formatUpdateEta(downloaded: Long, total: Long, bytesPerSecond: Long): String {
    if (total <= 0L || downloaded >= total || bytesPerSecond <= 0L) return ""
    val seconds = ((total - downloaded) / bytesPerSecond).coerceAtLeast(1L)
    return when {
        seconds < 60L -> "剩 ${seconds} 秒"
        seconds < 3600L -> "剩 ${seconds / 60L} 分 ${seconds % 60L} 秒"
        else -> "剩 ${seconds / 3600L} 小时 ${(seconds % 3600L) / 60L} 分"
    }
}
