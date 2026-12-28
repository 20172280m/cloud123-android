package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private data class SpecialGroup(
    val name: String,
    val note: String,
    val rowId: String = java.util.UUID.randomUUID().toString(),
)

/** 特殊发布组：组名带空格/上标/@ 时整词精确匹配。口径对齐鸿蒙 `OrganizeSpecialGroupsPage`。 */
@Composable
fun OrganizeSpecialGroupsScreen(
    entries: List<String>,
    onBack: () -> Unit,
    onSave: (List<String>) -> Unit,
) = OrganizeSettingsTheme {
    val groups = remember {
        mutableStateListOf<SpecialGroup>().apply {
            entries.forEach { line ->
                val parts = line.split('\u001F', limit = 2)
                val name = parts.getOrNull(0).orEmpty().trim()
                if (name.isNotEmpty()) add(SpecialGroup(name, parts.getOrNull(1).orEmpty().trim()))
            }
        }
    }
    var editing by remember { mutableStateOf(-1) }
    var editName by remember { mutableStateOf("") }
    var editNote by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    BackHandler { onBack() }

    fun startEdit(index: Int) {
        val group = groups[index]
        editing = index
        editName = group.name
        editNote = group.note
        error = ""
    }

    fun commit(): Boolean {
        if (editing < 0) return true
        val name = editName.trim()
        if (name.isEmpty()) {
            error = "组名不能为空"
            return false
        }
        groups[editing] = groups[editing].copy(name = name, note = editNote.trim())
        editing = -1
        error = ""
        return true
    }

    fun save() {
        if (!commit()) return
        onSave(groups.map { "${it.name}\u001F${it.note}" })
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "特殊发布组",
            onBack = onBack,
        ) {

            Column(Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md, top = Space.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
                        .background(MiuixTheme.colorScheme.tertiaryContainer).padding(Space.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        MiuixSymbols.info,
                        null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp).padding(top = 1.dp),
                    )
                    Spacer(Modifier.width(Space.xs))
                    Column {
                        Text(
                            "整词登记的组名不会被切碎",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "组名带空格或符号时按完整名字匹配。",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (error.isNotEmpty()) {
                            Spacer(Modifier.height(Space.xs))
                            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = Space.md,
                    end = Space.md,
                    top = Space.sm,
                    bottom = 110.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                itemsIndexed(groups, key = { _, row -> row.rowId }) { index, group ->
                    if (editing == index) {
                        GroupEditor(
                            name = editName,
                            note = editNote,
                            onNameChange = { editName = it; error = "" },
                            onNoteChange = { editNote = it; error = "" },
                            onDelete = {
                                groups.removeAt(index)
                                editing = -1
                                error = ""
                            },
                            onDone = { commit() },
                        )
                    } else {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            BasicComponent(
                                title = group.name,
                                summary = group.note.takeIf { it.isNotEmpty() },
                                endActions = { Icon(MiuixSymbols.edit, "编辑") },
                                onClick = { startEdit(index) },
                                enabled = editing < 0,
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = Space.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(Radius.lg))
                    .clip(RoundedCornerShape(Radius.lg))
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "加一条",
                    onClick = {
                        groups.add(SpecialGroup("", ""))
                        startEdit(groups.lastIndex)
                    },
                    modifier = Modifier.height(Control.buttonHeight),
                    enabled = editing < 0,
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                )
                TextButton(
                    text = "保存",
                    onClick = { save() },
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@Composable
private fun GroupEditor(
    name: String,
    note: String,
    onNameChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        GroupInput(name, "组名（完整匹配）", onNameChange)
        GroupInput(note, "备注（可不填）", onNoteChange)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                text = "删除",
                onClick = onDelete,
                modifier = Modifier.height(36.dp),
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.error.copy(alpha = 0.12f),
                    textColor = MiuixTheme.colorScheme.error,
                ),
                insideMargin = PaddingValues(horizontal = Space.md),
                minWidth = 0.dp,
                minHeight = 32.dp,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                text = "完成",
                onClick = onDone,
                modifier = Modifier.height(36.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.md),
                minWidth = 0.dp,
            )
        }
    }
}

@Composable
private fun GroupInput(value: String, placeholder: String, onValueChange: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = placeholder,
        useLabelAsPlaceholder = true,
        singleLine = true,
        insideMargin = DpSize(12.dp, 10.dp),
        textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
    )
}
