package com.cloud123.app.ui.player

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.PlaybackRecord
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.HistoryCover
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/**
 * 播放记录：PikPak 式单列 16:9 大卡，只展示未看完的视频。
 * 点卡续播；长按删除单条；右上角清空全部。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaybackHistoryScreen(onClose: () -> Unit, onPlay: (PanFile, String) -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val store = remember { AppGraph.playback }
    val all = remember(revision) { store.list() }
    val records = remember(all) { all.filter { !it.finished } }
    val storageError = store.storageError
    val recoveryAvailable = store.recoveryRaw() != null
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var removeTarget by remember { mutableStateOf<PlaybackRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmClearCorrupt by remember { mutableStateOf(false) }

    BackHandler {
        if (removeTarget != null) removeTarget = null
        else if (confirmClear) confirmClear = false
        else if (confirmClearCorrupt) confirmClearCorrupt = false
        else onClose()
    }

    HistoryContent(
        records = records,
        storageError = storageError,
        recoveryAvailable = recoveryAvailable,
        onCopyRecovery = {
            store.recoveryRaw()?.let { raw ->
                clipboard.setText(AnnotatedString(raw))
                Toast.makeText(context, "已复制原始播放记录，请先另存备份", Toast.LENGTH_LONG).show()
            }
        },
        onClearCorrupt = { confirmClearCorrupt = true },
        onClose = onClose,
        onPlay = onPlay,
        onClear = { confirmClear = true },
        onRemove = { removeTarget = it },
    )

    removeTarget?.let { target ->
        OverlayDialog(
            show = true,
            title = "删除播放记录？",
            onDismissRequest = { removeTarget = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column {
                        Text(target.name, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.xs))
                        Text("只删除本机进度与片头片尾记录，不会删除网盘文件。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { removeTarget = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "删除",
                            onClick = {
                            if (store.remove(target.etag)) {
                                revision += 1
                                Toast.makeText(context, "已删除该条播放记录", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, store.storageError.ifBlank { "播放记录未修改" }, Toast.LENGTH_LONG).show()
                            }
                            removeTarget = null
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        OverlayDialog(
            show = true,
            title = "清空播放记录？",
            onDismissRequest = { confirmClear = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column {
                        Text("将删除全部本机播放记录（含已看完的）。", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.xs))
                        Text("只删除本机进度与片头片尾记录，不会删除网盘文件。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { confirmClear = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "清空",
                            onClick = {
                            if (store.clear()) {
                                confirmClear = false
                                revision += 1
                                Toast.makeText(context, "已清空播放记录", Toast.LENGTH_SHORT).show()
                            } else {
                                confirmClear = false
                                Toast.makeText(context, store.storageError.ifBlank { "播放记录未修改" }, Toast.LENGTH_LONG).show()
                            }
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
    if (confirmClearCorrupt) {
        OverlayDialog(
            show = true,
            title = "清除损坏播放记录？",
            onDismissRequest = { confirmClearCorrupt = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("原始 JSON 当前仍保留在本机。请先复制并另存；清除后才能重新创建播放历史。", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        modifier = Modifier.weight(1f), text = "取消", onClick = { confirmClearCorrupt = false },
                        colors = ButtonDefaults.textButtonColors(), insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                    TextButton(
                        modifier = Modifier.weight(1f), text = "清除并重建",
                        onClick = {
                            if (store.clearCorruptHistory()) {
                                revision += 1
                                Toast.makeText(context, "已清除损坏播放记录，可重新保存", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, store.storageError.ifBlank { "原始记录未清除" }, Toast.LENGTH_LONG).show()
                            }
                            confirmClearCorrupt = false
                        },
                        colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryCard(record: PlaybackRecord, onPlay: () -> Unit, onLongPress: () -> Unit) {
    val file = remember(record) { record.toFile() }
    Card(
        modifier = Modifier.fillMaxWidth() ,
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        insideMargin = PaddingValues(horizontal = Space.xxs),
        showIndication = true,
        onClick = onPlay,
        onLongPress = onLongPress,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(Control.tileCoverRadius))
                .background(MiuixTheme.colorScheme.background)
                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Control.tileCoverRadius)),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                HistoryCover(
                    file = file,
                    modifier = Modifier.fillMaxSize(),
                    provider = com.cloud123.app.core.AccountStorage.provider,
                    owner = com.cloud123.app.core.AccountStorage.namespace,
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1f to MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.72f),
                        ),
                    ),
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = Space.xs, end = Space.xs, bottom = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        remainingText(record),
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onPrimary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    if (record.durationMs > 0) {
                        Text(formatClock(record.durationMs), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
                if (record.durationMs > 0) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = (record.positionMs.toFloat() / record.durationMs).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth(),
                        height = 3.dp,
                    )
                }
            }
        }
        Text(
            record.name,
            fontSize = FontSize.sub,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun remainingText(record: PlaybackRecord): String {
    val left = (record.durationMs - record.positionMs).coerceAtLeast(0)
    return if (left > 0) "剩余 ${formatClock(left)}" else "继续播放"
}

private fun PlaybackRecord.toFile(): PanFile = PanFile(
    id = fileId,
    name = name,
    isFolder = false,
    size = size,
    downloadSize = size,
    modifiedAt = updatedAt,
    createdAt = updatedAt,
    isSystem = false,
    parentId = parentId,
    etag = etag,
    s3KeyFlag = "",
    downloadUrl = "", // 历史条目通过 fileId 重新获取有效地址。
    thumbnail = "",
    directLink = 0,
    liveSize = 0,
    liveLink = "",
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HistoryContent(
    records: List<PlaybackRecord>,
    storageError: String,
    recoveryAvailable: Boolean,
    onCopyRecovery: () -> Unit,
    onClearCorrupt: () -> Unit,
    onClose: () -> Unit,
    onPlay: (PanFile, String) -> Unit,
    onClear: () -> Unit,
    onRemove: (PlaybackRecord) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "播放记录",
            onBack = onClose,
        ) {

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (records.isNotEmpty()) "${records.size} 个未看完" else "播放记录",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
                if (records.isNotEmpty()) {
                    TextButton(
                        text = "清空",
                        onClick = onClear,
                        modifier = Modifier.height(40.dp),
                        insideMargin = PaddingValues(horizontal = Space.md),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    )
                }
            }

            if (storageError.isNotBlank()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.md).background(MiuixTheme.colorScheme.surface).padding(Space.sm)) {
                    Text(storageError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                    if (recoveryAvailable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            TextButton(text = "复制原始 JSON", onClick = onCopyRecovery)
                            TextButton(text = "清除损坏记录…", onClick = onClearCorrupt, colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary))
                        }
                    }
                }
            }

            if (records.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(MiuixSymbols.movie, null, modifier = Modifier.size(40.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    Spacer(Modifier.height(Space.sm))
                    Text("还没有未看完的视频", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.body)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xxs, bottom = Space.xl),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    items(records, key = { it.etag }) { record ->
                        HistoryCard(
                            record = record,
                            onPlay = { onPlay(record.toFile(), record.parentId) },
                            onLongPress = { onRemove(record) },
                        )
                    }
                }
            }
        }
    }
}
