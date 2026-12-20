package com.cloud123.app.ui.cleanup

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.IndexedCloudFile
import com.cloud123.app.data.SingleFileDuplicateResult
import com.cloud123.app.data.StorageCleanupScanner
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val DupExactFg = Color(0xFF15803D)
private val DupExactBg = Color(0x1816A34A)
private val DupSuspectFg = Color(0xFFB45309)
private val DupSuspectBg = Color(0x18F59E0B)

/**
 * 文件详情页内嵌「单文件查重」弹窗：
 * - 自动比对同目录兄弟文件 + 云盘全局关键词检索结果；
 * - 命中副本支持直接移入回收站（可还原），也可一键跳转所在目录或全盘深度查重。
 */
@Composable
fun FileDuplicateCheckDialog(
    target: PanFile,
    currentLocation: String,
    onDismiss: () -> Unit,
    onOpenDeepScan: (rootId: String, rootName: String) -> Unit,
    onFilesChanged: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val provider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val fingerprintLabel = if (provider == CloudProvider.GUANGYA) "GCID" else "MD5"

    var loading by remember(target.id) { mutableStateOf(true) }
    var result by remember(target.id) { mutableStateOf<SingleFileDuplicateResult?>(null) }
    var errorText by remember(target.id) { mutableStateOf("") }
    var toast by remember(target.id) { mutableStateOf("") }
    var pendingTrash by remember { mutableStateOf<IndexedCloudFile?>(null) }
    var trashingId by remember { mutableStateOf("") }

    fun runCheck() {
        loading = true
        errorText = ""
        toast = ""
        val backend = AppGraph.files
        val label = provider.displayName
        scope.launch {
            try {
                result = StorageCleanupScanner.findDuplicatesForFile(
                    backend = backend,
                    target = target,
                    currentLocation = currentLocation,
                    providerLabel = label,
                    fingerprintLabel = fingerprintLabel,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                errorText = err.message ?: "查重失败，请稍后重试"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(target.id, provider) {
        runCheck()
    }

    val confirmTarget = pendingTrash
    if (confirmTarget != null) {
        OverlayDialog(
            show = true,
            title = "移入回收站",
            onDismissRequest = { if (trashingId.isEmpty()) pendingTrash = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    text = "确定将以下重复副本移入回收站吗？（可在回收站还原）",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                )
                Text(
                    text = confirmTarget.path,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    TextButton(
                        text = "取消",
                        enabled = trashingId.isEmpty(),
                        colors = ButtonDefaults.textButtonColors(),
                        modifier = Modifier.weight(1f),
                        onClick = { pendingTrash = null },
                    )
                    TextButton(
                        text = if (trashingId.isNotEmpty()) "处理中…" else "移入回收站",
                        enabled = trashingId.isEmpty(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val victim = confirmTarget
                            trashingId = victim.file.id
                            scope.launch {
                                try {
                                    AppGraph.files.trash(listOf(victim.file.id))
                                    result = result?.let { cur ->
                                        cur.copy(
                                            exactMatches = cur.exactMatches.filter { it.file.id != victim.file.id },
                                            suspectedMatches = cur.suspectedMatches.filter { it.file.id != victim.file.id },
                                        )
                                    }
                                    toast = "已将「${victim.file.name}」移入回收站"
                                    onFilesChanged()
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (err: Exception) {
                                    errorText = "移入回收站失败：${err.message ?: "请重试"}"
                                } finally {
                                    trashingId = ""
                                    pendingTrash = null
                                }
                            }
                        },
                    )
                }
            }
        }
        return
    }

    FileDuplicateCheckDialogContent(
        target = target,
        fingerprintLabel = fingerprintLabel,
        loading = loading,
        result = result,
        errorText = errorText,
        toast = toast,
        onRetry = ::runCheck,
        onRequestTrash = { pendingTrash = it },
        onScanCurrentFolder = {
            val pid = target.parentId.ifBlank { "0" }
            val name = if (pid == "0") "全盘（根目录）" else currentLocation.substringAfterLast('/').trim().ifBlank { "当前目录" }
            onOpenDeepScan(pid, name)
        },
        onScanAllDrive = {
            onOpenDeepScan("0", "全盘（根目录）")
        },
        onDismiss = onDismiss,
    )
}

@Composable
internal fun FileDuplicateCheckDialogContent(
    target: PanFile,
    fingerprintLabel: String,
    loading: Boolean,
    result: SingleFileDuplicateResult?,
    errorText: String,
    toast: String,
    onRetry: () -> Unit,
    onRequestTrash: (IndexedCloudFile) -> Unit,
    onScanCurrentFolder: () -> Unit,
    onScanAllDrive: () -> Unit,
    onDismiss: () -> Unit,
) {
    OverlayDialog(
        show = true,
        title = "文件查重",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = target.name,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val hashText = target.etag.trim().takeIf { it.isNotEmpty() }?.let { "$fingerprintLabel: ${it.take(12)}…" } ?: "$fingerprintLabel: 缺失"
                Text(
                    text = "${formatSize(target.size)} · $hashText",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.5.sp,
                )
            }

            if (toast.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(DupExactBg)
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                ) {
                    Text(toast, color = DupExactFg, fontSize = 12.sp)
                }
            }

            if (errorText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                ) {
                    Text(errorText, color = MiuixTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }

            when {
                loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                        Spacer(Modifier.width(Space.xs))
                        Text("正在检索同目录与全盘副本…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    }
                }
                result != null -> {
                    val hasAny = result.totalMatches > 0
                    if (!hasAny) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(MiuixSymbols.ok, null, tint = DupExactFg, modifier = Modifier.size(30.dp))
                            Text(
                                text = "未发现重复副本",
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "已比对 ${result.scannedCandidates} 个候选文件。如需按哈希彻底扫描（含完全改名的副本），可使用下方「全盘查重」。",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    } else {
                        Text(
                            text = buildString {
                                append("共发现 ${result.totalMatches} 份重复")
                                if (result.exactMatches.isNotEmpty()) append("（精确 ${result.exactMatches.size}")
                                if (result.exactMatches.isNotEmpty() && result.suspectedMatches.isNotEmpty()) append(" / ")
                                if (result.suspectedMatches.isNotEmpty()) {
                                    if (result.exactMatches.isEmpty()) append("（")
                                    append("疑似 ${result.suspectedMatches.size}")
                                }
                                if (result.exactMatches.isNotEmpty() || result.suspectedMatches.isNotEmpty()) append("）")
                                append(" · 已比对 ${result.scannedCandidates} 项")
                            },
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                        if (result.exactMatches.isNotEmpty()) {
                            result.exactMatches.forEach { dup ->
                                DuplicateMatchRow(
                                    entry = dup,
                                    badge = "$fingerprintLabel 一致",
                                    badgeFg = DupExactFg,
                                    badgeBg = DupExactBg,
                                    onTrash = { onRequestTrash(dup) },
                                )
                            }
                        }
                        if (result.suspectedMatches.isNotEmpty()) {
                            result.suspectedMatches.forEach { dup ->
                                DuplicateMatchRow(
                                    entry = dup,
                                    badge = "同名同大小",
                                    badgeFg = DupSuspectFg,
                                    badgeBg = DupSuspectBg,
                                    onTrash = { onRequestTrash(dup) },
                                )
                            }
                        }
                    }

                    if (result.truncated || result.errorNote.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(DupSuspectBg)
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(
                                text = listOfNotNull(
                                    result.errorNote.takeIf { it.isNotBlank() },
                                    "候选结果较多，仅比对前几页；建议使用「全盘查重」获取完整结果。".takeIf { result.truncated },
                                ).joinToString("；"),
                                color = DupSuspectFg,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                TextButton(
                    text = "扫描所在目录",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f),
                    onClick = onScanCurrentFolder,
                )
                TextButton(
                    text = "全盘查重",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f),
                    onClick = onScanAllDrive,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "重新检查",
                    enabled = !loading,
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = onRetry,
                )
                TextButton(
                    text = "完成",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun DuplicateMatchRow(
    entry: IndexedCloudFile,
    badge: String,
    badgeFg: Color,
    badgeBg: Color,
    onTrash: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.md))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = badge,
                    color = badgeFg,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(badgeBg)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                )
                Text(
                    text = formatSize(entry.file.size),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                )
                if (entry.file.modifiedAt > 0L) {
                    Text(
                        text = formatShortDateTime(entry.file.modifiedAt),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = entry.file.name,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.path,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "清理",
            color = MiuixTheme.colorScheme.error,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                .clickable(onClick = onTrash)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}
