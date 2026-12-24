package com.cloud123.app.ui.files

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.foundation.layout.ColumnScope
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.ui.userMessage
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/**
 * 分享结果面板：单文件一条结果、多文件逐项列出「复用 / 新建」与链接。
 * 复用语义与鸿蒙 CloudRepository.createSharesForFiles 一致：同名且包含同一文件才复用，
 * 否则新建永久分享（4 位随机提取码）；文案格式 🎬：文件名 / 🔗：链接。
 */
@Composable
fun ShareSheet(files: List<PanFile>, onDismiss: () -> Unit) {
    if (files.isEmpty()) return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(if (files.size > 1) "正在分享 0/${files.size}…" else "正在创建或复用分享…") }
    var results by remember { mutableStateOf<List<ShareResultItem>>(emptyList()) }
    var attempt by remember { mutableStateOf(0) }
    val batch = files.size > 1

    LaunchedEffect(files, attempt) {
        loading = true
        error = ""
        results = emptyList()
        progress = if (batch) "正在分享 0/${files.size}…" else "正在创建或复用分享…"
        runCatching {
            AppGraph.shares.createSharesForFiles(
                files = files,
                onProgress = { done, total ->
                    progress = "正在分享 $done/$total…"
                },
                onResult = { item ->
                    results = results + item
                },
            )
        }.onFailure {
            error = it.userMessage("创建分享失败，请稍后重试")
        }
        loading = false
    }

    val copyAll = remember(results, loading) {
        if (loading) "" else results.map { it.copyText }.filter { it.isNotBlank() }.joinToString("\n")
    }

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        ShareSheetContent(
            files = files,
            results = results,
            batch = batch,
            loading = loading,
            error = error,
            progress = progress,
            onDismiss = onDismiss,
            onRetry = { attempt += 1 },
            copyAll = copyAll,
            onCopy = {
                if (copyAll.isNotBlank()) {
                    clipboard.setText(AnnotatedString(copyAll))
                    Toast.makeText(
                        context,
                        if (batch) "已复制 ${results.size} 条分享文案" else "已复制分享文案",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }
}

@Composable
internal fun ColumnScope.ShareSheetContent(
    files: List<PanFile>,
    results: List<ShareResultItem>,
    batch: Boolean,
    loading: Boolean,
    error: String,
    progress: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    copyAll: String,
    onCopy: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (batch) "分享（${files.size} 项）" else "分享",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            text = "关闭",
            onClick = onDismiss,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
    }
    Spacer(Modifier.height(Space.xs))

    if (loading && results.isEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Space.xl),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                size = 22.dp,
            )
            Spacer(Modifier.width(Space.sm))
            Text(progress, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        return
    }

    if (results.isEmpty()) {
        Text(error.ifBlank { "未生成链接，请重试" }, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
        Spacer(Modifier.height(Space.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("关闭", color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body)
            }
            Button(
                onClick = onRetry,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("重试", color = MiuixTheme.colorScheme.onPrimary, fontSize = FontSize.body)
            }
        }
        return
    }

    if (!batch && results.size == 1) {
        val item = results.first()
        Text(
            text = if (item.reused) "已复用同名分享" else "分享已创建（永久有效）",
            fontSize = FontSize.sub,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(Space.sm))
        SelectionContainer {
            Text(
                text = item.url,
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(Radius.sm))
                    .padding(Space.md),
            )
        }
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "链接已包含 4 位提取码，复制文案可直接发送；长按链接可手动复制。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    } else {
        Text(
            text = if (loading) "已处理 ${results.size} 项…" else "已生成 ${results.size}/${files.size} 条分享链接，均含提取码",
            fontSize = FontSize.sub,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(Space.xs))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
            items(results, key = { "${it.name}|${it.url}" }) { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.name,
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(
                                    if (item.reused) MiuixTheme.colorScheme.secondaryContainer else MiuixTheme.colorScheme.tertiaryContainer,
                                )
                                .padding(horizontal = Space.xs, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (item.reused) "复用" else "新建",
                                fontSize = 10.sp,
                                color = if (item.reused) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    if (AppGraph.provider.current == com.cloud123.app.core.CloudProvider.CLOUD123) {
                        files.firstOrNull { it.id == item.fileId && com.cloud123.app.ui.zy.canSubmit(it) }?.let { folder ->
                            androidx.compose.foundation.layout.Row {
                                com.cloud123.app.ui.zy.SubmitEntry(folder.id, item.url, folder)
                                com.cloud123.app.ui.community.CommunitySubmitEntry(folder.id, item.url, folder)
                            }
                        }
                    }
                    SelectionContainer {
                        Text(
                            text = item.url,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine, thickness = Control.hairline)
            }
        }
    }

    if (loading) {
        Spacer(Modifier.height(Space.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.5.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                size = 14.dp,
            )
            Spacer(Modifier.width(Space.xs))
            Text(progress, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }

    if (error.isNotEmpty() && results.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
    }

    Spacer(Modifier.height(Space.md))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Button(
            onClick = onDismiss,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text("关闭", color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body)
        }
        Button(
            enabled = !loading && copyAll.isNotBlank(),
            onClick = onCopy,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.xs),
        ) {
            Text(
                when {
                    loading -> "生成中…"
                    batch -> "复制 ${results.size} 条文案"
                    else -> "复制分享文案"
                },
                fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onPrimary)
        }
    }
    Spacer(Modifier.height(Space.xs))
    Text(
        text = "${AppGraph.provider.current.displayName} · 分享",
        fontSize = 11.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    )
}
