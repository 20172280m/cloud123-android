package com.cloud123.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloud123.app.data.UpdateRepository
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun UpdateDialog(
    update: UpdateRepository.AppUpdate,
    fastestMirror: String,
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    error: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
) {
    val progress = if (totalBytes > 0) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    OverlayDialog(
        show = true,
        title = "发现新版本 ${update.versionName}",
        onDismissRequest = { if (!downloading) onDismiss() },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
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
                if (fastestMirror.isNotBlank()) {
                    Text(
                        text = "已选择最快镜像：$fastestMirror",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.caption,
                    )
                }
                if (update.changelog.isNotEmpty()) {
                    Text("更新内容", color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        update.changelog.forEach { item ->
                            Text(
                                text = "• $item",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = FontSize.body,
                            )
                        }
                    }
                }
                if (error.isNotBlank()) {
                    Text(error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
                }
                if (downloading) {
                    Text(
                        text = if (totalBytes > 0) {
                            "正在下载… ${formatUpdateSize(downloadedBytes)} / ${formatUpdateSize(totalBytes)}"
                        } else "正在下载…",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.caption,
                    )
                    top.yukonga.miuix.kmp.basic.LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth(),
                        height = 4.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = Space.md),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    modifier = Modifier.weight(1f),
                    text = if (downloading) "下载中" else "稍后再说",
                    onClick = onDismiss,
                    enabled = !downloading,
                    colors = ButtonDefaults.textButtonColors(),
                    minWidth = 0.dp,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = onDownload,
                    enabled = !downloading,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                    minWidth = 0.dp,
                ) {
                    if (downloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 6.dp),
                            size = 16.dp,
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                    Text(if (error.isNotBlank()) "重试下载" else "下载并安装", color = MiuixTheme.colorScheme.onPrimary)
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
