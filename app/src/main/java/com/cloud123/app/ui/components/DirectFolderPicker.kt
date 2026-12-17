package com.cloud123.app.ui.components

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

@Composable
internal fun DirectFolderPicker(
    title: String,
    onDismiss: () -> Unit,
    onSelect: (File) -> Unit,
) {
    val root = remember { Environment.getExternalStorageDirectory().canonicalFile }
    var directory by remember { mutableStateOf(root) }
    var children by remember { mutableStateOf<List<File>>(emptyList()) }
    var loadError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(directory) {
        loading = true
        loadError = ""
        val result = runCatching {
            withContext(Dispatchers.IO) {
                require(directory.isDirectory && directory.canRead()) { "无法读取此目录" }
                directory.listFiles()?.filter { it.isDirectory && it.canRead() }
                    ?.sortedBy { it.name.lowercase() } ?: kotlin.error("无法读取此目录")
            }
        }
        result.onSuccess { children = it }.onFailure { loadError = it.message ?: "无法读取此目录" }
        loading = false
    }

    OverlayDialog(show = true, title = title, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                TextButton(
                    text = "上一级",
                    onClick = {
                        directory.parentFile?.canonicalFile?.takeIf {
                            it.path == root.path || it.path.startsWith(root.path + File.separator)
                        }?.let { directory = it }
                    },
                    enabled = directory.path != root.path,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    text = directory.path,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                if (loading) item { Text("正在读取…", modifier = Modifier.padding(12.dp)) }
                else if (loadError.isNotBlank()) item {
                    Text(loadError, modifier = Modifier.padding(12.dp), color = MiuixTheme.colorScheme.error)
                }
                else if (children.isEmpty()) item {
                    Text("此目录没有子文件夹", modifier = Modifier.padding(12.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                items(children, key = { it.path }) { child ->
                    BasicComponent(
                        title = child.name,
                        summary = child.path,
                        onClick = { directory = child },
                    )
                }
            }
            TextButton(
                text = "选择此文件夹",
                onClick = { onSelect(directory) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}