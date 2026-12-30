package com.cloud123.app.ui.share

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.QrCodeEncoder
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.MiuixSymbols as S
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ink @Composable get() = MiuixTheme.colorScheme.onSurface
private val muted @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val accent @Composable get() = MiuixTheme.colorScheme.primary
private val danger @Composable get() = MiuixTheme.colorScheme.error
private val shortTime = DateTimeFormatter.ofPattern("HH:mm")

internal fun shareTime(ms: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
    if (ms <= 0L) return null
    val date = Instant.ofEpochMilli(ms).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (date.toLocalDate()) {
        today -> "今天 " + date.format(shortTime)
        today.minusDays(1) -> "昨天 " + date.format(shortTime)
        else -> formatShortDateTime(ms)
    }
}

internal fun ShareRecord.visibleCounts(): List<Pair<String,Int>> = buildList {
    saveCount?.let { add((if (provider == CloudProvider.PAN115) "已接收" else "转存") to it) }
    downloadCount?.let { add("下载" to it) }
    previewCount?.let { add("浏览" to it) }
}

private fun ShareRecord.heading() = shareName.ifBlank { "未命名分享" } +
    if (fileCount > 1 && !shareName.contains("等${fileCount}个") && !shareName.contains("等 ${fileCount} 个")) " 等 ${fileCount} 项" else ""

@Composable
internal fun ShareListRow(record: ShareRecord, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val color = if (record.expired) danger else accent
    val counts = record.visibleCounts()
    val meta = listOfNotNull(record.sizeBytes?.let(::formatSize), shareTime(record.createdAt))
    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 0.dp, showIndication = true,
        colors = CardDefaults.defaultColors(color = if (selected && selecting) color.copy(alpha = .09f) else Color.Transparent),
        onClick = onClick, onLongPress = onLongClick) {
        Box(Modifier.fillMaxWidth().heightIn(min = 86.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 15.dp, bottom = 13.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                FileTypeIcon(file = shareFile(record), size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(record.heading(), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium,
                        color = ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    val oneLine = counts.size == 1 && meta.size < 3
                    if (meta.isNotEmpty() || oneLine) {
                        val items = if (oneLine) meta + counts.map { (key, n) -> "$key $n 次" } else meta
                        Text(items.joinToString("  ·  "), color = muted, modifier = Modifier.padding(top = 5.dp),
                            fontSize = 12.sp, lineHeight = 17.sp)
                    }
                    if (counts.size > 1) Text(counts.joinToString("     ") { (key, n) -> "$key $n" },
                        color = muted, modifier = Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
            if (selecting) Box(Modifier.align(Alignment.CenterEnd)) {
                SelectionCheck(selected, onClick = onClick)
            } else {
                Text(if (record.expired) "失效" else "正常", color = color, fontWeight = FontWeight.Medium,
                    fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 13.dp)
                        .background(color.copy(alpha = .10f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
                Box(Modifier.align(Alignment.BottomEnd).size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                    Icon(S.more, "更多分享操作", Modifier.size(19.dp).rotate(90f), tint = muted)
                }
            }
        }
    }
}

@Composable
internal fun ShareSummaryHeader(metrics: ShareSummaryMetrics, hasMore: Boolean, enrichingStats: Boolean,
    filter: ShareStatusFilter, sort: ShareSortMode, onSetFilter: (ShareStatusFilter) -> Unit, onSetSort: (ShareSortMode) -> Unit) {
    val counters = buildList {
        metrics.totalSaves?.let { add((if (metrics.receiveLabel) "接收" else "转存") + " $it") }
        metrics.totalDownloads?.let { add("下载 $it") }
        metrics.totalPreviews?.let { add("浏览 $it") }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ShareStatusFilter.entries.forEach { item -> SharePillChip(item.label, filter == item) { onSetFilter(item) } }
            if (metrics.sorts.size > 1) {
                Box(Modifier.padding(horizontal = 2.dp).size(1.dp, 16.dp).background(MiuixTheme.colorScheme.dividerLine))
                metrics.sorts.forEach { item ->
                    SharePillChip(if (metrics.receiveLabel && item == ShareSortMode.MOST_SAVED) "接收最多" else item.label,
                        item == sort) { onSetSort(item) }
                }
            }
        }
        val count = if (hasMore) "已加载 ${metrics.totalCount} 条" else "共 ${metrics.totalCount} 条"
        val note = when {
            enrichingStats -> "正在更新统计"
            metrics.partial -> "仅统计已返回数据"
            else -> null
        }
        Text((listOf(count, "有效 ${metrics.activeCount}") + counters + listOfNotNull(note)).joinToString("  ·  "),
            fontSize = 12.sp, lineHeight = 18.sp, color = muted, modifier = Modifier.padding(top = 10.dp, bottom = 3.dp))
    }
}

@Composable
private fun ShareAction(label: String, symbol: ImageVector, modifier: Modifier, enabled: Boolean, destructive: Boolean = false, action: () -> Unit) {
    val tint = if (destructive) danger else accent
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = action).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(43.dp).background(tint.copy(alpha = if (enabled) .11f else .04f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(symbol, null, Modifier.size(21.dp), tint = tint.copy(alpha = if (enabled) 1f else .4f))
        }
        Text(label, fontSize = 12.sp, textAlign = TextAlign.Center, color = if (destructive) danger else ink)
    }
}

@Composable
private fun ShareQr(url: String) {
    val matrix = remember(url) { runCatching { QrCodeEncoder.encode(url) }.getOrNull() }
    if (matrix == null) {
        Text("链接过长，请复制链接分享", color = muted)
        return
    }
    Canvas(Modifier.size(222.dp).background(Color.White, RoundedCornerShape(10.dp)).semantics { contentDescription = "分享链接二维码" }) {
        val step = (size.minDimension / (matrix.size + 8)).toInt().toFloat()
        val origin = (size.minDimension - matrix.size * step) / 2f
        matrix.forEachIndexed { y, row -> row.forEachIndexed { x, active ->
            if (active) drawRect(Color.Black, Offset(origin + step * x, origin + step * y), Size(step, step))
        } }
    }
}

@Composable
internal fun ShareDetailSheet(record: ShareRecord, busy: Boolean, onDismiss: () -> Unit, onCancel: () -> Unit,
    onChat: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var withCode by remember(record.shareId) { mutableStateOf(true) }
    var qrOpen by remember(record.shareId) { mutableStateOf(false) }
    val canEmbed = record.sharePwd.isNotBlank() && record.url != record.plainUrl
    val link = if (canEmbed && withCode) record.url else record.plainUrl
    val text = if (withCode) record.copyText else com.cloud123.app.data.ShareApi.copyText(record.shareName, link)
    fun copy(value: String, what: String) {
        clipboard.setText(AnnotatedString(value))
        Toast.makeText(context, "已复制$what", Toast.LENGTH_SHORT).show()
    }
    fun share(target: String? = null) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (target != null) setPackage(target)
        }
        try {
            context.startActivity(if (target != null) send else Intent.createChooser(send, "分享链接"))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "未找到对应应用，可使用系统分享", Toast.LENGTH_SHORT).show()
        }
    }
    AppSheet(onDismiss = { if (!busy) onDismiss() }, scrollable = true, allowDismiss = !busy) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FileTypeIcon(file = shareFile(record), size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(record.heading(), fontSize = 16.sp, lineHeight = 22.sp, color = ink, fontWeight = FontWeight.SemiBold)
                val info = listOfNotNull(record.sizeBytes?.let(::formatSize), shareTime(record.createdAt))
                if (info.isNotEmpty()) Text(info.joinToString("  ·  "), color = muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        val counts = record.visibleCounts()
        if (counts.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(15.dp)).padding(vertical = 10.dp)) {
                counts.forEach { (label, value) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value.toString(), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink)
                        Text(label, color = muted, fontSize = 12.sp)
                    }
                }
            }
        }
        @Composable fun info(name: String, value: String) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = muted, fontSize = 14.sp, modifier = Modifier.width(88.dp))
                Text(value, color = ink, fontSize = 14.sp)
            }
        }
        info("有效期", if (record.typeLabel == "限时有效") record.expiration else record.typeLabel)
        if (record.maxSaveCount > 0) info("转存上限", "${record.maxSaveCount} 次")
        if (record.sharePwd.isNotBlank()) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { copy(record.sharePwd, "提取码") }
                .padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (record.provider == CloudProvider.PAN115) "访问码" else "提取码", color = muted, fontSize = 14.sp, modifier = Modifier.width(88.dp))
                Text(record.sharePwd, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Icon(S.copy, "复制提取码", Modifier.padding(start = 10.dp).size(16.dp), tint = accent)
            }
            if (canEmbed) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("分享链接附带提取码", color = ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                top.yukonga.miuix.kmp.basic.Switch(checked = withCode, onCheckedChange = { withCode = it })
            }
        }
        if (record.provider == CloudProvider.CLOUD123 && !record.expired && record.fileCount == 1 && record.fileIds.size == 1 &&
            com.cloud123.app.data.zy.ZyDraft.tmdb(record.shareName).toIntOrNull() != null) {
            Row {
                com.cloud123.app.ui.zy.SubmitEntry(record.fileIds.single(), record.url)
                com.cloud123.app.ui.community.CommunitySubmitEntry(record.fileIds.single(), record.url)
            }
        }
        if (qrOpen) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { ShareQr(link) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MiuixTheme.colorScheme.dividerLine, thickness = .5.dp)
        val enabled = !busy && !record.expired && link.isNotBlank()
        Row(Modifier.fillMaxWidth()) {
            if (onChat != null && record.provider == CloudProvider.PAN115) ShareAction("115老乡", S.profile, Modifier.weight(1f), enabled) { onChat(text) }
            ShareAction("微信", S.community, Modifier.weight(1f), enabled) { share("com.tencent.mm") }
            ShareAction("QQ", S.moreConnections, Modifier.weight(1f), enabled) { share("com.tencent.mobileqq") }
            ShareAction("系统分享", S.share, Modifier.weight(1f), enabled) { share() }
        }
        Row(Modifier.fillMaxWidth()) {
            ShareAction("复制链接", S.link, Modifier.weight(1f), !busy) { copy(link, "链接") }
            ShareAction(if (qrOpen) "收起二维码" else "二维码", S.gridView, Modifier.weight(1f), enabled) { qrOpen = !qrOpen }
            ShareAction("复制口令", S.copy, Modifier.weight(1f), !busy) { copy(text, "分享口令") }
            ShareAction("取消分享", S.prohibit, Modifier.weight(1f), !busy, true, onCancel)
        }
        Text("关闭", color = muted, textAlign = TextAlign.Center, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !busy, onClick = onDismiss).padding(vertical = 14.dp))
    }
}
