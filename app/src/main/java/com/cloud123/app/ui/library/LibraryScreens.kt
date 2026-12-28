package com.cloud123.app.ui.library

import com.cloud123.app.ui.userMessage
import com.cloud123.app.data.TaggedFile
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.FavoriteEntry
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.data.TagRecord
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

@Composable
fun TagsScreen(onClose: () -> Unit, onToast: (String) -> Unit = {}) {
    var showCreate by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<TagRecord?>(null) }
    var deleting by remember { mutableStateOf<TagRecord?>(null) }
    LocalLibraryStore.revision
    val tags = LocalLibraryStore.tags()
    val tagged = LocalLibraryStore.taggedFiles()

    TagsContent(
        tags = tags,
        tagged = tagged,
        onClose = onClose,
        onCreate = { showCreate = true },
        onDelete = { deleting = it },
        onSelect = { selected = it },
    )

    if (showCreate) CreateTagDialog(onDismiss = { showCreate = false }, onCreated = { showCreate = false })

    selected?.let { tag ->
        val files = tagged.filter { tag.id in it.tagIds }
        OverlayDialog(
            show = true,
            title = "${tag.name} · ${files.size} 个文件",
            onDismissRequest = { selected = null },
        ) {
            TagFilesContent(
                files = files,
                onClose = { selected = null },
            )
        }
    }

    deleting?.let { tag ->
        OverlayDialog(show = true, title = "删除标签", onDismissRequest = { deleting = null }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("删除「${tag.name}」后，所有文件上的该标签都会移除，云端文件不受影响。")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { deleting = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "删除",
                            onClick = {
                            LocalLibraryStore.deleteTag(tag.id)
                            deleting = null
                            onToast("已删除标签")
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
}

@Composable
private fun CreateTagDialog(onDismiss: () -> Unit, onCreated: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    OverlayDialog(show = true, title = "新建标签", onDismissRequest = onDismiss) {
        CreateTagContent(
            name = name,
            error = error,
            onDismiss = onDismiss,
            onName = { name = it; error = "" },
            onCreate = {
                runCatching { LocalLibraryStore.createTag(name, "#1266E0") }
                    .onSuccess { onCreated() }
                    .onFailure { error = it.userMessage("创建失败") }
            },
        )
    }
}

@Composable
private fun LibraryEmpty(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp).padding(bottom = 56.dp),
        ) {
            Box(
                Modifier.size(84.dp).shadow(3.dp, CircleShape).background(MiuixTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, modifier = Modifier.size(32.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.height(Space.lg))
            Text(title, fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.sm))
            Text(
                subtitle,
                fontSize = FontSize.sub,
                lineHeight = 23.sp,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.widthIn(max = 310.dp),
            )
        }
    }
}

@Composable
internal fun TagsContent(
    tags: List<TagRecord>,
    tagged: List<TaggedFile>,
    onClose: () -> Unit,
    onCreate: () -> Unit,
    onDelete: (TagRecord) -> Unit,
    onSelect: (TagRecord) -> Unit,
) {
    PageScaffold(
        title = "标签管理",
        onBack = onClose,
        actions = {
            PageIconButton(onClick = onCreate) {
                            Icon(MiuixSymbols.add, "新建标签", Modifier.size(23.dp))
                        }
        },
    ) {

        if (tags.isEmpty()) {
            LibraryEmpty(MiuixSymbols.tags, "还没有标签", "在文件详情页或多选栏给文件打标签后，可以在这里查看关联文件、改名、换色和删除标签。右上角可新建标签。")
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
                item {
                    Text(
                        "共 ${tags.size} 个标签 · ${tagged.size} 个文件已打标签",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
                    )
                }
                items(tags, key = { it.id }) { tag ->
                    val count = tagged.count { tag.id in it.tagIds }
                    BasicComponent(
                        title = tag.name,
                        summary = "$count 个文件",
                        startAction = {
                            val marker = runCatching { Color(android.graphics.Color.parseColor(tag.color)) }.getOrDefault(MiuixTheme.colorScheme.primary)
                            Icon(MiuixSymbols.tags, null, Modifier.padding(end = Space.sm), tint = marker)
                        },
                        endActions = {
                            IconButton(onClick = { onDelete(tag) }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    MiuixSymbols.delete,
                                    "删除标签",
                                    modifier = Modifier.size(20.dp),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                        onClick = { onSelect(tag) },
                    )
                    HorizontalDivider(Modifier.padding(start = 44.dp), thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
        }
    }
}

@Composable
internal fun TagFilesContent(
    files: List<TaggedFile>,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            if (files.isEmpty()) Text("还没有文件使用这个标签") else
            LazyColumn(Modifier.height(300.dp)) {
                items(files, key = { it.fileId }) { item ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FileTypeIcon(fileName = item.name, size = 30.dp)
                        Spacer(Modifier.width(Space.xs))
                        Text(item.name, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.fillMaxWidth(), 
                    text = "关闭",
                    onClick = onClose,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@Composable
internal fun CreateTagContent(
    name: String,
    error: String,
    onDismiss: () -> Unit,
    onName: (String) -> Unit,
    onCreate: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            Column {
                TextField(
                    value = name,
                    onValueChange = onName,
                    singleLine = true,
                    label = "标签名称，例如 4K、科幻",
                    useLabelAsPlaceholder = true,
                    colors = TextFieldDefaults.textFieldColors(borderColor = if (error.isNotBlank()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary),
                )
                if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.fillMaxWidth(), 
                    text = "取消",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.fillMaxWidth(), 
                    text = "创建",
                    onClick = onCreate,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}
