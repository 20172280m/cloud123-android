package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.ui.graphics.Color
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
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

private data class SpecialKind(
    val kind: String,
    val keywords: List<String>,
    val rowId: String = java.util.UUID.randomUUID().toString(),
)

/** 特别篇关键词：文件名命中触发词就归到 Season 00。口径对齐鸿蒙 `OrganizeSpecialKindsPage`。 */
@Composable
fun OrganizeSpecialKindsScreen(
    entries: List<String>,
    onBack: () -> Unit,
    onSave: (List<String>) -> Unit,
) = OrganizeSettingsTheme {
    val rules = remember {
        mutableStateListOf<SpecialKind>().apply {
            entries.forEach { line ->
                val parts = line.split('\u001F')
                val kind = parts.firstOrNull().orEmpty().trim()
                if (kind.isNotEmpty()) add(SpecialKind(kind, parts.drop(1).map { it.trim() }.filter { it.isNotEmpty() }))
            }
        }
    }
    var editing by remember { mutableStateOf(-1) }
    var editKind by remember { mutableStateOf("") }
    val editKeywords = remember { mutableStateListOf<String>() }
    var error by remember { mutableStateOf("") }
    BackHandler { onBack() }

    fun startEdit(index: Int) {
        editing = index
        editKind = rules[index].kind
        editKeywords.clear()
        editKeywords.addAll(rules[index].keywords)
        error = ""
    }

    fun commit(): Boolean {
        if (editing < 0) return true
        val kind = editKind.trim()
        if (kind.isEmpty()) {
            error = "类型名不能为空"
            return false
        }
        if (editKeywords.isEmpty()) {
            error = "「$kind」至少要有一个触发词"
            return false
        }
        rules[editing] = rules[editing].copy(kind = kind, keywords = editKeywords.toList())
        editing = -1
        error = ""
        return true
    }

    fun save() {
        if (!commit()) return
        onSave(rules.map { (listOf(it.kind) + it.keywords).joinToString("\u001F") })
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "特别篇关键词",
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
                            "哪些片子不算正片",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "文件名命中触发词的归到「特别篇」，不进正片目录。",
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
                contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.sm, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                itemsIndexed(rules, key = { _, row -> row.rowId }) { index, rule ->
                    if (editing == index) {
                        KindEditor(
                            kind = editKind,
                            keywords = editKeywords,
                            onKindChange = { editKind = it; error = "" },
                            onAddKeyword = { raw ->
                                splitWords(raw).forEach { if (it !in editKeywords) editKeywords.add(it) }
                                error = ""
                            },
                            onRemoveKeyword = { editKeywords.remove(it) },
                            onDelete = {
                                rules.removeAt(index)
                                editing = -1
                                error = ""
                            },
                            onDone = { commit() },
                        )
                    } else {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 14.dp),
                            onClick = if (editing < 0) ({ startEdit(index) }) else null,
                            showIndication = editing < 0,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    rule.kind,
                                    fontSize = FontSize.body,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    MiuixSymbols.edit,
                                    null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            KeywordChips(rule.keywords)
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
                    text = "加一类",
                    onClick = {
                        rules.add(SpecialKind("", emptyList()))
                        startEdit(rules.lastIndex)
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
private fun KeywordChips(words: List<String>) {
    val preview = words.take(8)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        preview.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { word ->
                    Text(
                        word,
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (words.size > 8) {
            Box(
                modifier = Modifier.clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text("+${words.size - 8}", fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KindEditor(
    kind: String,
    keywords: List<String>,
    onKindChange: (String) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    fun add() {
        val raw = draft.trim()
        if (raw.isNotEmpty()) {
            onAddKeyword(raw)
            draft = ""
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        TextField(
            value = kind,
            onValueChange = onKindChange,
            modifier = Modifier.fillMaxWidth(),
            label = "类型名，如：花絮",
            useLabelAsPlaceholder = true,
            singleLine = true,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        )

        if (keywords.isEmpty()) {
            Text("还没有触发词，文件名命中其中一个就归到这一类。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                keywords.forEach { word ->
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.surface)
                            .padding(start = Space.sm, end = 3.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(word, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                        IconButton(onClick = { onRemoveKeyword(word) }, modifier = Modifier.size(Control.touch)) {
                            Icon(
                                MiuixSymbols.close1,
                                "删除 $word",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm))
                .background(MiuixTheme.colorScheme.surface).padding(start = Space.sm, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                label = "触发词，如 幕后",
                useLabelAsPlaceholder = true,
                singleLine = true,
                insideMargin = DpSize(12.dp, 10.dp),
                textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            TextButton(
                text = "加词",
                onClick = { add() },
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.primary,
                    disabledColor = Color.Transparent,
                ),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 10.dp),
                minWidth = 0.dp,
                minHeight = 34.dp,
            )
        }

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

private fun splitWords(raw: String): List<String> =
    raw.split(Regex("[\\s,，、;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
