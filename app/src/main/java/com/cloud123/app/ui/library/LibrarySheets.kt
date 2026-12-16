package com.cloud123.app.ui.library

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.data.TagRecord
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private val TAG_COLORS = listOf("#1266E0", "#16A34A", "#F59E0B", "#EF4444", "#8B5CF6", "#0EA5E9")

@Composable
fun TagPickerSheet(files: List<PanFile>, onDismiss: () -> Unit) {
    val file = files.firstOrNull() ?: return
    val title = if (files.size == 1) file.name else "${files.size} 个文件"
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(TAG_COLORS.first()) }
    LocalLibraryStore.revision
    val tags = LocalLibraryStore.tags()
    val selected = tags.filter { tag -> files.all { f -> LocalLibraryStore.tagsOf(f.id).any { it.id == tag.id } } }
        .map { it.id }.toSet()

    AppSheet(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("标签", fontSize = FontSize.title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Text(title, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = { creating = !creating },
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Icon(MiuixSymbols.add, null, modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                Text(if (creating) "收起" else "新建标签", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
            }
        }
        if (creating) {
            Spacer(Modifier.height(Space.sm))
            TextField(
                value = name,
                onValueChange = { name = it; error = "" },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                label = "标签名称",
                useLabelAsPlaceholder = true,
                colors = TextFieldDefaults.textFieldColors(borderColor = if (error.isNotBlank()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary),
            )
            if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), modifier = Modifier.padding(vertical = Space.xs)) {
                TAG_COLORS.forEach { value ->
                    IconButton(
                        onClick = { color = value },
                        modifier = Modifier.size(26.dp),
                        backgroundColor = Color(android.graphics.Color.parseColor(value)),
                    ) {
                        if (value == color) Icon(MiuixSymbols.ok, null, modifier = Modifier.size(15.dp), tint = MiuixTheme.colorScheme.onPrimary)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    text = "创建",
                    onClick = {
                        runCatching { LocalLibraryStore.createTag(name, color) }
                            .onSuccess { name = ""; creating = false; error = "" }
                            .onFailure { error = it.message ?: "创建失败" }
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 7.dp),
                    minWidth = 0.dp,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        if (tags.isEmpty()) {
            Text(
                "还没有标签，先创建一个，再给文件打标签。",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = Space.md),
            )
        } else {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                tags.forEach { tag ->
                    TagToggleRow(tag, tag.id in selected) {
                        LocalLibraryStore.toggleTagForFiles(files, tag.id)
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.md))
        TextButton(
            text = "完成",
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 8.dp),
            minWidth = 0.dp,
        )
        Spacer(Modifier.height(Space.xs))
    }
}

@Composable
private fun TagToggleRow(tag: TagRecord, checked: Boolean, onClick: () -> Unit) {
    CheckboxPreference(
        title = tag.name,
        checked = checked,
        onCheckedChange = { onClick() },
        endActions = {
            val tagColor = runCatching { Color(android.graphics.Color.parseColor(tag.color)) }.getOrDefault(MiuixTheme.colorScheme.primary)
            Icon(MiuixSymbols.tags, null, tint = tagColor)
        },
    )
}

@Composable
fun FileNoteSheet(file: PanFile, onDismiss: () -> Unit) {
    val initial = remember(file.id) { LocalLibraryStore.note(file.id) }
    FullScreenLayer(onClose = null) {
        Surface(Modifier.fillMaxSize(), color = MiuixTheme.colorScheme.background) {
            NoteEditorScreen(file = file, initial = initial, onClose = onDismiss)
        }
    }
}
