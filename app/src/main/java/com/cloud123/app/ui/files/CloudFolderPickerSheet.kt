package com.cloud123.app.ui.files

import com.cloud123.app.ui.userMessage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.CloudFileBackend
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class CloudFolderCrumb(val id: Long, val name: String)

@Composable
internal fun CloudFolderPickerSheet(
    title: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onPick: (String, String) -> Unit,
    busy: Boolean = false,
    backend: CloudFileBackend = AppGraph.files,
    header: (@Composable ColumnScope.() -> Unit)? = null,
) {
    var path by remember { mutableStateOf(listOf(CloudFolderCrumb(0L, "全部文件"))) }
    var refresh by remember { mutableIntStateOf(0) }
    val current = path.last()
    var loading by remember(current.id, refresh) { mutableStateOf(true) }
    var error by remember(current.id, refresh) { mutableStateOf("") }
    var folders by remember(current.id, refresh) { mutableStateOf<List<PanFile>>(emptyList()) }

    LaunchedEffect(current.id, refresh) {
        loading = true
        error = ""
        folders = emptyList()
        runCatching { backend.listAll(current.id.toString()).filter { it.isFolder } }
            .onSuccess { folders = it }
            .onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                error = failure.userMessage("加载目录失败")
            }
        loading = false
    }

    AppSheet(
        onDismiss = onDismiss,
        allowDismiss = !busy,
    ) {
        Text(title, fontSize = FontSize.titleCompact, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
        if (header != null) {
            Spacer(Modifier.height(Space.xs))
            header()
        }
        Spacer(Modifier.height(Space.sm))
        BreadcrumbBar(
            items = path.map { BreadcrumbItem(path = it.id.toString(), text = it.name) },
            onItemClick = { index ->
                if (index !in path.indices) return@BreadcrumbBar
                path = path.take(index + 1)
                refresh++
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        if (error.isNotEmpty()) {
            Text(error, color = MiuixTheme.colorScheme.error)
            TextButton(
                text = "重试",
                onClick = { refresh++ },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    strokeWidth = 2.5.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = MiuixTheme.colorScheme.primary,
                    ),
                )
            }
        } else if (folders.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = Space.xl), contentAlignment = Alignment.Center) {
                Text(
                    "没有子文件夹，可选择当前目录",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.sub,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(folders, key = { it.id }) { folder ->
                    ArrowPreference(
                        title = folder.name,
                        startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                        onClick = {
                            path = path + CloudFolderCrumb(folder.id.toLongOrNull() ?: 0L, folder.name)
                        },
                    )
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
        Button(
            onClick = {
                onDismiss()
                onPick(current.id.toString(), current.name)
            },
            enabled = !busy && !loading && error.isEmpty(),
            modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(confirmText, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
        }
    }
}
