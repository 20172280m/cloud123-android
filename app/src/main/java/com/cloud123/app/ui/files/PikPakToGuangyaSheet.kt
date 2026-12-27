package com.cloud123.app.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.PikPakToGuangyaDuplicatePolicy
import com.cloud123.app.data.PikPakToGuangyaItemResult
import com.cloud123.app.data.PikPakToGuangyaOptions
import com.cloud123.app.data.PikPakToGuangyaOutcome
import com.cloud123.app.data.PikPakToGuangyaProgress
import com.cloud123.app.data.PikPakToGuangyaResult
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PikPakToGuangyaSheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val guangyaLoggedIn = authGuangya is AuthState.LoggedIn
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var targetFolderId by remember { mutableStateOf("0") }
    var targetFolderName by remember { mutableStateOf("光鸭根目录") }
    var pickingTargetFolder by remember { mutableStateOf(false) }

    var includeCidProbe by remember { mutableStateOf(true) }
    var duplicatePolicy by remember { mutableStateOf(PikPakToGuangyaDuplicatePolicy.SKIP) }

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<PikPakToGuangyaProgress?>(null) }
    var result by remember { mutableStateOf<PikPakToGuangyaResult?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun launchTransfer(requiresGuangyaTarget: Boolean) {
        if (busy) return
        if (requiresGuangyaTarget && !guangyaLoggedIn) {
            error = "请先登录光鸭云盘账号，或先使用「仅导出秒传 JSON」"
            return
        }
        error = ""
        result = null
        progress = PikPakToGuangyaProgress("正在展开 PikPak 目录", 0, files.size.coerceAtLeast(1))
        busy = true
        val job = scope.launch {
            try {
                val plan = AppGraph.pikpakToGuangya.planSelection(files)
                if (plan.entries.isEmpty()) {
                    error = if (plan.skippedInvalid > 0) "所选内容名称或路径不合规，未发现可转传文件" else "所选目录中没有可转传的文件"
                    return@launch
                }
                val finalResult = AppGraph.pikpakToGuangya.executePlan(
                    plan = plan,
                    targetParentId = targetFolderId,
                    options = PikPakToGuangyaOptions(
                        includeCidProbe = includeCidProbe,
                        duplicatePolicy = duplicatePolicy,
                    ),
                    requiresGuangyaTarget = requiresGuangyaTarget,
                    onProgress = { progress = it },
                )
                result = finalResult
                if (finalResult.abortedReason.isNotBlank()) {
                    error = finalResult.abortedReason
                } else if (requiresGuangyaTarget) {
                    val hit = finalResult.fastHitCount
                    val miss = finalResult.missCount
                    onToast(
                        when {
                            hit > 0 -> "光鸭秒传命中 $hit 项" + if (miss > 0) "，未命中 $miss 项" else ""
                            finalResult.missingGcidCount > 0 -> "有 ${finalResult.missingGcidCount} 项缺少 GCID"
                            miss > 0 -> "光鸭未命中 $miss 项"
                            else -> "处理完成"
                        },
                    )
                } else if (finalResult.resolvedEntries.isNotEmpty()) {
                    onToast("已解析 ${finalResult.resolvedEntries.size} 个光鸭秒传条目")
                }
            } catch (_: CancellationException) {
                error = "已停止处理"
            } catch (failure: Exception) {
                error = failure.message?.takeIf { it.isNotBlank() } ?: "PikPak 秒传到光鸭失败，请重试"
            } finally {
                busy = false
                activeJob = null
            }
        }
        activeJob = job
    }

    AppSheet(
        onDismiss = { if (!busy) onDismiss() },
        allowDismiss = !busy,
        scrollable = true,
    ) {
        PikPakToGuangyaSheetContent(
            files = files,
            guangyaLoggedIn = guangyaLoggedIn,
            targetFolderName = targetFolderName,
            includeCidProbe = includeCidProbe,
            duplicatePolicy = duplicatePolicy,
            busy = busy,
            error = error,
            progress = progress,
            result = result,
            onPickTargetFolder = { if (!busy) pickingTargetFolder = true },
            onToggleCidProbe = { if (!busy) includeCidProbe = it },
            onSelectDuplicatePolicy = { if (!busy) duplicatePolicy = it },
            onGoLoginGuangya = {
                scope.launch {
                    AppGraph.switchProvider(CloudProvider.GUANGYA)
                    onDismiss()
                    onToast("已切换至光鸭云盘登录，完成后可随时从顶栏切回 PikPak")
                }
            },
            onStartTransfer = { launchTransfer(requiresGuangyaTarget = true) },
            onExportJsonOnly = { launchTransfer(requiresGuangyaTarget = false) },
            onStop = { activeJob?.cancel() },
            onReset = {
                if (!busy) {
                    result = null
                    progress = null
                    error = ""
                }
            },
            onCopyJson = { jsonText ->
                clipboard.setText(AnnotatedString(jsonText))
                onToast("已复制光鸭秒传 JSON")
            },
            onDismiss = onDismiss,
        )
    }

    if (pickingTargetFolder) {
        FullScreenLayer(onClose = { pickingTargetFolder = false }) {
            OrganizeFolderPicker(
                title = "选择光鸭云盘目标目录",
                selectedId = targetFolderId,
                provider = CloudProvider.GUANGYA,
                onClose = { pickingTargetFolder = false },
                onPick = { folderId, folderName ->
                    targetFolderId = folderId
                    targetFolderName = if (folderId == "0") "光鸭根目录" else folderName
                    pickingTargetFolder = false
                },
            )
        }
    }
}

@Composable
internal fun ColumnScope.PikPakToGuangyaSheetContent(
    files: List<PanFile>,
    guangyaLoggedIn: Boolean,
    targetFolderName: String,
    includeCidProbe: Boolean,
    duplicatePolicy: PikPakToGuangyaDuplicatePolicy,
    busy: Boolean,
    error: String,
    progress: PikPakToGuangyaProgress?,
    result: PikPakToGuangyaResult?,
    onPickTargetFolder: () -> Unit,
    onToggleCidProbe: (Boolean) -> Unit,
    onSelectDuplicatePolicy: (PikPakToGuangyaDuplicatePolicy) -> Unit,
    onGoLoginGuangya: () -> Unit,
    onStartTransfer: () -> Unit,
    onExportJsonOnly: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onCopyJson: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val switchColors = SwitchDefaults.switchColors(
        checkedThumbColor = colors.onPrimary,
        checkedTrackColor = colors.primary,
        uncheckedThumbColor = colors.surface,
        uncheckedTrackColor = colors.secondaryContainer,
    )
    Text(
        "PikPak 秒传到光鸭云盘",
        fontSize = FontSize.title,
        fontWeight = FontWeight.Bold,
        color = colors.onSurface,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        when (files.size) {
            0 -> "未选择项目"
            1 -> "已选：${files.first().name}" + if (files.first().isFolder) "（将自动展开目录）" else " · ${formatSize(files.first().size)}"
            else -> "已选 ${files.size} 项（自动展开所选文件夹）"
        },
        fontSize = FontSize.caption,
        color = colors.onSurfaceVariantActions,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(Space.sm))

    // 光鸭账号与目标目录卡片
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = if (guangyaLoggedIn) colors.secondaryContainer else colors.surfaceContainer,
        ),
        cornerRadius = Radius.md,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(Space.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    MiuixSymbols.cloudFill,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (guangyaLoggedIn) colors.primary else colors.error,
                )
                Spacer(Modifier.width(Space.xs))
                Column {
                    Text(
                        if (guangyaLoggedIn) "光鸭云盘已登录" else "尚未登录光鸭云盘",
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        if (guangyaLoggedIn) "目标目录：$targetFolderName" else "登录光鸭后可直接发起 GCID(+CID) 秒传",
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (guangyaLoggedIn) {
                TextButton(
                    text = "选择目录",
                    onClick = onPickTargetFolder,
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.tertiaryContainer,
                        textColor = colors.onTertiaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
            } else {
                TextButton(
                    text = "去登录光鸭",
                    onClick = onGoLoginGuangya,
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.tertiaryContainer,
                        textColor = colors.onTertiaryContainer,
                    ),
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }

    Spacer(Modifier.height(Space.sm))

    if (result == null && !busy) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
            cornerRadius = Radius.md,
        ) {
            Column(Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = "采样 60KB 计算 CID（推荐）",
                    summary = "PikPak 自带 GCID；额外通过 Range 只读头/中/尾各 20KB 算出 CID，不下载整文件即可提升命中率",
                    checked = includeCidProbe,
                    onCheckedChange = onToggleCidProbe,
                    titleColor = BasicComponentDefaults.titleColor(colors.onSurface),
                    switchColors = switchColors,
                )
                HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = Space.xs)) {
                        Text("重名文件处理", fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = colors.onSurface)
                        Text(
                            if (duplicatePolicy == PikPakToGuangyaDuplicatePolicy.SKIP) "光鸭同目录已有同名文件时跳过"
                            else "交由光鸭自动改名保留两者",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        PikPakToGuangyaDuplicatePolicy.entries.forEach { policy ->
                            val selected = duplicatePolicy == policy
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.xs))
                                    .background(if (selected) colors.tertiaryContainer else colors.surface)
                                    .clickable { onSelectDuplicatePolicy(policy) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    policy.label,
                                    fontSize = FontSize.caption,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.onTertiaryContainer else colors.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
    }

    if (busy && progress != null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
            cornerRadius = Radius.md,
        ) {
            Column(Modifier.fillMaxWidth().padding(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(progress.phase, fontSize = FontSize.body, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    Text("${progress.processed} / ${progress.total}", fontSize = FontSize.caption, color = colors.onSurfaceVariantActions)
                }
                if (progress.currentPath.isNotBlank()) {
                    Text(
                        progress.currentPath,
                        fontSize = FontSize.caption,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val fraction = if (progress.total > 0) {
                    (progress.processed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
    }

    if (error.isNotBlank()) {
        Text(
            error,
            fontSize = FontSize.caption,
            color = colors.error,
            modifier = Modifier.padding(bottom = Space.xs),
        )
    }

    if (result != null) {
        PikPakToGuangyaSummaryStrip(result)
        Spacer(Modifier.height(Space.sm))
        val previewLimit = 80
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            result.items.take(previewLimit).forEach { item ->
                PikPakToGuangyaResultRow(item)
            }
            if (result.items.size > previewLimit) {
                Text(
                    "已展示前 $previewLimit 项，共 ${result.items.size} 项",
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
        if (result.resolvedEntries.isNotEmpty()) {
            val jsonText = remember(result.resolvedEntries) {
                AppGraph.pikpakToGuangya.buildExportJson(result.resolvedEntries)
            }
            Spacer(Modifier.height(Space.sm))
            TextButton(
                text = "复制光鸭秒传 JSON",
                onClick = { onCopyJson(jsonText) },
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                colors = ButtonDefaults.textButtonColors(
                    color = colors.secondaryContainer,
                    textColor = colors.onSurface,
                ),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                minWidth = 0.dp,
            )
        }
        Spacer(Modifier.height(Space.sm))
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        if (busy) {
            Button(
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = colors.error),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("停止任务", fontSize = FontSize.body, color = colors.onError, fontWeight = FontWeight.Medium)
            }
        } else if (result != null) {
            TextButton(
                text = "重新配置",
                onClick = onReset,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.textButtonColors(
                    color = colors.secondaryContainer,
                    textColor = colors.onSurface,
                ),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                minWidth = 0.dp,
            )
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("完成", fontSize = FontSize.body, color = colors.onPrimary, fontWeight = FontWeight.Medium)
            }
        } else {
            TextButton(
                text = "仅导出秒传 JSON",
                onClick = onExportJsonOnly,
                enabled = files.isNotEmpty(),
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.textButtonColors(
                    color = colors.secondaryContainer,
                    textColor = colors.onSurface,
                ),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                minWidth = 0.dp,
            )
            Button(
                onClick = onStartTransfer,
                enabled = guangyaLoggedIn && files.isNotEmpty(),
                modifier = Modifier.weight(1.3f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("开始秒传到光鸭", fontSize = FontSize.body, color = colors.onPrimary, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (!busy && result == null) {
        TextButton(
            text = "取消",
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = colors.onSurfaceVariantSummary,
            ),
            insideMargin = PaddingValues(vertical = Space.xs),
            minWidth = 0.dp,
        )
    }
}

@Composable
private fun PikPakToGuangyaSummaryStrip(result: PikPakToGuangyaResult) {
    val colors = MiuixTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        PikPakTransferBadge("共 ${result.total} 项", colors.secondaryContainer, colors.onSurface)
        if (result.fastHitCount > 0) {
            PikPakTransferBadge("秒传命中 ${result.fastHitCount}", colors.tertiaryContainer, colors.onTertiaryContainer)
        }
        if (result.readyExportCount > 0) {
            PikPakTransferBadge("已解析 ${result.readyExportCount}", colors.tertiaryContainer, colors.onTertiaryContainer)
        }
        if (result.missCount > 0) {
            PikPakTransferBadge("未命中 ${result.missCount}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        if (result.skippedDuplicateCount > 0) {
            PikPakTransferBadge("重名跳过 ${result.skippedDuplicateCount}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        if (result.missingGcidCount > 0) {
            PikPakTransferBadge("缺少 GCID ${result.missingGcidCount}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        val issueCount = result.unknownCount + result.failedCount
        if (issueCount > 0) {
            PikPakTransferBadge("失败/待核对 $issueCount", colors.error.copy(alpha = 0.14f), colors.error)
        }
    }
}

@Composable
private fun PikPakTransferBadge(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.xs))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = FontSize.caption, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}

@Composable
private fun PikPakToGuangyaResultRow(item: PikPakToGuangyaItemResult) {
    val colors = MiuixTheme.colorScheme
    val (badgeBg, badgeFg) = when (item.outcome) {
        PikPakToGuangyaOutcome.FAST_HIT, PikPakToGuangyaOutcome.READY_EXPORT ->
            colors.tertiaryContainer to colors.onTertiaryContainer
        PikPakToGuangyaOutcome.FAILED, PikPakToGuangyaOutcome.UNKNOWN ->
            colors.error.copy(alpha = 0.14f) to colors.error
        else -> colors.secondaryContainer to colors.onSurfaceVariantSummary
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        cornerRadius = Radius.sm,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.path,
                    fontSize = FontSize.body,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = Space.xs),
                )
                PikPakTransferBadge(item.outcome.label, badgeBg, badgeFg)
            }
            Spacer(Modifier.height(2.dp))
            val channel = when {
                item.gcid.isNotBlank() && item.cid.isNotBlank() -> "GCID+CID"
                item.gcid.isNotBlank() -> "GCID"
                else -> ""
            }
            val meta = buildString {
                append(formatSize(item.size))
                if (channel.isNotBlank()) append(" · $channel")
                if (item.message.isNotBlank()) append(" · ${item.message}")
            }
            Text(
                meta,
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
