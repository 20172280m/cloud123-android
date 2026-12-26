package com.cloud123.app.ui.files

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.foundation.layout.ColumnScope
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.FastlinkResultItem
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.displayMessage
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.TextButton

private const val MAX_VISIBLE_FASTLINK_RESULTS = 100
private const val FASTLINK_RESULT_PUBLISH_BATCH = 50

internal val FastlinkResultItem.copyable: Boolean
    get() = error.isBlank() && link.isNotBlank() && copyText.isNotBlank()

/**
 * 秒传结果弹层：与鸿蒙 `FastlinkResultSheet` 同款。
 * 单条展示二级口令 + 复制；批量逐条展示 + 复制全部文案。
 */
@Composable
fun FastlinkSheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    var transferTo123Mode by remember(files) { mutableStateOf(false) }
    var transferToGuangyaMode by remember(files) { mutableStateOf(false) }
    if (activeProvider == CloudProvider.GUANGYA && transferTo123Mode) {
        GuangyaTo123Sheet(
            files = files,
            onDismiss = onDismiss,
            onToast = onToast,
        )
        return
    }
    if (activeProvider == CloudProvider.PIKPAK && transferToGuangyaMode) {
        PikPakToGuangyaSheet(
            files = files,
            onDismiss = onDismiss,
            onToast = onToast,
        )
        return
    }
    val clipboard = LocalClipboardManager.current
    var results by remember { mutableStateOf<List<FastlinkResultItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var progress by remember { mutableStateOf("正在生成秒传链接…") }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val batch = files.size > 1

    LaunchedEffect(attempt, files) {
        loading = true
        error = ""
        results = emptyList()
        progress = if (batch) "正在生成秒传 0/${files.size}…" else "正在生成秒传链接…"
        val collected = mutableListOf<FastlinkResultItem>()
        var published = 0
        runCatching {
            AppGraph.fastlink.generate(
                targets = files,
                onProgress = { done, total, _ ->
                    progress = if (total > 1) "正在生成秒传 $done/$total…" else "正在生成秒传链接…"
                    val snapshot = synchronized(collected) {
                        if (done == total || done - published >= FASTLINK_RESULT_PUBLISH_BATCH) {
                            published = done
                            collected.toList()
                        } else null
                    }
                    if (snapshot != null) results = snapshot
                },
                onResult = { item -> synchronized(collected) { collected += item } },
            )
        }.onSuccess { all ->
            results = all
            loading = false
        }.onFailure {
            error = it.userMessage("生成失败，请稍后重试")
            loading = false
        }
    }

    fun copy(text: String, success: String) {
        if (text.isBlank()) return
        clipboard.setText(AnnotatedString(text))
        onToast(success)
    }

    val successes = remember(results) { results.filter { it.copyable } }
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        FastlinkSheetContent(
            files = files,
            results = results,
            batch = batch,
            loading = loading,
            error = error,
            progress = progress,
            onDismiss = onDismiss,
            onRetry = { attempt += 1 },
            successes = successes,
            copy = ::copy,
            onTransferTo123 = if (activeProvider == CloudProvider.GUANGYA) ({ transferTo123Mode = true }) else null,
            onTransferToGuangya = if (activeProvider == CloudProvider.PIKPAK) ({ transferToGuangyaMode = true }) else null,
        )
    }
}

@Composable
private fun SheetButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(Control.buttonHeight),
        colors = ButtonDefaults.buttonColors(color = if (primary) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondaryContainer),
        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.xs),
    ) {
        Text(text, fontSize = FontSize.callout, fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal)
    }
}

@Composable
internal fun ColumnScope.FastlinkSheetContent(
    files: List<PanFile>,
    results: List<FastlinkResultItem>,
    batch: Boolean,
    loading: Boolean,
    error: String,
    progress: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    successes: List<FastlinkResultItem>,
    copy: (String, String) -> Unit,
    onTransferTo123: (() -> Unit)? = null,
    onTransferToGuangya: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (batch) "秒传（${files.size} 项）" else "秒传",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(MiuixSymbols.close1, "关闭", Modifier.size(23.dp))
        }
    }
    if (onTransferToGuangya != null) {
        Spacer(Modifier.height(Space.xs))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
            cornerRadius = Radius.md,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f).padding(end = Space.xs)) {
                    Text(
                        "秒传到光鸭云盘",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        "复用 GCID 并可选 60KB 采样 CID 写入光鸭",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                TextButton(
                    text = "直接秒传",
                    onClick = onTransferToGuangya,
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.tertiaryContainer,
                        textColor = MiuixTheme.colorScheme.onTertiaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
    if (onTransferTo123 != null) {
        Spacer(Modifier.height(Space.xs))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
            cornerRadius = Radius.md,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f).padding(end = Space.xs)) {
                    Text(
                        "秒传到 123 云盘",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        "自动读取 MD5 或流式计算后写入 123",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                TextButton(
                    text = "直接秒传",
                    onClick = onTransferTo123,
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.tertiaryContainer,
                        textColor = MiuixTheme.colorScheme.onTertiaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
    Spacer(Modifier.height(Space.sm))

    when {
        loading && results.isEmpty() -> {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(Control.iconLg),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = Control.iconLg,
                )
                Text(progress, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }

        results.isEmpty() -> {
            Text(error.ifEmpty { "未生成口令，请重试" }, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                SheetButton("关闭", primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                SheetButton(
                    "重试",
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = onRetry,
                )
            }
        }

        !batch -> {
            val item = results.first()
            val failed = !item.copyable
            Text(
                when {
                    failed -> "秒传生成失败"
                    onTransferTo123 != null -> "光鸭秒传清单已生成"
                    else -> "二级秒传链接已生成"
                },
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = if (failed) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                item.name,
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.xs))
            if (failed) {
                Text(item.error.displayMessage("生成失败，请稍后重试"), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
            } else {
                SelectionContainer {
                    Text(
                        item.link,
                        fontSize = FontSize.sub,
                        lineHeight = 21.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.sm))
                            .background(MiuixTheme.colorScheme.background)
                            .padding(Space.md),
                    )
                }
                Spacer(Modifier.height(Space.xs))
                Text(
                    if (onTransferTo123 != null) "长按可复制 JSON；可在「光鸭分享与秒传」中直接粘贴导入。"
                    else "长按口令可复制；口令可直接粘贴导入。",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (loading) {
                Spacer(Modifier.height(Space.sm))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Control.iconSm),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                        size = Control.iconSm,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(progress, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                SheetButton("关闭", primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                if (failed) {
                    SheetButton(
                        "重试",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = onRetry,
                    )
                } else {
                    SheetButton(
                        if (onTransferTo123 != null) "复制秒传 JSON" else "复制秒传口令",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = { copy(item.copyText, if (onTransferTo123 != null) "已复制光鸭秒传 JSON" else "已复制秒传口令") },
                    )
                }
            }
        }

        else -> {
            Text(
                buildString {
                    append("已生成 ${successes.size}/${files.size} 条口令")
                    val failures = results.size - successes.size
                    if (failures > 0) append("，$failures 项失败")
                },
                fontSize = FontSize.sub,
                fontWeight = FontWeight.Medium,
                color = if (!loading && successes.isEmpty()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
            )
            if (error.isNotBlank()) Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
            Spacer(Modifier.height(Space.xs))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (results.size > MAX_VISIBLE_FASTLINK_RESULTS) {
                    Text(
                        "仅显示前 $MAX_VISIBLE_FASTLINK_RESULTS 项；底部复制按钮包含全部成功口令。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                results.take(MAX_VISIBLE_FASTLINK_RESULTS).forEach { item ->
                    Column(Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Text(
                                item.name,
                                fontSize = FontSize.sub,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (!item.copyable) "失败" else "已生成",
                                fontSize = 11.sp,
                                color = if (!item.copyable) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(
                                        if (!item.copyable) MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                                        else MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        if (!item.copyable) {
                            Text(item.error.displayMessage("生成失败，请稍后重试"), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        } else {
                            SelectionContainer {
                                Text(item.link, fontSize = FontSize.caption, lineHeight = 19.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
            if (loading) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Control.iconSm),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                        size = Control.iconSm,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(progress, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                SheetButton("关闭", primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                val retry = !loading && successes.isEmpty()
                SheetButton(
                    when {
                        loading -> "生成中…"
                        retry -> "重试"
                        else -> "复制 ${successes.size} 条口令"
                    },
                    primary = true,
                    enabled = !loading,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (retry) onRetry()
                        else copy(successes.joinToString("\n") { it.copyText }, "已复制 ${successes.size} 条秒传口令")
                    },
                )
            }
        }
    }
    Spacer(Modifier.height(Space.md))
}
