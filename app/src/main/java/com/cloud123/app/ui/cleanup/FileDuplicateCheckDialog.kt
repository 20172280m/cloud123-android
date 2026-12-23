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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.semantics.Role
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
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileRowThumb
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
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
 * 文件详情页发起的「重复文件」整页视图（参考 115 重复文件页）：
 * - 顶部列出当前文件，下方列出全部重复副本，展示缩略图、文件名、匹配标记与完整目录位置；
 * - 点击任意条目直接进入对应目录；点击右侧 ⓘ 按钮进入该副本的「详细信息」属性页；
 * - 支持一键移入回收站（可还原）、重新检查，以及快速进入所在目录扫描或全盘深度查重。
 */
@Composable
fun FileDuplicateCheckDialog(
    target: PanFile,
    currentLocation: String,
    onDismiss: () -> Unit,
    onOpenDeepScan: (rootId: String, rootName: String) -> Unit,
    onOpenDirectory: ((FolderNavigationTarget) -> Unit)? = null,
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
    var inspectedEntry by remember { mutableStateOf<IndexedCloudFile?>(null) }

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

    fun removeFromResult(fileId: String) {
        result = result?.let { cur ->
            cur.copy(
                exactMatches = cur.exactMatches.filter { it.file.id != fileId },
                suspectedMatches = cur.suspectedMatches.filter { it.file.id != fileId },
            )
        }
    }

    fun renameInResult(fileId: String, newName: String) {
        fun updateList(list: List<IndexedCloudFile>) = list.map { entry ->
            if (entry.file.id != fileId) entry
            else {
                val slash = entry.path.lastIndexOf('/')
                val nextPath = if (slash >= 0) entry.path.substring(0, slash + 1) + newName else newName
                entry.copy(file = entry.file.copy(name = newName), path = nextPath)
            }
        }
        result = result?.let { cur ->
            cur.copy(
                exactMatches = updateList(cur.exactMatches),
                suspectedMatches = updateList(cur.suspectedMatches),
            )
        }
    }

    FullScreenLayer(
        onClose = {
            when {
                inspectedEntry != null -> inspectedEntry = null
                pendingTrash != null && trashingId.isEmpty() -> pendingTrash = null
                else -> onDismiss()
            }
        },
    ) {
        FileDuplicateCheckContent(
            target = target,
            currentLocation = currentLocation,
            fingerprintLabel = fingerprintLabel,
            loading = loading,
            result = result,
            errorText = errorText,
            toast = toast,
            onRetry = ::runCheck,
            onOpenTargetDirectory = onOpenDirectory?.let { openDir ->
                {
                    val crumbs = result?.targetCrumbs.orEmpty()
                    val folderId = target.parentId.ifBlank { "0" }
                    val folderName = crumbs.lastOrNull()?.name
                        ?: currentLocation.substringAfterLast('>').substringAfterLast('/').trim()
                    openDir(FolderNavigationTarget(folderId = folderId, folderName = folderName, crumbs = crumbs))
                }
            },
            onOpenDuplicateDirectory = onOpenDirectory?.let { openDir ->
                { entry -> openDir(entry.toFolderTarget()) }
            },
            onInspectTarget = onDismiss,
            onInspectDuplicate = { inspectedEntry = it },
            onRequestTrash = { pendingTrash = it },
            onScanCurrentFolder = {
                val pid = target.parentId.ifBlank { "0" }
                val name = if (pid == "0") {
                    "全盘（根目录）"
                } else {
                    result?.targetCrumbs?.lastOrNull()?.name
                        ?: currentLocation.substringAfterLast('>').substringAfterLast('/').trim().ifBlank { "当前目录" }
                }
                onOpenDeepScan(pid, name)
            },
            onScanAllDrive = {
                onOpenDeepScan("0", "全盘（根目录）")
            },
            onDismiss = onDismiss,
        )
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
                                    removeFromResult(victim.file.id)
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
    }

    inspectedEntry?.let { entry ->
        DuplicateFileDetailOverlay(
            entry = entry,
            onDismiss = { inspectedEntry = null },
            onOpenDirectory = onOpenDirectory,
            onRenamed = ::renameInResult,
            onTrashed = ::removeFromResult,
            onFilesChanged = onFilesChanged,
            onToast = { toast = it },
        )
    }
}

@Composable
internal fun FileDuplicateCheckContent(
    target: PanFile,
    currentLocation: String,
    fingerprintLabel: String,
    loading: Boolean,
    result: SingleFileDuplicateResult?,
    errorText: String,
    toast: String,
    onRetry: () -> Unit,
    onOpenTargetDirectory: (() -> Unit)?,
    onOpenDuplicateDirectory: ((IndexedCloudFile) -> Unit)?,
    onInspectTarget: () -> Unit,
    onInspectDuplicate: (IndexedCloudFile) -> Unit,
    onRequestTrash: (IndexedCloudFile) -> Unit,
    onScanCurrentFolder: () -> Unit,
    onScanAllDrive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val targetEntry = remember(target, currentLocation, result?.targetLocation, result?.targetCrumbs) {
        IndexedCloudFile(
            file = target,
            path = currentLocation,
            parentLocation = result?.targetLocation?.ifBlank { currentLocation } ?: currentLocation,
            parentCrumbs = result?.targetCrumbs.orEmpty(),
        )
    }
    val allMatches = remember(result, fingerprintLabel) {
        if (result == null) emptyList()
        else buildList {
            result.exactMatches.forEach { add(DuplicateDisplayRow(it, "$fingerprintLabel 一致", exact = true)) }
            result.suspectedMatches.forEach { add(DuplicateDisplayRow(it, "同名同大小", exact = false)) }
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "重复文件",
            onBack = onDismiss,
            modifier = Modifier.fillMaxSize(),
            actions = {
                TextButton(
                    text = "重新检查",
                    enabled = !loading,
                    onClick = onRetry,
                    modifier = Modifier.height(Control.topControlSize),
                    insideMargin = PaddingValues(horizontal = Space.sm),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = Space.xs, bottom = 92.dp),
            ) {
                if (toast.isNotBlank()) {
                    item(key = "toast") {
                        PageMessage(message = toast, modifier = Modifier.padding(horizontal = Space.md))
                        Spacer(Modifier.height(Space.xs))
                    }
                }

                if (errorText.isNotBlank()) {
                    item(key = "error") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(errorText, color = MiuixTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                        Spacer(Modifier.height(Space.xs))
                    }
                }

                // 当前文件与重复副本列表卡片（115 风格）
                item(key = "current_file_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.md),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            DuplicateFileListItem(
                                file = target,
                                locationText = targetEntry.displayFolderPath(),
                                metaText = buildString {
                                    append("当前文件 · ")
                                    append(formatSize(target.size))
                                    val hash = target.etag.trim()
                                    if (hash.isNotEmpty()) append(" · $fingerprintLabel: ${hash.take(10)}…")
                                },
                                badge = null,
                                badgeFg = DupExactFg,
                                badgeBg = DupExactBg,
                                highlightAsDuplicate = false,
                                onOpenDirectory = onOpenTargetDirectory,
                                onInspect = onInspectTarget,
                                onTrash = null,
                            )

                            if (!loading && allMatches.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md)
                                        .height(Control.hairline)
                                        .background(MiuixTheme.colorScheme.dividerLine),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f))
                                        .padding(horizontal = Space.md, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = buildString {
                                            append("发现 ${result!!.totalMatches} 份重复")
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
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                when {
                    loading -> {
                        item(key = "loading") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                                Spacer(Modifier.width(Space.xs))
                                Text(
                                    "正在检索同目录与全盘副本…",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 13.5.sp,
                                )
                            }
                        }
                    }

                    result != null && allMatches.isEmpty() -> {
                        item(key = "empty") {
                            Spacer(Modifier.height(Space.sm))
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(MiuixSymbols.ok, null, tint = DupExactFg, modifier = Modifier.size(34.dp))
                                    Text(
                                        text = "未发现重复副本",
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "已比对 ${result.scannedCandidates} 个候选文件。如需按哈希彻底扫描（含完全改名的副本），可使用下方「全盘查重」。",
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                        }
                    }

                    result != null -> {
                        item(key = "hint") {
                            Text(
                                text = "点击条目直接进入所在目录 · 点击 ⓘ 查看文件属性",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(
                                    start = Space.md + 4.dp,
                                    end = Space.md,
                                    top = Space.sm,
                                    bottom = Space.xs,
                                ),
                            )
                        }

                        itemsIndexed(
                            items = allMatches,
                            key = { _, row -> row.entry.file.id },
                        ) { idx, row ->
                            val isFirst = idx == 0
                            val isLast = idx == allMatches.lastIndex
                            val shape = RoundedCornerShape(
                                topStart = if (isFirst) Radius.lg else 0.dp,
                                topEnd = if (isFirst) Radius.lg else 0.dp,
                                bottomStart = if (isLast) Radius.lg else 0.dp,
                                bottomEnd = if (isLast) Radius.lg else 0.dp,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md)
                                    .clip(shape)
                                    .background(MiuixTheme.colorScheme.surface),
                            ) {
                                DuplicateFileListItem(
                                    file = row.entry.file,
                                    locationText = row.entry.displayFolderPath(),
                                    metaText = buildString {
                                        append(formatSize(row.entry.file.size))
                                        if (row.entry.file.modifiedAt > 0L) {
                                            append(" · ")
                                            append(formatShortDateTime(row.entry.file.modifiedAt))
                                        }
                                    },
                                    badge = row.badge,
                                    badgeFg = if (row.exact) DupExactFg else DupSuspectFg,
                                    badgeBg = if (row.exact) DupExactBg else DupSuspectBg,
                                    highlightAsDuplicate = true,
                                    onOpenDirectory = onOpenDuplicateDirectory?.let { open -> { open(row.entry) } },
                                    onInspect = { onInspectDuplicate(row.entry) },
                                    onTrash = { onRequestTrash(row.entry) },
                                )
                                if (!isLast) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = Space.md)
                                            .height(Control.hairline)
                                            .background(MiuixTheme.colorScheme.dividerLine),
                                    )
                                }
                            }
                        }
                    }
                }

                if (result != null && (result.truncated || result.errorNote.isNotBlank())) {
                    item(key = "warn_note") {
                        Spacer(Modifier.height(Space.sm))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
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
        }

        // 底部固定快捷深度扫描栏
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface)
                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine)
                .navigationBarsPadding()
                .padding(horizontal = Space.md, vertical = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            TextButton(
                text = "扫描所在目录",
                colors = ButtonDefaults.textButtonColors(),
                insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                modifier = Modifier.weight(1f),
                onClick = onScanCurrentFolder,
            )
            TextButton(
                text = "全盘查重",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                modifier = Modifier.weight(1f),
                onClick = onScanAllDrive,
            )
        }
    }
}

private data class DuplicateDisplayRow(
    val entry: IndexedCloudFile,
    val badge: String,
    val exact: Boolean,
)

@Composable
private fun DuplicateFileListItem(
    file: PanFile,
    locationText: String,
    metaText: String,
    badge: String?,
    badgeFg: Color,
    badgeBg: Color,
    highlightAsDuplicate: Boolean,
    onOpenDirectory: (() -> Unit)?,
    onInspect: () -> Unit,
    onTrash: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onOpenDirectory != null) {
                    Modifier.clickable(role = Role.Button, onClick = onOpenDirectory)
                } else {
                    Modifier
                },
            )
            .padding(start = Space.md, end = Space.sm, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        FileRowThumb(file = file, size = 44.dp)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = file.name,
                color = if (highlightAsDuplicate) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!badge.isNullOrBlank()) {
                    Text(
                        text = badge,
                        color = badgeFg,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(badgeBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = metaText,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "位置:$locationText",
                    color = if (onOpenDirectory != null) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (onOpenDirectory != null) {
                    Icon(
                        MiuixSymbols.chevronForward,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (onTrash != null) {
                Text(
                    text = "清理",
                    color = MiuixTheme.colorScheme.error,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                        .clickable(onClick = onTrash)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onInspect),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixSymbols.info,
                    contentDescription = "文件属性",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}
