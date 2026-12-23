package com.cloud123.app.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.pan115.Ed2kGenerator
import com.cloud123.app.data.pan115.Ed2kResult
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 115 网盘在线流式 ED2K 生成弹层：
 * - 先确认总大小与流量消耗，避免误点直接读取超大视频。
 * - 计算过程中显示当前文件、字节进度、实时速率，并支持随时取消。
 * - 生成后支持单条/批量复制以及一键发送到 115「老乡」。
 */
@Composable
fun Ed2kSheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
    onSendToPan115Chat: ((String) -> Unit)? = null,
) {
    val targetFiles = remember(files) { files.filter { !it.isFolder } }
    val totalSize = remember(targetFiles) { targetFiles.sumOf { it.size.coerceAtLeast(0L) } }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var running by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var currentFileName by remember { mutableStateOf("") }
    var currentBytes by remember { mutableLongStateOf(0L) }
    var currentTotal by remember { mutableLongStateOf(0L) }
    var currentSpeed by remember { mutableLongStateOf(0L) }
    var results by remember { mutableStateOf<List<Ed2kResult>>(emptyList()) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { activeJob?.cancel() }
    }

    fun startCalculation() {
        if (running || targetFiles.isEmpty()) return
        started = true
        running = true
        cancelled = false
        results = emptyList()
        currentIndex = 0
        currentBytes = 0L
        currentTotal = 0L
        currentSpeed = 0L
        activeJob = scope.launch {
            val collected = mutableListOf<Ed2kResult>()
            try {
                targetFiles.forEachIndexed { idx, file ->
                    currentIndex = idx + 1
                    currentFileName = file.name
                    currentBytes = 0L
                    currentTotal = file.size
                    currentSpeed = 0L
                    val result = Ed2kGenerator.generate(
                        file = file,
                        filesBackend = AppGraph.pan115Files,
                        http = AppGraph.pan115Http,
                        onProgress = { p ->
                            currentBytes = p.bytesRead
                            currentTotal = p.totalBytes
                            currentSpeed = p.bytesPerSecond
                        },
                    )
                    collected += result
                    results = collected.toList()
                }
            } catch (_: CancellationException) {
                cancelled = true
            } finally {
                running = false
                activeJob = null
            }
        }
    }

    val successLinks = remember(results) { results.filter { it.succeeded }.map { it.link } }
    val allLinksText = remember(successLinks) { successLinks.joinToString("\n") }

    AppSheet(
        onDismiss = {
            activeJob?.cancel()
            onDismiss()
        },
        scrollable = true,
    ) {
        Text(
            text = if (targetFiles.size > 1) "生成 ED2K（${targetFiles.size} 个文件）" else "生成 ED2K",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.xs))

        if (targetFiles.isEmpty()) {
            Text(
                text = "所选项目中没有可计算的文件（仅支持文件，不支持文件夹）。",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
            ) { Text("关闭", color = MiuixTheme.colorScheme.onSecondaryContainer) }
            return@AppSheet
        }

        if (!started) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
                cornerRadius = 14.dp,
            ) {
                Column(Modifier.padding(Space.md)) {
                    Text(
                        text = if (targetFiles.size == 1) targetFiles.first().name else "共 ${targetFiles.size} 个 115 文件",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Space.xxs))
                    Text(
                        text = "预计读取流量：${formatSize(totalSize)}",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = "115 官方接口不直接提供 ED2K 哈希，将通过直链在线流式分块（9,728,000B）计算标准 MD4，不占手机存储空间；大文件耗时较长，可随时取消。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        textColor = MiuixTheme.colorScheme.onSecondaryContainer,
                    ),
                )
                Button(
                    onClick = ::startCalculation,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("开始计算", color = MiuixTheme.colorScheme.onPrimary) }
            }
            return@AppSheet
        }

        if (running) {
            val fraction = if (currentTotal > 0L) (currentBytes.toFloat() / currentTotal.toFloat()).coerceIn(0f, 1f) else null
            Text(
                text = "正在计算 ($currentIndex/${targetFiles.size})：$currentFileName",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.xs))
            if (fraction != null) {
                LinearProgressIndicator(progress = fraction, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(Space.xxs))
            Text(
                text = "${formatSize(currentBytes)} / ${if (currentTotal > 0L) formatSize(currentTotal) else "未知"}" +
                    if (currentSpeed > 0L) "  ·  ${formatSize(currentSpeed)}/s" else "",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            Button(
                onClick = { activeJob?.cancel() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
            ) { Text("取消计算", color = MiuixTheme.colorScheme.onSecondaryContainer) }
        } else if (cancelled) {
            Text(
                text = "已取消计算（已完成 ${successLinks.size}/${targetFiles.size} 项）。",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        } else {
            Text(
                text = "完成：成功 ${successLinks.size} 项，失败 ${results.size - successLinks.size} 项",
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }

        if (results.isNotEmpty()) {
            Spacer(Modifier.height(Space.sm))
            results.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                    Spacer(Modifier.height(Space.xs))
                }
                Column(Modifier.fillMaxWidth().padding(vertical = Space.xxs)) {
                    Text(
                        text = item.file.name,
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.succeeded) {
                        Spacer(Modifier.height(2.dp))
                        SelectionContainer {
                            Text(
                                text = item.link,
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                text = "复制",
                                onClick = {
                                    clipboard.setText(AnnotatedString(item.link))
                                    onToast("已复制 ED2K 链接")
                                },
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                minWidth = 0.dp,
                            )
                        }
                    } else {
                        Text(
                            text = item.error,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        if (!running && successLinks.isNotEmpty()) {
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(allLinksText))
                        onToast("已复制 ${successLinks.size} 条 ED2K 链接")
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text(if (successLinks.size > 1) "复制全部" else "复制链接", color = MiuixTheme.colorScheme.onPrimary) }
                if (onSendToPan115Chat != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onSendToPan115Chat(allLinksText)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                    ) { Text("发到老乡", color = MiuixTheme.colorScheme.onSecondaryContainer) }
                }
            }
        }
        if (!running) {
            Spacer(Modifier.height(Space.xs))
            TextButton(
                text = if (cancelled) "重新计算" else "完成",
                onClick = if (cancelled) ::startCalculation else onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(
                    color = androidx.compose.ui.graphics.Color.Transparent,
                    textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                ),
            )
        }
    }
}
