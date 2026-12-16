package com.cloud123.app.ui.library

import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/**
 * 文件备注整页 Markdown 编辑器，对齐鸿蒙 NoteEditorPage 的「整页编辑 + 顶部工具条」交互：
 * 选中文本加粗/斜体/删除线/行内代码，段落按钮给当前行加标题/引用/列表前缀，支持编辑/预览切换。
 * 内容仍按文件 id 存本机；空内容保存即删除备注。
 */
@Composable
fun NoteEditorScreen(
    file: PanFile,
    initial: String,
    onClose: () -> Unit,
) {
    NoteEditorContent(file, initial, onSave = { text ->
        LocalLibraryStore.setNote(file.id, text)
        if (LocalLibraryStore.storageError.isBlank()) onClose()
    })
}

@Composable
internal fun NoteEditorContent(file: PanFile, initial: String, onSave: (String) -> Unit) {
    var value by remember(file.id) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    var preview by remember(file.id) { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    fun save() { onSave(value.text) }

    fun wrap(prefix: String, suffix: String = prefix, placeholder: String = "文字") {
        val start = value.selection.min.coerceIn(0, value.text.length)
        val end = value.selection.max.coerceIn(start, value.text.length)
        val selected = value.text.substring(start, end)
        val body = selected.ifBlank { placeholder }
        val replacement = prefix + body + suffix
        val next = value.text.replaceRange(start, end, replacement)
        val cursor = if (selected.isBlank()) start + prefix.length + body.length else start + replacement.length
        value = TextFieldValue(next, TextRange(cursor))
    }

    fun prefixLine(prefix: String) {
        val start = value.selection.min.coerceIn(0, value.text.length)
        val lineStart = value.text.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val next = value.text.substring(0, lineStart) + prefix + value.text.substring(lineStart)
        value = TextFieldValue(next, TextRange((start + prefix.length).coerceAtMost(next.length)))
    }

    LaunchedEffect(Unit) {
        if (!preview) runCatching { focusRequester.requestFocus() }
    }
    BackHandler { save() }

    Surface(modifier = Modifier.fillMaxSize(), color = MiuixTheme.colorScheme.background) {
        PageScaffold(
            title = "备注",
            onBack = { save() },
            modifier = Modifier.navigationBarsPadding().imePadding(),
            actions = {
                TextButton(
                    text = "保存",
                    onClick = { save() },
                    colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.tertiaryContainer, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs)) {
                Text(
                    file.name,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(Space.xs))
            SegmentedEditorTabs(preview = preview, onChange = { preview = it })
            Spacer(Modifier.height(Space.sm))
            if (preview) {
                NoteMarkdownContent(
                    text = value.text,
                    modifier = Modifier.fillMaxSize().padding(horizontal = Space.md).verticalScroll(rememberScrollState()),
                )
            } else {
                MarkdownToolbar(
                    onHeading = { prefixLine("# ") },
                    onBold = { wrap("**") },
                    onItalic = { wrap("*") },
                    onStrike = { wrap("~~") },
                    onCode = { wrap("`") },
                    onQuote = { prefixLine("> ") },
                    onBullet = { prefixLine("- ") },
                    onOrdered = { prefixLine("1. ") },
                    onLink = { wrap("[", "](https://)", "链接文字") },
                    onDivider = { wrap("\n\n---\n\n", "", "") },
                )
                Spacer(Modifier.height(Space.sm))
                TextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = Space.md)
                        .focusRequester(focusRequester),
                    label = "用 Markdown 记下这个文件的内容；选中文字可加粗、斜体、删除线。",
                    useLabelAsPlaceholder = true,
                    insideMargin = DpSize(16.dp, 16.dp),
                    textStyle = TextStyle(fontSize = FontSize.body, lineHeight = 26.sp, color = MiuixTheme.colorScheme.onSurface),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Spacer(Modifier.height(Space.sm))
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.md), verticalAlignment = Alignment.CenterVertically) {
                    Text("Markdown · ${value.text.length} 字", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    Spacer(Modifier.weight(1f))
                    Text("点返回自动保存", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
                Spacer(Modifier.height(Space.sm))
            }
        }
    }
}

@Composable
private fun SegmentedEditorTabs(preview: Boolean, onChange: (Boolean) -> Unit) {
    TabRowWithContour(
        tabs = listOf("编辑", "预览"),
        selectedTabIndex = if (preview) 1 else 0,
        modifier = Modifier.padding(horizontal = Space.md),
        maxWidth = 320.dp,
        onTabSelected = { onChange(it == 1) },
    )
}

@Composable
private fun MarkdownToolbar(
    onHeading: () -> Unit,
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onStrike: () -> Unit,
    onCode: () -> Unit,
    onQuote: () -> Unit,
    onBullet: () -> Unit,
    onOrdered: () -> Unit,
    onLink: () -> Unit,
    onDivider: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.md),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolButton("H", "标题", onHeading)
        ToolButton("B", "加粗", onBold)
        ToolButton("I", "斜体", onItalic)
        ToolButton("S̶", "删除线", onStrike)
        ToolButton("</>", "行内代码", onCode)
        ToolButton(MiuixSymbols.quotationMarks, "引用", onQuote)
        ToolButton(MiuixSymbols.listView, "无序列表", onBullet)
        ToolButton("1.", "有序列表", onOrdered)
        ToolButton(MiuixSymbols.link, "链接", onLink)
        ToolButton(MiuixSymbols.remove1, "分隔线", onDivider)
    }
}

@Composable
private fun ToolButton(text: String, label: String, onClick: () -> Unit) {
    TextButton(
        text = text,
        onClick = onClick,
        modifier = Modifier.size(Control.touch).semantics { contentDescription = label },
        colors = ButtonDefaults.textButtonColors(
            color = Color.Transparent,
            textColor = MiuixTheme.colorScheme.onSurface,
            disabledColor = Color.Transparent,
        ),
        insideMargin = PaddingValues(4.dp),
        minWidth = 0.dp,
        minHeight = 32.dp,
    )
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(Control.touch)) {
        Icon(icon, label, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
    }
}

/** 详情页 / 收藏卡用的紧凑 Markdown 阅读排版，复用文件预览的块解析与行内样式。 */
@Composable
fun NoteMarkdownContent(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { com.cloud123.app.ui.preview.parseMarkdown(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        blocks.forEach { block ->
            when (block) {
                is com.cloud123.app.ui.preview.MarkdownBlock.Heading -> Text(
                    com.cloud123.app.ui.preview.markdownInline(block.text),
                    fontSize = when (block.level) {
                        1 -> 22.sp
                        2 -> 19.sp
                        3 -> 17.sp
                        else -> 16.sp
                    },
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                is com.cloud123.app.ui.preview.MarkdownBlock.Paragraph -> Text(
                    com.cloud123.app.ui.preview.markdownInline(block.text),
                    fontSize = FontSize.sub,
                    lineHeight = 23.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                is com.cloud123.app.ui.preview.MarkdownBlock.Quote -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier.width(3.dp).height(22.dp)
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(2.dp)),
                    )
                    Text(
                        com.cloud123.app.ui.preview.markdownInline(block.text),
                        fontSize = FontSize.sub,
                        lineHeight = 22.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = Space.xs),
                    )
                }
                is com.cloud123.app.ui.preview.MarkdownBlock.ListItem -> Row(
                    Modifier.fillMaxWidth().padding(start = (block.depth * 12).dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        when {
                            block.checked == true -> "☑"
                            block.checked == false -> "☐"
                            block.ordered -> "${block.number}."
                            else -> "•"
                        },
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.width(18.dp),
                    )
                    Text(
                        com.cloud123.app.ui.preview.markdownInline(block.text),
                        fontSize = FontSize.sub,
                        lineHeight = 22.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        textDecoration = if (block.checked == true) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                }
                is com.cloud123.app.ui.preview.MarkdownBlock.Code -> Text(
                    block.code,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                        .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(Radius.sm))
                        .padding(Space.sm),
                )
                is com.cloud123.app.ui.preview.MarkdownBlock.Divider -> HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                is com.cloud123.app.ui.preview.MarkdownBlock.Table -> Text(
                    buildString {
                        append(block.header.joinToString("  |  "))
                        block.rows.forEach { row ->
                            append("\n")
                            append(row.joinToString("  |  "))
                        }
                    },
                    fontSize = FontSize.caption,
                    lineHeight = 19.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth()
                        .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(Radius.sm))
                        .padding(Space.xs),
                )
            }
        }
    }
}
