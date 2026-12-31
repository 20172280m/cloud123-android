package com.cloud123.app.ui.transfer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.OfflineFilter
import com.cloud123.app.data.OfflineOverview
import com.cloud123.app.data.OfflineQuota
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.ui.displayMessage
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val CloudBlue = Color(0xFF3077F7)

@Composable
internal fun OfflineSummary(
    provider: CloudProvider, standalone: Boolean, overview: OfflineOverview?, quota: OfflineQuota?,
    current: OfflineFilter, refresh: () -> Unit, select: (OfflineFilter) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.2f
    val compact = !standalone || LocalConfiguration.current.screenHeightDp < 620
    val total = overview?.tasks?.size
    val done = overview?.items(OfflineFilter.DONE)?.size
    val fraction = when {
        quota != null && quota.total > 0 -> quota.used.toFloat() / quota.total
        quota == null && total != null && total > 0 -> (done ?: 0).toFloat() / total
        else -> 0f
    }.coerceIn(0f, 1f)
    val accent = if (dark) Color(0xFF609BFF) else Color(0xFF1462D6)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (!compact) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(13.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF4051D9), Color(0xFF5266F5), Color(0xFF627BFF))))) {
                Canvas(Modifier.matchParentSize()) {
                    drawCircle(Color.White.copy(alpha = .055f), size.width * .41f, Offset(size.width * .83f, size.height * 1.4f))
                    drawCircle(Color.White.copy(alpha = .045f), size.width * .35f, Offset(size.width * .11f, -size.height * .69f))
                }
                Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp).fillMaxWidth(.63f)) {
                    Text(provider.displayName, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Text("任务提交后可关闭云合", fontSize = 12.sp, color = Color(0xFFE6ECFF), maxLines = 1)
                }
                Canvas(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(119.dp, 94.dp)) {
                    scale(size.height / 94f, pivot = Offset.Zero) { cloudIllustration(false) }
                }
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 16.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (dark) Color(0xFF1C2129) else colors.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (quota != null) "云下载配额" else "任务完成进度", fontSize = 16.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = refresh),
                    contentAlignment = Alignment.Center) {
                    Icon(MiuixSymbols.refresh, "刷新离线记录", Modifier.size(17.dp), tint = colors.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(if (compact) 3.dp else 7.dp))
            Box(Modifier.fillMaxWidth().height(if (compact) 9.dp else 17.dp).clip(CircleShape).background(Color(0xFFDDEEFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color(0xFF2A97EC)))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    quota != null -> "已使用 ${quota.used} / 总配额 ${quota.total}"
                    total != null -> "已完成 $done / $total"
                    else -> "已完成 —"
                }, fontSize = 12.sp, color = colors.onSurfaceVariantSummary, modifier = Modifier.weight(1f))
                Text("任务总数 ${total ?: "—"} 个", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
            }
        }
    }
    Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 4.dp, vertical = if (compact) 3.dp else 12.dp)) {
        OfflineFilter.entries.forEach { filter ->
            val selected = current == filter
            val count = overview?.items(filter)?.size
            Text(filter.title + if (count != null) "($count)" else "", textAlign = TextAlign.Center,
                color = if (selected) accent else colors.onSurfaceVariantSummary,
                fontSize = if (compact) 14.sp else 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .selectable(selected, role = Role.Tab, onClick = { select(filter) }).padding(vertical = 14.dp))
        }
    }
}

// A matching pair of small scalable illustrations for the banner and the empty list.
private fun DrawScope.cloudIllustration(empty: Boolean) {
    fun plane(color: Color, vararg points: Int) {
        drawPath(Path().apply {
            moveTo(points[0].toFloat(), points[1].toFloat())
            for (i in 2 until points.size step 2) lineTo(points[i].toFloat(), points[i + 1].toFloat())
            close()
        }, color)
    }
    drawOval(Color(0x33233690), Offset(9f,77f), Size(104f,11f))
    val front = if (empty) Color(0xFFABC3EE) else Color(0xFFEBF2FF)
    val edge = if (empty) Color(0xFF658EE1) else Color(0xFF9EB8FF)
    plane(edge, 25,52,60,44,95,52,60,65)
    plane(Color(0xFF213EAB), 25,52,60,46,95,52,60,62)
    plane(Color(0xFF4173EB), 60,62,95,52,95,76,60,85)
    plane(edge, 25,52,60,62,60,85,25,76)
    plane(front, 25,52,60,62,50,72,13,61)
    plane(Color(0xFFB8D3FF), 60,62,95,52,107,61,70,72)
    if (!empty) {
        drawCircle(Color.White, 12f, Offset(45f,31f))
        drawCircle(Color.White, 18f, Offset(61f,25f))
        drawCircle(Color.White, 11f, Offset(77f,32f))
        drawRoundRect(Color.White, Offset(42f,27f), Size(36f,16f), CornerRadius(7f))
        drawLine(CloudBlue, Offset(61f,22f), Offset(61f,39f), 5f, StrokeCap.Round)
        for (dx in listOf(-7,7)) drawLine(CloudBlue, Offset(61f + dx,33f), Offset(61f,40f), 5f, StrokeCap.Round)
    } else {
        for (i in -1..1) drawCircle(edge.copy(alpha = .85f), 3f, Offset(60f + i*12,25f))
    }
    for ((x,y) in listOf(20f to 34f,99f to 23f)) {
        drawLine(front, Offset(x-3,y), Offset(x+3,y), 1.4f, StrokeCap.Round)
        drawLine(front, Offset(x,y-3), Offset(x,y+3), 1.4f, StrokeCap.Round)
    }
}

@Composable
internal fun OfflineEmpty() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(120.dp, 94.dp)) { scale(size.height / 94f, Offset.Zero) { cloudIllustration(true) } }
        Spacer(Modifier.height(14.dp))
        Text("暂无内容", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun OfflineLoadError(message: String, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.md), verticalAlignment = Alignment.CenterVertically) {
        Text(message.displayMessage("获取离线记录失败，请稍后重试"), color = MiuixTheme.colorScheme.error,
            modifier = Modifier.weight(1f), fontSize = FontSize.sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
        TextButton(text = "重试", onClick = onRefresh)
    }
}

@Composable
internal fun OfflineAddButton(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Box(modifier.size(60.dp).clip(CircleShape).background(CloudBlue)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(MiuixSymbols.add, "新建离线任务", Modifier.size(25.dp), tint = Color.White)
    }
}

@Composable
internal fun OfflineClearMenu(
    overview: OfflineOverview?, enabled: Boolean, onDismiss: () -> Unit, onSelect: (OfflineFilter?) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    OverlayBottomSheet(show = true, onDismissRequest = onDismiss, insideMargin = DpSize(0.dp, 0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            for (filter in OfflineFilter.entries + listOf(null)) {
                val canClear = enabled && !overview?.items(filter).isNullOrEmpty()
                Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(enabled = canClear, role = Role.Button) {
                    onSelect(filter)
                }, contentAlignment = Alignment.Center) {
                    Text(filter?.clearTitle ?: "清空全部", fontSize = 16.sp,
                        color = if (canClear) colors.onSurface else colors.onSurfaceVariantSummary.copy(alpha = .68f))
                }
                if (filter != null) HorizontalDivider(thickness = 0.5.dp, color = colors.dividerLine)
            }
            Spacer(Modifier.fillMaxWidth().height(8.dp).background(colors.background))
            Box(Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center) { Text("取消", fontSize = 16.sp) }
        }
    }
}

@Composable
internal fun ConfirmOfflineClear(filter: OfflineFilter?, tasks: List<OfflineTask>, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val active = tasks.count { it.active }
    OverlayDialog(show = true, title = filter?.clearTitle ?: "清空全部", onDismissRequest = onCancel) {
        Text("将清理 ${tasks.size} 条任务记录。" + (if (active > 0) "其中 $active 个进行中的任务会停止。" else "") +
            "已保存的云盘文件会保留。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = "取消", onClick = onCancel, modifier = Modifier.weight(1f))
            TextButton(text = "确认清空", onClick = onConfirm, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = Color.White))
        }
    }
}
