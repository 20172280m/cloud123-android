package com.cloud123.app.ui.preview

import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement

private const val MAX_HIGHLIGHT_LINES = 20_000
private const val MAX_PRETTY_JSON_CHARS = 4 * 1024 * 1024

@Composable
fun ReadingPreviewDialog(
    file: PanFile,
    onClose: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val format = remember(file.name) { readingFormatOf(file.name) }
    var text by remember(file.id) { mutableStateOf<String?>(null) }
    var error by remember(file.id) { mutableStateOf("") }
    var retry by remember(file.id) { mutableIntStateOf(0) }
    var treeMode by remember(file.id) { mutableStateOf(false) }

    LaunchedEffect(file.id, retry) {
        text = null
        error = ""
        runCatching {
            val bytes = downloadPreviewBytes(file, MAX_TEXT_BYTES.toLong())
            decodeText(bytes)
        }.onSuccess { text = it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.message ?: "文本加载失败" }
    }

    val content = text
    FullScreenLayer(onClose = onClose) {
        ReadingContent(
            file = file,
            format = format,
            content = content,
            error = error,
            treeMode = treeMode,
            onToggle = { treeMode = !treeMode },
            onRetry = { retry++ },
            onClose = onClose,
            onDownload = onDownload,
        )
    }
}

internal fun decodeText(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    val sample = bytes.take(4096)
    val zeros = sample.count { it == 0.toByte() }
    if (zeros > sample.size / 5) return String(bytes, Charsets.UTF_16LE)
    return String(bytes, Charsets.UTF_8)
}

@Composable
internal fun PlainReader(text: String) {
    val lines = remember(text) { text.replace("\r\n", "\n").split('\n') }
    LineReader(lines.map { listOf(CodeToken(it, CodeTokenRole.TEXT)) })
}

@Composable
private fun CodeReader(text: String, fileName: String) {
    val language = remember(fileName) { codeLanguageOf(fileName) ?: CodeLanguage.CLIKE }
    val lines by produceState<List<List<CodeToken>>?>(null, text, language) {
        value = withContext(Dispatchers.Default) {
            val highlighter = CodeHighlighter(language)
            text.replace("\r\n", "\n").split('\n').take(MAX_HIGHLIGHT_LINES).map { highlighter.highlight(it) }
        }
    }
    val value = lines
    if (value == null) PreviewLoadingState() else LineReader(value)
}

@Composable
private fun JsonReader(text: String, treeMode: Boolean, onToggle: () -> Unit) {
    val emptyTree = remember { TreeDocument(TreeNode("JSON")) }
    val tree by produceState(emptyTree, text) {
        value = withContext(Dispatchers.Default) { parseJsonTree(text) ?: emptyTree }
    }
    val pretty by produceState<String?>(null, text) {
        value = withContext(Dispatchers.Default) {
            if (text.length > MAX_PRETTY_JSON_CHARS) text
            else runCatching {
                com.cloud123.app.data.BackupValidation.depth(text, 64)
                val element: JsonElement = Json.parseToJsonElement(text)
                Json { prettyPrint = true; prettyPrintIndent = "  " }
                    .encodeToString(JsonElement.serializer(), element)
            }.getOrDefault(text)
        }
    }
    JsonReaderFrame(treeMode, onToggle) {
        if (treeMode) TreeReader(tree) else {
            val value = pretty
            if (value == null) PreviewLoadingState() else {
                val lines by produceState<List<List<CodeToken>>?>(null, value) {
                    this.value = withContext(Dispatchers.Default) {
                        val highlighter = CodeHighlighter(CodeLanguage.CLIKE)
                        value.replace("\r\n", "\n").split('\n').take(MAX_HIGHLIGHT_LINES).map { highlighter.highlight(it) }
                    }
                }
                val items = lines
                if (items == null) PreviewLoadingState() else LineReader(items)
            }
        }
    }
}

@Composable
internal fun JsonReaderFrame(treeMode: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ReaderToolbar(
            left = if (treeMode) "结构树" else "格式化源码",
            right = "切换${if (treeMode) "源码" else "结构"}",
            onClick = onToggle,
        )
        content()
    }
}

@Composable
private fun StructuredReader(text: String) {
    val doc by produceState<TreeDocument?>(null, text) {
        value = withContext(Dispatchers.Default) { structuredTreeOf(text, ReadingFormat.STRUCTURED) }
    }
    val tree = doc
    if (tree == null) PlainReader(text) else TreeReader(tree)
}

@Composable
private fun NfoReader(text: String) {
    val info by produceState<NfoInfo?>(null, text) {
        value = withContext(Dispatchers.Default) { parseNfo(text) }
    }
    val value = info
    if (value == null) {
        PlainReader(text)
        return
    }
    NfoContent(value)
}

@Composable
internal fun NfoContent(value: NfoInfo) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xs, bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(Space.md),
            ) {
                Text(
                    value.title.ifBlank { "NFO 影视信息" },
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (value.originalTitle.isNotBlank() && value.originalTitle != value.title) {
                    Text(
                        value.originalTitle,
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Row(
                    Modifier.padding(top = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (value.year.isNotBlank()) MetaChip(value.year)
                    if (value.rating.isNotBlank()) MetaChip("★ ${value.rating}")
                    if (value.runtime.isNotBlank()) MetaChip(value.runtime)
                }
            }
        }
        if (value.genres.isNotBlank()) {
            item { InfoLine("类型", value.genres) }
        }
        if (value.studio.isNotBlank()) item { InfoLine("制片公司", value.studio) }
        if (value.director.isNotBlank()) item { InfoLine("导演", value.director) }
        if (value.actors.isNotBlank()) item { InfoLine("演员", value.actors) }
        if (value.plot.isNotBlank()) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = Space.xs)) {
                    Text("简介", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    Text(
                        value.plot,
                        fontSize = FontSize.body,
                        lineHeight = 24.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Badge(
        containerColor = MiuixTheme.colorScheme.secondaryContainer,
        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    ) {
        Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, fontSize = 11.sp)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.sm))
            .background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = Space.md, vertical = 10.dp),
    ) {
        Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.width(68.dp))
        Text(value, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ReaderToolbar(left: String, right: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(left, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.weight(1f))
        TextButton(
            text = right,
            onClick = onClick,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
                disabledColor = Color.Transparent,
            ),
            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
            minWidth = 0.dp,
            minHeight = 34.dp,
        )
    }
}

@Composable
internal fun LineReader(lines: List<List<CodeToken>>) {
    val colors = syntaxColors()
    val numberWidth = remember(lines.size) {
        val digits = lines.size.toString().length.coerceAtLeast(2)
        (digits * 8 + 18).dp
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.xxl, top = 2.dp),
    ) {
        itemsIndexed(lines) { index, tokens ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.xs),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "${index + 1}",
                    fontSize = 11.sp,
                    lineHeight = 20.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.7f),
                    modifier = Modifier.width(numberWidth),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
                Spacer(Modifier.width(Space.xs))
                Text(
                    text = annotatedTokens(tokens, colors),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private data class SyntaxColors(
    val keyword: androidx.compose.ui.graphics.Color,
    val type: androidx.compose.ui.graphics.Color,
    val string: androidx.compose.ui.graphics.Color,
    val comment: androidx.compose.ui.graphics.Color,
    val number: androidx.compose.ui.graphics.Color,
    val function: androidx.compose.ui.graphics.Color,
    val annotation: androidx.compose.ui.graphics.Color,
    val punct: androidx.compose.ui.graphics.Color,
    val text: androidx.compose.ui.graphics.Color,
)

@Composable
private fun syntaxColors(): SyntaxColors {
    val scheme = MiuixTheme.colorScheme
    return SyntaxColors(
        keyword = scheme.error, type = scheme.onTertiaryContainer,
        string = scheme.primary, comment = scheme.onSurfaceVariantSummary,
        number = scheme.primary, function = scheme.primaryVariant,
        annotation = scheme.error, punct = scheme.onSurfaceSecondary, text = scheme.onSurface,
    )
}

private fun annotatedTokens(tokens: List<CodeToken>, colors: SyntaxColors): AnnotatedString = buildAnnotatedString {
    tokens.forEach { token ->
        val color = when (token.role) {
            CodeTokenRole.KEYWORD -> colors.keyword
            CodeTokenRole.TYPE -> colors.type
            CodeTokenRole.STRING -> colors.string
            CodeTokenRole.COMMENT -> colors.comment
            CodeTokenRole.NUMBER -> colors.number
            CodeTokenRole.FUNCTION -> colors.function
            CodeTokenRole.ANNOTATION -> colors.annotation
            CodeTokenRole.PUNCT -> colors.punct
            CodeTokenRole.TEXT -> colors.text
        }
        pushStyle(
            SpanStyle(
                color = color,
                fontWeight = if (token.role == CodeTokenRole.KEYWORD) FontWeight.Medium else FontWeight.Normal,
                fontStyle = if (token.role == CodeTokenRole.COMMENT) FontStyle.Italic else FontStyle.Normal,
            ),
        )
        append(token.text)
        pop()
    }
}

@Composable
private fun MarkdownReader(text: String) {
    val blocks by produceState<List<MarkdownBlock>?>(null, text) {
        value = withContext(Dispatchers.Default) { parseMarkdown(text) }
    }
    val value = blocks
    if (value == null) {
        PreviewLoadingState()
        return
    }
    MarkdownContent(value)
}

@Composable
internal fun MarkdownContent(value: List<MarkdownBlock>) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.xs, bottom = Space.xxl),
    ) {
        items(value) { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    text = markdownInline(block.text),
                    fontSize = when (block.level) {
                        1 -> 26.sp
                        2 -> 22.sp
                        3 -> 19.sp
                        else -> 16.sp
                    },
                    lineHeight = when (block.level) {
                        1 -> 34.sp
                        2 -> 30.sp
                        3 -> 27.sp
                        else -> 24.sp
                    },
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = if (block.level <= 2) 14.dp else 10.dp, bottom = 4.dp),
                )
                is MarkdownBlock.Paragraph -> Text(
                    text = markdownInline(block.text),
                    fontSize = FontSize.body,
                    lineHeight = 26.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                is MarkdownBlock.Quote -> Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(vertical = 5.dp),
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    )
                    Text(
                        text = markdownInline(block.text),
                        fontSize = FontSize.sub,
                        lineHeight = 23.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = Space.sm, top = 3.dp, bottom = 3.dp),
                    )
                }
                is MarkdownBlock.ListItem -> Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = (block.depth * 16).dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        when {
                            block.checked == true -> "☑"
                            block.checked == false -> "☐"
                            block.ordered -> "${block.number}."
                            else -> "•"
                        },
                        fontSize = FontSize.body,
                        color = if (block.checked == true) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.width(24.dp),
                    )
                    Text(
                        text = markdownInline(block.text),
                        fontSize = FontSize.body,
                        lineHeight = 25.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        textDecoration = if (block.checked == true) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                }
                is MarkdownBlock.Code -> MarkdownCode(block)
                is MarkdownBlock.Divider -> HorizontalDivider(
                    Modifier.padding(vertical = Space.sm),
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                is MarkdownBlock.Table -> MarkdownTable(block)
            }
        }
    }
}

@Composable
private fun MarkdownCode(block: MarkdownBlock.Code) {
    val colors = syntaxColors()
    val language = remember(block.language) {
        when (block.language.lowercase()) {
            "kt", "kotlin", "kts" -> CodeLanguage.CLIKE
            "py", "python" -> CodeLanguage.PYTHON
            "sh", "bash", "shell", "zsh" -> CodeLanguage.SHELL
            "js", "javascript", "ts", "typescript", "java", "c", "cpp", "go", "rust" -> CodeLanguage.CLIKE
            "json" -> CodeLanguage.CLIKE
            "sql" -> CodeLanguage.SQL
            "css", "scss" -> CodeLanguage.CSS
            "html", "xml" -> CodeLanguage.MARKUP
            "yaml", "yml", "toml", "ini" -> CodeLanguage.CONFIG
            else -> CodeLanguage.CLIKE
        }
    }
    val lines = remember(block.code, language) {
        val highlighter = CodeHighlighter(language)
        block.code.split('\n').map { highlighter.highlight(it) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.sm))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .padding(horizontal = Space.sm, vertical = Space.xs),
    ) {
        if (block.language.isNotBlank()) {
            Text(
                block.language,
                fontSize = 10.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            lines.forEach { tokens ->
                Text(
                    text = annotatedTokens(tokens, colors),
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    fontFamily = FontFamily.Monospace,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun MarkdownTable(block: MarkdownBlock.Table) {
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .horizontalScroll(scroll),
    ) {
        Row(Modifier.background(MiuixTheme.colorScheme.secondaryContainer)) {
            block.header.forEach { cell ->
                Text(
                    markdownInline(cell),
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.width(130.dp).padding(8.dp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        block.rows.forEach { row ->
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            Row {
                for (index in block.header.indices) {
                    Text(
                        markdownInline(row.getOrElse(index) { "" }),
                        fontSize = FontSize.caption,
                        lineHeight = 19.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.width(130.dp).padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeReader(document: TreeDocument) {
    val expanded = remember(document) { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(document) {
        expanded.clear()
        if (document.total <= 400) {
            // 小树默认展开两层。
            expandToDepth(document.root, "", expanded, 1)
        } else {
            expanded["root"] = true
        }
    }
    TreeContent(document, expanded)
}

@Composable
internal fun TreeContent(document: TreeDocument, expanded: MutableMap<String, Boolean>) {
    val rows = buildList {
        flattenTree(document.root, "", 0, expanded, this)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = Space.xxl),
    ) {
        items(rows) { row ->
            val node = row.node
            val hasChildren = node.children.isNotEmpty()
            val open = expanded[row.path] == true
            Button(
                onClick = {
                    expanded[row.path] = !open
                },
                modifier = Modifier.fillMaxWidth() ,
                enabled = hasChildren,
                colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                insideMargin = PaddingValues(start = (10 + row.depth * 14).dp, end = Space.md, top = 3.dp, bottom = 3.dp),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Text(
                    text = if (!hasChildren) " " else if (open) "▾" else "▸",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.width(16.dp),
                )
                Text(
                    text = node.label,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (hasChildren) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (node.value.isNotBlank() && !hasChildren) {
                    Text(
                        text = " = ",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                    Text(
                        text = node.value,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        color = treeValueColor(node.type),
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (hasChildren) {
                    Text(
                        text = if (node.type == TreeValueType.ARRAY) "[${node.children.size}]" else "{${node.children.size}}",
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(start = Space.xs),
                    )
                }
            }
        }
        if (document.truncated) {
            item {
                Text(
                    "节点过多，仅显示前 ${document.total.coerceAtMost(3000)} 个。",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(Space.md),
                )
            }
        }
    }
}

private data class TreeRow(val node: TreeNode, val path: String, val depth: Int)

private fun flattenTree(
    node: TreeNode,
    path: String,
    depth: Int,
    expanded: Map<String, Boolean>,
    out: MutableList<TreeRow>,
) {
    if (out.size >= 3000) return
    out += TreeRow(node, path, depth)
    if (expanded[path] != true) return
    node.children.forEachIndexed { index, child ->
        flattenTree(child, "$path/$index", depth + 1, expanded, out)
    }
}

internal fun expandToDepth(node: TreeNode, path: String, expanded: MutableMap<String, Boolean>, depth: Int) {
    if (depth < 0 || node.children.isEmpty()) return
    expanded[path] = true
    node.children.forEachIndexed { index, child ->
        expandToDepth(child, "$path/$index", expanded, depth - 1)
    }
}

@Composable
private fun treeValueColor(type: TreeValueType) = when (type) {
    TreeValueType.STRING -> MiuixTheme.colorScheme.primary
    TreeValueType.NUMBER -> MiuixTheme.colorScheme.primary
    TreeValueType.BOOLEAN -> MiuixTheme.colorScheme.error
    TreeValueType.NULL -> MiuixTheme.colorScheme.onSurfaceVariantActions
    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

@Composable
internal fun markdownInline(text: String): AnnotatedString {
    val primary = MiuixTheme.colorScheme.primary
    val textColor = MiuixTheme.colorScheme.onSurface
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val codeBg = MiuixTheme.colorScheme.secondaryContainer
    return buildAnnotatedString {
        var i = 0
        fun appendPlain(value: String) {
            if (value.isNotEmpty()) append(value)
        }
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = textColor))
                        append(text.substring(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        appendPlain("**")
                        i += 2
                    }
                }
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = secondary))
                        append(text.substring(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        appendPlain("~~")
                        i += 2
                    }
                }
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg,
                                color = primary,
                            ),
                        )
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        appendPlain("`")
                        i++
                    }
                }
                text[i] == '[' -> {
                    val labelEnd = text.indexOf(']', i + 1)
                    if (labelEnd > i && labelEnd + 1 < text.length && text[labelEnd + 1] == '(') {
                        val urlEnd = text.indexOf(')', labelEnd + 2)
                        if (urlEnd > labelEnd) {
                            pushStyle(SpanStyle(color = primary, textDecoration = TextDecoration.Underline))
                            append(text.substring(i + 1, labelEnd))
                            pop()
                            i = urlEnd + 1
                            continue
                        }
                    }
                    appendPlain("[")
                    i++
                }
                text[i] == '*' || text[i] == '_' -> {
                    val marker = text[i]
                    val end = text.indexOf(marker, i + 1)
                    if (end > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic, color = textColor))
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        appendPlain(marker.toString())
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}

@Composable
private fun PreviewLoadingState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.size(26.dp),
            strokeWidth = 2.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
            size = 26.dp,
        )
    }
}

@Composable
private fun PreviewErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            TextButton(
                text = "重试",
                onClick = onRetry,
                modifier = Modifier.padding(top = Space.md),
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.primary,
                    disabledColor = Color.Transparent,
                ),
                insideMargin = PaddingValues(horizontal = Space.lg, vertical = 8.dp),
                minWidth = 0.dp,
                minHeight = 34.dp,
            )
        }
    }
}

@Composable
internal fun ReadingContent(
    file: PanFile,
    format: ReadingFormat,
    content: String?,
    error: String,
    treeMode: Boolean,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onDownload: (() -> Unit)?,
) {
    ReadingFrame(file, format, onClose, onDownload) {
        when {
            error.isNotEmpty() -> PreviewErrorState(error, onRetry)
            content == null -> PreviewLoadingState()
            format == ReadingFormat.MARKDOWN -> MarkdownReader(content)
            format == ReadingFormat.JSON -> JsonReader(content, treeMode, onToggle)
            format == ReadingFormat.STRUCTURED -> StructuredReader(content)
            format == ReadingFormat.NFO -> NfoReader(content)
            format == ReadingFormat.CODE -> CodeReader(content, file.name)
            else -> PlainReader(content)
        }
    }
}

@Composable
internal fun ReadingFrame(
    file: PanFile,
    format: ReadingFormat,
    onClose: () -> Unit,
    onDownload: (() -> Unit)?,
    body: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        PreviewTopBar(
            file = file,
            onClose = onClose,
            subtitle = buildString {
                append(format.label)
                if (file.size > 0) append(" · ").append(formatSize(file.size))
            },
            onDownload = onDownload,
        )
        body()
    }
}
