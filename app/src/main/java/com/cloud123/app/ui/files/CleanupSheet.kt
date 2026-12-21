package com.cloud123.app.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.CleanupReport
import com.cloud123.app.data.CleanupScanner
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.SelectionCheck

/** 文件清理：扫描当前目录（含子目录），勾选分类后移入回收站。 */
@Composable
fun CleanupSheet(
    rootId: String,
    folderName: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(true) }
    var scanned by remember { mutableStateOf(0) }
    var report by remember { mutableStateOf<CleanupReport?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var pickEmpty by remember { mutableStateOf(true) }
    var pickZero by remember { mutableStateOf(true) }
    var pickDup by remember { mutableStateOf(false) }

    LaunchedEffect(rootId) {
        try {
            report = CleanupScanner(AppGraph.files).scan(rootId) { scanned = it }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            error = err.message ?: "扫描失败"
        } finally {
            scanning = false
        }
    }

    AppSheet(onDismiss = { if (!busy) onDismiss() }, scrollable = true) {
        Text("文件清理", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Text(
            "扫描「$folderName」及子目录，删除只进回收站，可还原。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.md))
        when {
            scanning -> Text("正在扫描…已发现 $scanned 项", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
            error.isNotEmpty() -> Text(error, fontSize = FontSize.body, color = MiuixTheme.colorScheme.error)
            report != null -> {
                val r = report!!
                Text(
                    "共 ${r.scannedFiles} 个文件、${r.scannedFolders} 个文件夹，合计 ${formatSize(r.totalSize)}" +
                        if (r.truncated) "（超过上限，只扫了前 ${CleanupScanner.MAX_ENTRIES} 项）" else "",
                    fontSize = FontSize.body,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Space.sm))
                CleanupRow("空文件夹", r.emptyFolders.size, 0, pickEmpty) { pickEmpty = it }
                CleanupRow("零字节文件", r.zeroByteFiles.size, 0, pickZero) { pickZero = it }
                CleanupRow(
                    "重复文件多余副本（每组保留一份）",
                    r.duplicateExtras.size,
                    r.duplicateExtras.sumOf { it.size },
                    pickDup,
                ) { pickDup = it }
                val targets = buildList {
                    if (pickEmpty) addAll(r.emptyFolders)
                    if (pickZero) addAll(r.zeroByteFiles)
                    if (pickDup) addAll(r.duplicateExtras)
                }.distinctBy { it.id }
                Spacer(Modifier.height(Space.md))
                if (targets.isEmpty()) {
                    Text("没有可清理的项目", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                } else if (!confirm) {
                    Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("移入回收站 ${targets.size} 项")
                    }
                } else {
                    Text(
                        "确认把 ${targets.size} 项移入回收站？可在回收站还原。",
                        fontSize = FontSize.body,
                        color = MiuixTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(Space.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        TextButton(text = "取消", onClick = { confirm = false }, modifier = Modifier.weight(1f))
                        Button(
                            onClick = {
                                busy = true
                                scope.launch {
                                    var ok = 0
                                    var fail = 0
                                    targets.chunked(500).forEach { chunk ->
                                        try {
                                            AppGraph.files.trash(chunk.map { it.id })
                                            ok += chunk.size
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            fail += chunk.size
                                        }
                                    }
                                    busy = false
                                    onDone(if (fail == 0) "已移入回收站 $ok 项" else "移入回收站 $ok 项，失败 $fail 项")
                                    onDismiss()
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        ) { Text(if (busy) "处理中…" else "确认清理") }
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
        TextButton(text = "关闭", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun CleanupRow(title: String, count: Int, size: Long, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionCheck(checked && count > 0, onClick = { if (count > 0) onChange(!checked) })
        Column(modifier = Modifier.padding(start = Space.sm)) {
            Text(title, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
            Text(
                if (count == 0) "无" else "$count 项" + if (size > 0) " · 可释放 ${formatSize(size)}" else "",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
