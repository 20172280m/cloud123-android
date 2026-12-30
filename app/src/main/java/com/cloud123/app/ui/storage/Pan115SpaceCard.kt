package com.cloud123.app.ui.storage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.pan115.Pan115Category
import com.cloud123.app.data.pan115.Pan115Summary
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.ProviderFileFilters
import com.cloud123.app.model.UserProfile
import com.cloud123.app.ui.components.FileTypeCategoryDot
import com.cloud123.app.ui.components.StorageCategoryGrid
import com.cloud123.app.ui.components.dotTint
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun Pan115SpaceCard(active: Boolean, uploads: Int, profile: UserProfile?, accent: Color,
    filter: (FileTypeFilter) -> Unit, allFiles: () -> Unit) {
    val owner = AccountStorage.namespace
    var summary by remember(owner) { mutableStateOf<Pan115Summary?>(null) }
    var detail by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(owner, active, uploads, refresh) {
        if (!active || uploads > 0 && summary != null) return@LaunchedEffect
        loading = true
        error = false
        try {
            val result = AppGraph.pan115Files.categoryUsage()
            if (AccountStorage.namespace == owner) summary = result
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { error = true }
        finally { loading = false }
    }
    val ink = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val panel = if (ink.luminance() > .45f) Color(0xff1d1e22) else Color.White
    val used = summary?.used ?: profile?.spaceUsed ?: 0L
    val total = summary?.total?.takeIf { it > 0 } ?: profile?.spaceTotal ?: 0L
    val groups = summary?.byType.orEmpty()
    val classified = groups.values.sumOf { it.bytes.toDouble() }
    val ratio = if (total <= 0) 0f else (used.toDouble() / total).toFloat().coerceIn(0f, 1f)
    val track = accent.copy(alpha = .13f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp))
        .background(Brush.horizontalGradient(listOf(panel, lerp(panel, accent, .09f)))).padding(top = 9.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = allFiles).padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("全部文件", fontWeight = FontWeight.Bold, color = ink, fontSize = 21.sp)
                    Icon(MiuixSymbols.chevronForward, null, Modifier.padding(start = 8.dp).size(15.dp), tint = ink)
                }
                Spacer(Modifier.height(6.dp))
                CapacitySubtitle(used = used, total = total, loading = loading)
            }
            CloudFolder(accent, Modifier.size(86.dp, 72.dp))
        }
        Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.weight(1f).height(8.dp).clip(CircleShape)) {
                drawRect(track)
                if (classified > 0) {
                    var x = 0f
                    Pan115Category.entries.forEach { type ->
                        val width = size.width * ratio * ((groups[type]?.bytes ?: 0L) / classified).toFloat()
                        drawRect(type.filter.dotTint, Offset(x, 0f), Size(width, size.height))
                        x += width
                    }
                } else drawRect(accent, size = Size(size.width * ratio, size.height))
            }
            Row(Modifier.clip(CircleShape).clickable { detail = true }.padding(horizontal = 9.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("明细", color = accent, fontSize = 13.sp)
                Icon(MiuixSymbols.chevronForward, null, Modifier.size(13.dp), tint = accent)
            }
        }
        StorageCategoryGrid(
            options = ProviderFileFilters.homeCategoriesFor(CloudProvider.PAN115),
            hasMore = false,
            accent = accent,
            onSelect = filter,
        )
    }
    if (detail && active) AppSheet(onDismiss = { detail = false }, scrollable = true) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("分类明细", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.weight(1f))
            Text(if (loading) "更新中…" else "刷新", color = accent, modifier = Modifier.clickable(enabled = !loading) { refresh++ }.padding(12.dp))
        }
        Text(if (error) "分类统计暂时无法更新，可重试或直接浏览文件" else "115 提供的分类统计可能稍有延迟", color = muted, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
        Pan115Category.entries.forEach { type ->
            val entry = groups[type]
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { detail = false; filter(type.filter) }
                .padding(horizontal = 12.dp).heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                FileTypeCategoryDot(type.title, type.filter.dotTint)
                Spacer(Modifier.weight(1f))
                entry?.count?.let { Text("$it 项", color = muted, fontSize = 12.sp) }
                Spacer(Modifier.width(14.dp))
                Text(entry?.let { formatSize(it.bytes) } ?: "—", color = ink, fontSize = 14.sp)
                Icon(MiuixSymbols.chevronForward, null, Modifier.padding(start = 8.dp).size(13.dp), tint = muted)
            }
        }
    }
}
