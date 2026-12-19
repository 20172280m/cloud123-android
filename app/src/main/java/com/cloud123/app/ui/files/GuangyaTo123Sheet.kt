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
import com.cloud123.app.data.GuangyaTo123DuplicatePolicy
import com.cloud123.app.data.GuangyaTo123ItemResult
import com.cloud123.app.data.GuangyaTo123Options
import com.cloud123.app.data.GuangyaTo123Outcome
import com.cloud123.app.data.GuangyaTo123Progress
import com.cloud123.app.data.GuangyaTo123Result
import com.cloud123.app.data.GuangyaTo123Transfer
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
internal fun GuangyaTo123Sheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val cloud123LoggedIn = auth123 is AuthState.LoggedIn
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var targetFolderId by remember { mutableStateOf("0") }
    var targetFolderName by remember { mutableStateOf("123 根目录") }
    var pickingTargetFolder by remember { mutableStateOf(false) }

    var allowStreamHash by remember { mutableStateOf(true) }
    var uploadOnMiss by remember { mutableStateOf(false) }
    var duplicatePolicy by remember { mutableStateOf(GuangyaTo123DuplicatePolicy.SKIP) }

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<GuangyaTo123Progress?>(null) }
    var result by remember { mutableStateOf<GuangyaTo123Result?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun launchTransfer(requires123Target: Boolean) {
        if (busy) return
        if (requires123Target && !cloud123LoggedIn) {
            error = "请先登录 123 云盘账号，或先使用「导出 123 口令」解析校验值"
            return
        }
        error = ""
        result = null
        progress = GuangyaTo123Progress("正在展开光鸭目录", 0, files.size.coerceAtLeast(1))
        busy = true
        val job = scope.launch {
            try {
                val plan = AppGraph.guangyaTo123.planSelection(files)
                if (plan.entries.isEmpty()) {
                    error = if (plan.skippedInvalid > 0) "所选内容名称或路径不合规，未发现可转传文件" else "所选目录中没有可转传的文件"
                    return@launch
                }
                val finalResult = AppGraph.guangyaTo123.executePlan(
                    plan = plan,
                    targetParentId = targetFolderId,
                    options = GuangyaTo123Options(
                        allowStreamHash = allowStreamHash,
                        uploadOnMiss = uploadOnMiss && requires123Target,
                        duplicatePolicy = duplicatePolicy,
                    ),
                    requires123Target = requires123Target,
                    onProgress = { progress = it },
                )
                result = finalResult
                if (finalResult.abortedReason.isNotBlank()) {
                    error = finalResult.abortedReason
                } else if (requires123Target) {
                    val hit = finalResult.fastHitCount
                    val up = finalResult.uploadedCount
                    onToast(
                        when {
                            hit + up > 0 -> "123 秒传命中 $hit 项" + if (up > 0) "，流式补传 $up 项" else ""
                            finalResult.missingMd5Count > 0 -> "有 ${finalResult.missingMd5Count} 项缺少 MD5"
                            else -> "处理完成"
                        },
                    )
                } else if (finalResult.resolvedEntries.isNotEmpty()) {
                    onToast("已解析 ${finalResult.resolvedEntries.size} 个 123 秒传条目")
                }
            } catch (_: CancellationException) {
                error = "已停止处理"
            } catch (failure: Exception) {
                error = failure.message?.takeIf { it.isNotBlank() } ?: "光鸭秒传到 123 失败，请重试"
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
        GuangyaTo123SheetContent(
            files = files,
            cloud123LoggedIn = cloud123LoggedIn,
            targetFolderName = targetFolderName,
            allowStreamHash = allowStreamHash,
            uploadOnMiss = uploadOnMiss,
            duplicatePolicy = duplicatePolicy,
            busy = busy,
            error = error,
            progress = progress,
            result = result,
            onPickTargetFolder = { if (!busy) pickingTargetFolder = true },
            onToggleStreamHash = { if (!busy) allowStreamHash = it },
            onToggleUploadOnMiss = { if (!busy) uploadOnMiss = it },
            onSelectDuplicatePolicy = { if (!busy) duplicatePolicy = it },
            onGoLogin123 = {
                AppGraph.provider.set(CloudProvider.CLOUD123)
                onDismiss()
                onToast("已切回 123 云盘登录，完成后可随时从顶栏切回光鸭")
            },
            onStartTransfer = { launchTransfer(requires123Target = true) },
            onExportSeedOnly = { launchTransfer(requires123Target = false) },
            onStop = { activeJob?.cancel() },
            onReset = {
                if (!busy) {
                    result = null
                    progress = null
                    error = ""
                }
            },
            onCopyLink = { link ->
                clipboard.setText(AnnotatedString(link))
                onToast("已复制 123 秒传口令")
            },
            onCopyJson = { json ->
                clipboard.setText(AnnotatedString(json))
                onToast("已复制 123 秒传 JSON")
            },
            onDismiss = onDismiss,
        )
    }

    if (pickingTargetFolder) {
        FullScreenLayer(onClose = { pickingTargetFolder = false }) {
            OrganizeFolderPicker(
                title = "选择 123 云盘目标目录",
                selectedId = targetFolderId,
                provider = CloudProvider.CLOUD123,
                onClose = { pickingTargetFolder = false },
                onPick = { folderId, folderName ->
                    targetFolderId = folderId
                    targetFolderName = if (folderId == "0") "123 根目录" else folderName
                    pickingTargetFolder = false
                },
            )
        }
    }
}

@Composable
internal fun ColumnScope.GuangyaTo123SheetContent(
    files: List<PanFile>,
    cloud123LoggedIn: Boolean,
    targetFolderName: String,
    allowStreamHash: Boolean,
    uploadOnMiss: Boolean,
    duplicatePolicy: GuangyaTo123DuplicatePolicy,
    busy: Boolean,
    error: String,
    progress: GuangyaTo123Progress?,
    result: GuangyaTo123Result?,
    onPickTargetFolder: () -> Unit,
    onToggleStreamHash: (Boolean) -> Unit,
    onToggleUploadOnMiss: (Boolean) -> Unit,
    onSelectDuplicatePolicy: (GuangyaTo123DuplicatePolicy) -> Unit,
    onGoLogin123: () -> Unit,
    onStartTransfer: () -> Unit,
    onExportSeedOnly: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onCopyLink: (String) -> Unit,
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
        "光鸭秒传到 123 云盘",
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

    // 123 账号与目标目录卡片
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = if (cloud123LoggedIn) colors.secondaryContainer else colors.surfaceContainer,
        ),
        cornerRadius = Radius.md,
    ) {
        Column(Modifier.fillMaxWidth().padding(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        MiuixSymbols.cloudFill,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (cloud123LoggedIn) colors.primary else colors.error,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Column {
                        Text(
                            if (cloud123LoggedIn) "123 云盘已登录" else "尚未登录 123 云盘",
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            if (cloud123LoggedIn) "目标目录：$targetFolderName" else "登录 123 后可直接校验秒传与写入目录",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (cloud123LoggedIn) {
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
                        text = "去登录 123",
                        onClick = onGoLogin123,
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
    }

    Spacer(Modifier.height(Space.sm))

    // 策略开关：光鸭仅返回 GCID，123 秒传必须 32 位 MD5
    if (result == null && !busy) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
            cornerRadius = Radius.md,
        ) {
            Column(Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = "缺失 MD5 时流式读取计算",
                    summary = "光鸭多数文件仅返回 GCID；开启后先探测直链响应头，仍缺失时边读直链边算 MD5（不落盘），再请求 123 秒传",
                    checked = allowStreamHash,
                    onCheckedChange = onToggleStreamHash,
                    titleColor = BasicComponentDefaults.titleColor(colors.onSurface),
                    switchColors = switchColors,
                )
                HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
                SwitchPreference(
                    title = "123 未命中时自动流式补传",
                    summary = "若 123 云端暂无同 MD5 文件，自动从光鸭直链分片上传补全到目标目录（消耗传输流量）",
                    checked = uploadOnMiss,
                    enabled = cloud123LoggedIn,
                    onCheckedChange = onToggleUploadOnMiss,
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
                            if (duplicatePolicy == GuangyaTo123DuplicatePolicy.SKIP) "123 同目录已有同名文件时跳过"
                            else "123 自动重命名保留两者",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        GuangyaTo123DuplicatePolicy.entries.forEach { policy ->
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
                val fraction = if (progress.streamTotalBytes > 0L) {
                    (progress.streamBytes.toFloat() / progress.streamTotalBytes.toFloat()).coerceIn(0f, 1f)
                } else if (progress.total > 0) {
                    (progress.processed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                )
                if (progress.streamTotalBytes > 0L) {
                    Text(
                        "${formatSize(progress.streamBytes)} / ${formatSize(progress.streamTotalBytes)}",
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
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
        GuangyaTo123SummaryStrip(result)
        Spacer(Modifier.height(Space.sm))
        val previewLimit = 80
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            result.items.take(previewLimit).forEach { item ->
                GuangyaTo123ResultRow(item)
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
            val (linkText, jsonText) = remember(result.resolvedEntries) {
                GuangyaTo123Transfer.formatAs123Fastlinks(result.resolvedEntries)
            }
            Spacer(Modifier.height(Space.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "复制 123 口令",
                    onClick = { onCopyLink(linkText) },
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.secondaryContainer,
                        textColor = colors.onSurface,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    minWidth = 0.dp,
                )
                TextButton(
                    text = "复制 123 JSON",
                    onClick = { onCopyJson(jsonText) },
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.secondaryContainer,
                        textColor = colors.onSurface,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    minWidth = 0.dp,
                )
            }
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
                text = "仅导出 123 口令",
                onClick = onExportSeedOnly,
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
                enabled = cloud123LoggedIn && files.isNotEmpty(),
                modifier = Modifier.weight(1.3f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("开始秒传到 123", fontSize = FontSize.body, color = colors.onPrimary, fontWeight = FontWeight.Medium)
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
private fun GuangyaTo123SummaryStrip(result: GuangyaTo123Result) {
    val colors = MiuixTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        SummaryBadge("共 ${result.total} 项", colors.secondaryContainer, colors.onSurface)
        if (result.fastHitCount > 0) {
            SummaryBadge("秒传命中 ${result.fastHitCount}", colors.tertiaryContainer, colors.onTertiaryContainer)
        }
        if (result.uploadedCount > 0) {
            SummaryBadge("流式补传 ${result.uploadedCount}", colors.primary.copy(alpha = 0.14f), colors.primary)
        }
        if (result.missCount > 0) {
            SummaryBadge("未命中 ${result.missCount}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        if (result.skippedDuplicateCount > 0) {
            SummaryBadge("重名跳过 ${result.skippedDuplicateCount}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        if (result.missingMd5Count > 0) {
            SummaryBadge("缺少 MD5 ${result.missingMd5Count}", colors.secondaryContainer, colors.onSurfaceVariantSummary)
        }
        val issueCount = result.unknownCount + result.failedCount
        if (issueCount > 0) {
            SummaryBadge("失败/待核对 $issueCount", colors.error.copy(alpha = 0.14f), colors.error)
        }
    }
}

@Composable
private fun SummaryBadge(text: String, bg: Color, fg: Color) {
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
private fun GuangyaTo123ResultRow(item: GuangyaTo123ItemResult) {
    val colors = MiuixTheme.colorScheme
    val (badgeBg, badgeFg) = when (item.outcome) {
        GuangyaTo123Outcome.FAST_HIT -> colors.tertiaryContainer to colors.onTertiaryContainer
        GuangyaTo123Outcome.UPLOADED_FALLBACK -> colors.primary.copy(alpha = 0.14f) to colors.primary
        GuangyaTo123Outcome.FAILED, GuangyaTo123Outcome.UNKNOWN -> colors.error.copy(alpha = 0.14f) to colors.error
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
                SummaryBadge(item.outcome.label, badgeBg, badgeFg)
            }
            Spacer(Modifier.height(2.dp))
            val meta = buildString {
                append(formatSize(item.size))
                item.md5Source?.let { append(" · ${it.label}") }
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
