package com.cloud123.app.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.guangya.GuangyaDeveloperClient
import com.cloud123.app.data.guangya.GuangyaMultiTransferJob
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 光鸭文件页「秒传到小号」底部弹窗：
 * - 选择已保存的接收小号 TOKEN，发起后台多号秒传并实时展示直传/预审进度；
 * - 未配置或未验证当前账号时一键跳转「多号秒传」配置页。
 */
@Composable
internal fun GuangyaMultiTransferSheet(
    files: List<PanFile>,
    onDismiss: () -> Unit,
    onOpenConfig: (initialTab: Int) -> Unit,
    onToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val store = AppGraph.guangyaMultiTransferStore
    val state by store.state.collectAsStateWithLifecycle()

    var currentUid by remember { mutableStateOf("") }
    var checkingAccount by remember { mutableStateOf(true) }
    var selectedTargetId by remember(state.targets) {
        mutableStateOf(state.targets.firstOrNull()?.id.orEmpty())
    }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var activeJobId by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching { AppGraph.guangyaUsers.profile() }
            .onSuccess { currentUid = it.rawUid.ifBlank { it.stableUid } }
        checkingAccount = false
    }

    val liveJob = remember(state.jobs, activeJobId) {
        activeJobId.takeIf { it.isNotBlank() }?.let { id -> state.jobs.firstOrNull { it.id == id } }
    }
    val colors = MiuixTheme.colorScheme
    val overLimit = files.size > GuangyaDeveloperClient.MAX_ITEMS_PER_TRANSFER
    val readyForAccount = !checkingAccount && state.isEnabledFor(currentUid)

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text(
            text = "秒传到小号",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = when (files.size) {
                0 -> "未选择项目"
                1 -> "已选：${files.first().name}" + if (files.first().isFolder) "（文件夹）" else " · ${formatSize(files.first().size)}"
                else -> "已选 ${files.size} 项（遇到未预审文件将自动分批预审）"
            },
            fontSize = FontSize.caption,
            color = colors.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.md))

        when {
            liveJob != null -> {
                LiveMultiTransferJobBlock(
                    job = liveJob,
                    onBackground = onDismiss,
                    onOpenJobs = {
                        onDismiss()
                        onOpenConfig(1)
                    },
                )
            }

            overLimit -> {
                Text(
                    text = "开发者接口单次最多秒传 ${GuangyaDeveloperClient.MAX_ITEMS_PER_TRANSFER} 项，当前已选 ${files.size} 项，请减少选择后重试。",
                    fontSize = FontSize.sub,
                    color = colors.error,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(Space.lg))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("知道了", color = colors.onPrimary)
                }
            }

            !checkingAccount && !readyForAccount -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    cornerRadius = Radius.md,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (!state.configured) "尚未配置开发者凭证" else "当前账号尚未验证或开启多号秒传",
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = "请在「多号秒传」页面一键获取或填入当前大号的开发者凭证，完成所有权验证后即可秒传。",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                            lineHeight = 18.sp,
                        )
                    }
                }
                Spacer(Modifier.height(Space.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenConfig(0)
                        },
                        modifier = Modifier.weight(1.4f).height(Control.buttonHeight),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text("前往配置", color = colors.onPrimary)
                    }
                }
            }

            !checkingAccount && state.targets.isEmpty() -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    cornerRadius = Radius.md,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "暂未添加接收小号 TOKEN",
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = "请先在小号「TOKEN管理」新建写入授权 TOKEN，再添加到「多号秒传」配置中。",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                            lineHeight = 18.sp,
                        )
                    }
                }
                Spacer(Modifier.height(Space.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenConfig(0)
                        },
                        modifier = Modifier.weight(1.4f).height(Control.buttonHeight),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text("去添加小号", color = colors.onPrimary)
                    }
                }
            }

            else -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    cornerRadius = Radius.md,
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        state.targets.forEachIndexed { idx, target ->
                            val selected = target.id == selectedTargetId
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = Space.md),
                                    thickness = Control.hairline,
                                    color = colors.dividerLine,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !submitting) {
                                        selectedTargetId = target.id
                                        error = ""
                                    }
                                    .padding(horizontal = Space.md, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) colors.primary else Color.Transparent)
                                        .border(
                                            width = if (selected) 0.dp else 1.5.dp,
                                            color = if (selected) Color.Transparent else colors.onSurfaceVariantSummary.copy(alpha = 0.5f),
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = MiuixSymbols.ok,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                            tint = colors.onPrimary,
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = target.name,
                                        fontSize = FontSize.body,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = target.maskedToken,
                                        fontSize = FontSize.caption,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.onSurfaceVariantSummary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.obfuscatePreAuditNames) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = "已开启「预审临时改名」：若触发预审，完成后会自动恢复原文件名。",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }

                if (error.isNotBlank()) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = error,
                        fontSize = FontSize.caption,
                        color = colors.error,
                    )
                }

                Spacer(Modifier.height(Space.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "管理配置",
                        onClick = {
                            onDismiss()
                            onOpenConfig(0)
                        },
                        enabled = !submitting,
                        modifier = Modifier.weight(1f).height(Control.buttonHeight),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.secondaryContainer,
                            textColor = colors.onSurface,
                        ),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        minWidth = 0.dp,
                    )
                    Button(
                        onClick = {
                            if (submitting || selectedTargetId.isBlank()) return@Button
                            submitting = true
                            error = ""
                            scope.launch {
                                runCatching {
                                    AppGraph.guangyaMultiTransfer.startTransfer(selectedTargetId, files)
                                }.onSuccess { job ->
                                    activeJobId = job.id
                                    onToast("已开始秒传到「${job.targetName}」")
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    error = err.userMessage("发起秒传失败")
                                }
                                submitting = false
                            }
                        },
                        enabled = !submitting && !checkingAccount && selectedTargetId.isNotBlank() && files.isNotEmpty(),
                        modifier = Modifier.weight(1.4f).height(Control.buttonHeight),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (submitting) "提交中…" else "开始秒传",
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.Medium,
                            color = colors.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMultiTransferJobBlock(
    job: GuangyaMultiTransferJob,
    onBackground: () -> Unit,
    onOpenJobs: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        cornerRadius = Radius.md,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = job.stageLabel,
                    fontSize = FontSize.body,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        job.isActive -> colors.primary
                        job.status == GuangyaMultiTransferJob.STATUS_SUCCESS -> colors.primary
                        else -> colors.error
                    },
                )
                Text(
                    text = "${job.percent}%",
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            LinearProgressIndicator(
                progress = { (job.percent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
            )
            if (job.currentPath.isNotBlank()) {
                Text(
                    text = job.currentPath,
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (job.message.isNotBlank()) {
                Text(
                    text = job.message,
                    fontSize = FontSize.caption,
                    color = if (job.status == GuangyaMultiTransferJob.STATUS_FAILED) colors.error else colors.onSurface,
                    lineHeight = 18.sp,
                )
            }
        }
    }
    Spacer(Modifier.height(Space.md))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        TextButton(
            text = if (job.isActive) "后台运行" else "关闭",
            onClick = onBackground,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.textButtonColors(
                color = colors.secondaryContainer,
                textColor = colors.onSurface,
            ),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            minWidth = 0.dp,
        )
        Button(
            onClick = onOpenJobs,
            modifier = Modifier.weight(1.3f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = "查看任务记录",
                fontSize = FontSize.body,
                fontWeight = FontWeight.Medium,
                color = colors.onPrimary,
            )
        }
    }
}
