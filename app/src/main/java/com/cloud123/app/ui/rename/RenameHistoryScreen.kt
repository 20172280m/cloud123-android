package com.cloud123.app.ui.rename

import com.cloud123.app.ui.userMessage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.RenameHistoryEntry
import com.cloud123.app.data.RenameHistoryItem
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HistoryItemRef(val entryAt: Long, val item: RenameHistoryItem) {
    val key: String get() = "$entryAt:${item.id}:${item.oldName}"
}

/**
 * 改名记录整页：按执行批次列出「原 → 新」，可多选后批量恢复原名。
 * 对齐鸿蒙 RenameHistoryPage：顶部 ← / 改名记录 / 全选，底部「恢复(N)」二次确认。
 */
@Composable
fun RenameHistoryScreen(
    entries: List<RenameHistoryEntry>,
    onClose: () -> Unit,
    onChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val account = remember { com.cloud123.app.core.AccountStorage.namespace }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var localEntries by remember(entries) { mutableStateOf(entries) }

    val refs = localEntries.flatMap { entry -> entry.items.map { HistoryItemRef(entry.at, it) } }
    val selectedRefs = refs.filter { it.key in selected }
    val allSelected = refs.isNotEmpty() && selected.size == refs.size

    // 忙碌时始终拦截但无动作（吞返回），不穿透关掉上层批量重命名层。
    BackHandler { if (!busy) onClose() }

    fun toggle(ref: HistoryItemRef) {
        if (busy) return
        selected = if (ref.key in selected) selected - ref.key else selected + ref.key
    }

    fun restore() {
        if (selectedRefs.isEmpty() || busy) return
        busy = true
        error = ""
        scope.launch {
            var failed = 0
            try {
                val gateway = com.cloud123.app.data.RenameOperations.gateway(AppGraph.files)
                // 同一文件多个记录从新到旧还原；每成功一项立即销账，取消可重试。
                val blocked = mutableSetOf<String>()
                for (ref in selectedRefs.sortedByDescending { it.entryAt }) {
                    if (ref.item.id in blocked) { failed++; continue }
                    try {
                        com.cloud123.app.data.RenameOperations.restore(ref.item, gateway)
                        localEntries = RenamePresetStore.completeRestore(context, ref.entryAt, ref.item, account)
                        selected = selected - ref.key
                        onChanged()
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (failure: Exception) { blocked += ref.item.id; failed++; error = "恢复失败 $failed 项：${failure.userMessage("请稍后重试")}" }
                }
                confirm = false
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (failure: Exception) { error = failure.userMessage("还原失败") }
            finally { busy = false }

        }
    }

    RenameHistoryContent(
        localEntries = localEntries,
        selected = selected,
        busy = busy,
        error = error,
        allSelected = allSelected,
        selectedCount = selectedRefs.size,
        onClose = onClose,
        onAll = {
            selected = if (allSelected) emptySet() else refs.map { it.key }.toSet()
        },
        onToggle = { at, item -> toggle(HistoryItemRef(at, item)) },
        onRestore = { confirm = true },
    )

    if (confirm) {
        OverlayDialog(
            show = true,
            title = "恢复改名记录",
            onDismissRequest = { if (!busy) confirm = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        if (selectedRefs.size == 1) "确定恢复到这条记录里的原名吗？"
                        else "确定恢复选中的 ${selectedRefs.size} 条记录吗？将改回各自记录里的原名。",
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { confirm = false },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "恢复",
                            onClick = { restore() },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
}

private fun historyTime(at: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at))

@Composable
internal fun RenameHistoryContent(
    localEntries: List<RenameHistoryEntry>,
    selected: Set<String>,
    busy: Boolean,
    error: String,
    allSelected: Boolean,
    selectedCount: Int,
    onClose: () -> Unit,
    onAll: () -> Unit,
    onToggle: (Long, RenameHistoryItem) -> Unit,
    onRestore: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "改名记录",
            onBack = { if (!busy) onClose() },
            actions = {
                TextButton(
                    text = if (allSelected) "取消全选" else "全选",
                    onClick = onAll,
                    enabled = !busy && localEntries.any { it.items.isNotEmpty() },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            },
        ) {

            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)

            if (localEntries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无改名记录", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
                return@PageScaffold
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xs, bottom = Space.xl),
            ) {
                localEntries.forEach { entry ->
                    item(key = "head-${entry.at}") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = Space.md, bottom = Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                historyTime(entry.at),
                                fontSize = FontSize.caption,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${entry.items.size} 项",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        }
                    }
                    items(entry.items.size, key = { index -> "${entry.at}-${entry.items[index].id}-${entry.items[index].oldName}" }) { index ->
                        val item = entry.items[index]
                        val ref = HistoryItemRef(entry.at, item)
                        Card(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            CheckboxPreference(
                                title = item.newName,
                                summary = "原名：${item.oldName}",
                                checked = ref.key in selected,
                                onCheckedChange = { onToggle(entry.at, item) },
                            )
                        }
                    }
                }
            }

            if (error.isNotEmpty()) {
                Text(
                    error,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xxs),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = Space.md, vertical = Space.sm),
            ) {
                Button(
                    onClick = onRestore,
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    enabled = selectedCount > 0 && !busy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(0.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            ),
                            size = 20.dp,
                        )
                    } else {
                        Text(
                            if (selectedCount == 0) "恢复" else "恢复($selectedCount)",
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.Medium,
                            color = if (selectedCount == 0) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}
