package com.cloud123.app.ui.transfer

import com.cloud123.app.data.OfflineBatchRunner
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import com.cloud123.app.ui.displayMessage
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.core.formatSpeed
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OfflineList(
    bottomClearance: Dp,
    tasks: List<OfflineTask>,
    error: String,
    onAdd: () -> Unit,
    onCancel: (OfflineTask) -> Unit,
    onRetry: (OfflineTask) -> Unit,
    onRemove: (OfflineTask) -> Unit,
    onClearFinished: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (error.isBlank()) {
                    if (AppGraph.provider.current == com.cloud123.app.core.CloudProvider.GUANGYA) "支持磁力链接、http(s) 及 .torrent 种子"
                    else "支持磁力链接和直链"
                } else error.displayMessage("加载失败，请稍后重试"),
                fontSize = FontSize.caption,
                color = if (error.isBlank()) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = onAdd,
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Icon(MiuixSymbols.add, contentDescription = null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新建任务", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            }
        }
        if (tasks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        MiuixSymbols.sort2,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                    Spacer(Modifier.height(Space.sm))
                    Text("暂无离线任务", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(Space.xxs))
                    Text("点右上角「新建任务」，粘贴磁力或直链开始离线下载", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
            }
            return@Column
        }
        val (active, failed, done) = remember(tasks) {
            val (act, inact) = tasks.partition { it.active }
            val (dn, fl) = inact.partition { it.success }
            Triple(act, fl, dn)
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = bottomClearance),
        ) {
            if (active.isNotEmpty()) {
                item(key = "off_header_active", contentType = "header") { OfflineGroupHeader("进行中 ${active.size}") }
                items(active, key = { it.id }, contentType = { "offline" }) { task ->
                    OfflineRow(task, onCancel, onRetry, onRemove)
                }
            }
            if (failed.isNotEmpty()) {
                item(key = "off_header_failed", contentType = "header") {
                    val label = if (failed.all { it.status == 1 }) "下载失败" else "未完成"
                    OfflineGroupHeader("$label ${failed.size}")
                }
                items(failed, key = { it.id }, contentType = { "offline" }) { task ->
                    OfflineRow(task, onCancel, onRetry, onRemove)
                }
            }
            if (done.isNotEmpty()) {
                val showClear = AppGraph.provider.current != com.cloud123.app.core.CloudProvider.GUANGYA
                item(key = "off_header_done", contentType = "header") {
                    OfflineGroupHeader("已完成 ${done.size}") {
                        if (showClear) {
                            TextButton(
                                text = "清空记录",
                                onClick = onClearFinished,
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    disabledColor = Color.Transparent,
                                ),
                                insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
                                minWidth = 0.dp,
                                minHeight = 34.dp,
                            )
                        }
                    }
                }
                items(done, key = { it.id }, contentType = { "offline" }) { task ->
                    OfflineRow(task, onCancel, onRetry, onRemove)
                }
            }
        }
    }
}

@Composable
private fun OfflineGroupHeader(title: String, action: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = Space.sm, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = FontSize.callout, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun OfflineRow(
    task: OfflineTask,
    onCancel: (OfflineTask) -> Unit,
    onRetry: (OfflineTask) -> Unit,
    onRemove: (OfflineTask) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = Space.xxs), insideMargin = PaddingValues(horizontal = Space.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeIcon(fileName = task.name, size = 44.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    task.name,
                    fontSize = FontSize.callout,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val meta = when {
                    task.status == 1 -> task.failReason.displayMessage("下载失败，请重试")
                    task.success -> formatSize(task.size.takeIf { it > 0 } ?: task.downloaded)
                    else -> buildString {
                        append(statusLabel(task))
                        if (task.status == 0 && task.speed > 0) append(" · ${formatSpeed(task.speed)}")
                        append(" · ${formatSize(task.downloaded)}")
                        if (task.size > 0) append(" / ${formatSize(task.size)}")
                    }
                }
                Text(
                    meta,
                    fontSize = FontSize.caption,
                    color = if (task.status == 1) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (task.active) {
                    Spacer(Modifier.height(6.dp))
                    val progress = task.progress.coerceIn(0, 100) / 100f
                    LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth(), height = 3.dp)
                } else {
                    val stamp = if (task.success) task.finishedAt else task.createdAt
                    if (stamp > 0) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            formatShortDateTime(stamp),
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            }
            Spacer(Modifier.width(Space.sm))
            if (AppGraph.provider.current != com.cloud123.app.core.CloudProvider.GUANGYA) {
                when {
                    task.status == 1 -> TextAction("重试") { onRetry(task) }
                    task.active -> IconButton(onClick = { onCancel(task) }, modifier = Modifier.size(Control.touch)) {
                        Icon(MiuixSymbols.close1, "取消任务", modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                    else -> TextAction("删除") { onRemove(task) }
                }
            }
        }
    }
}

@Composable
private fun TextAction(label: String, onClick: () -> Unit) {
    TextButton(
        text = label,
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(
            color = Color.Transparent,
            textColor = MiuixTheme.colorScheme.primary,
            disabledColor = Color.Transparent,
        ),
        insideMargin = PaddingValues(horizontal = Space.xs, vertical = 6.dp),
        minWidth = 0.dp,
        minHeight = 34.dp,
    )
}

private fun statusLabel(task: OfflineTask): String = when (task.status) {
    0 -> if (task.progress > 0) "下载中" else "寻找资源中"
    3 -> "重试中"
    else -> "等待中"
}

@Composable
fun OfflineAddSheet(onDismiss: () -> Unit, onFinished: () -> Unit) {
    val runner = AppGraph.offlineBatch
    val state by runner.state.collectAsState()
    val links = remember(state.text) { com.cloud123.app.data.OfflineBatchRules.links(state.text) }
    val isGuangya = AppGraph.provider.current == com.cloud123.app.core.CloudProvider.GUANGYA
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var torrentStatus by remember { mutableStateOf("") }
    var torrentBusy by remember { mutableStateOf(false) }
    val torrentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || torrentBusy) return@rememberLauncherForActivityResult
        torrentBusy = true
        torrentStatus = "正在解析种子文件…"
        scope.launch {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取种子文件")
                }
                val fileName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "task.torrent" } ?: "task.torrent"
                val resolved = AppGraph.offline.resolveTorrent(fileName, bytes)
                AppGraph.offline.submit(resolved.resourceId, resolved.fileIds)
                resolved
            }.onSuccess { resolved ->
                torrentBusy = false
                torrentStatus = "已提交种子离线任务：${resolved.name}"
                onFinished()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                torrentBusy = false
                torrentStatus = err.message ?: "种子解析失败"
            }
        }
    }
    AppSheet(onDismiss = onDismiss) {
        OfflineAddContent(
            state = state,
            links = links,
            onFinished = onFinished,
            onText = runner::setText,
            retry = { runner.start(retryFailed = true) },
            clearUnknown = { runner.clearUnknown(it) },
            stop = runner::stop,
            start = { runner.start() },
            torrentAction = if (isGuangya) {
                {
                    if (torrentStatus.isNotBlank()) {
                        Text(
                            torrentStatus,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = Space.xs),
                        )
                    }
                    TextButton(
                        text = if (torrentBusy) "正在上传解析 .torrent…" else "选择 .torrent 种子文件提交",
                        enabled = !torrentBusy && !state.running,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { torrentLauncher.launch(arrayOf("application/x-bittorrent", "*/*")) },
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.secondaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                    Spacer(Modifier.height(Space.xs))
                }
            } else null,
        )
    }
}

@Composable
internal fun OfflineAddContent(
    state: OfflineBatchRunner.State,
    links: List<String>,
    onFinished: () -> Unit,
    onText: (String) -> Unit,
    retry: () -> Unit,
    clearUnknown: (String) -> Unit,
    stop: () -> Unit,
    start: () -> Unit,
    torrentAction: (@Composable () -> Unit)? = null,
) {
    Text("离线下载", fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
    Spacer(Modifier.height(Space.xs))
    Text("每行一条 magnet: 或 http(s) 链接，最多100条。关闭面板后当前批次仍会继续；进程退出不自动重发提交。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Spacer(Modifier.height(Space.sm))
    torrentAction?.invoke()
    TextField(
        value = state.text,
        onValueChange = onText,
        enabled = !state.running,
        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 180.dp),
        label = "magnet:?xt=urn:btih:…",
        useLabelAsPlaceholder = true,
    )
    Text("已识别 ${links.size} 条" + if (links.size > 100) "，本批仅处理前100条" else "", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    if (state.message.isNotEmpty()) Text(state.message, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
    if (state.items.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp), contentPadding = PaddingValues(vertical = Space.xs)) {
            items(state.items, key = { it.url }) { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = Space.xs)) {
                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
                    Text(item.message, fontSize = FontSize.caption, color = when (item.phase) {
                        com.cloud123.app.data.OfflineBatchRunner.Phase.OK, com.cloud123.app.data.OfflineBatchRunner.Phase.EXISTS -> MiuixTheme.colorScheme.primary
                        com.cloud123.app.data.OfflineBatchRunner.Phase.FAILED, com.cloud123.app.data.OfflineBatchRunner.Phase.UNKNOWN -> MiuixTheme.colorScheme.error
                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    })
                    if (item.phase == OfflineBatchRunner.Phase.UNKNOWN && item.resourceId.isNotBlank()) {
                        TextButton(
                            text = "已核对任务列表，解除保护",
                            enabled = !state.running,
                            onClick = { clearUnknown(item.url) },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        TextButton(
            text = if (state.running) "后台继续" else "关闭",
            onClick = onFinished,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        TextButton(
            text = "重试失败",
            enabled = !state.running && state.items.any { it.phase == com.cloud123.app.data.OfflineBatchRunner.Phase.FAILED },
            onClick = retry,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        Spacer(Modifier.weight(1f))
        if (state.running) TextButton(
            text = if (state.stopping) "停止中…" else "停止",
            onClick = stop,
            enabled = !state.stopping,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        else TextButton(
            text = "开始 / 继续",
            onClick = start,
            enabled = links.isNotEmpty(),
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
    }
    Spacer(Modifier.height(Space.xs))
}
