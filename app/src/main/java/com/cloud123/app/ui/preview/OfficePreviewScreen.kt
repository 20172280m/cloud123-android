package com.cloud123.app.ui.preview

import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TabRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private const val XLSX_CELL_WIDTH = 108
private const val XLSX_ROW_HEADER_WIDTH = 44

@Composable
fun OfficeDocumentPreviewDialog(
    file: PanFile,
    onClose: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val extension = remember(file.name) { fileExtOf(file.name) }
    var document by remember(file.id) { mutableStateOf<OfficeDocument?>(null) }
    var error by remember(file.id) { mutableStateOf("") }
    var retry by remember(file.id) { mutableIntStateOf(0) }

    LaunchedEffect(file.id, retry) {
        document = null
        error = ""
        runCatching {
            val url = resolvePreviewUrl(file)
            parseOfficeDocument(url, extension)
        }.onSuccess { document = it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.message ?: "文档解析失败" }
    }

    FullScreenLayer(onClose = onClose) {
        OfficeContent(
            file = file,
            extension = extension,
            document = document,
            error = error,
            onRetry = { retry++ },
            onClose = onClose,
            onDownload = onDownload,
        )
    }
}

@Composable
private fun DocxReader(document: OfficeDocument.Docx) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.xs, bottom = Space.xxl),
    ) {
        items(document.blocks) { block ->
            when (block) {
                is DocxBlock.Paragraph -> {
                    if (block.text.isNotBlank()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = if (block.headingLevel > 0) 7.dp else 3.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (block.bullet) {
                                Text(
                                    "•",
                                    fontSize = FontSize.body,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.width(18.dp),
                                )
                            }
                            Text(
                                text = docxRuns(block),
                                fontSize = when (block.headingLevel) {
                                    1 -> 24.sp
                                    2 -> 20.sp
                                    3 -> 17.sp
                                    else -> FontSize.body
                                },
                                lineHeight = when (block.headingLevel) {
                                    1 -> 32.sp
                                    2 -> 28.sp
                                    3 -> 25.sp
                                    else -> 26.sp
                                },
                                fontWeight = if (block.headingLevel > 0) FontWeight.Bold else FontWeight.Normal,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                is DocxBlock.Table -> DocxTableBlock(block)
            }
        }
        if (document.truncated) {
            item {
                Text(
                    "文档较长，仅显示前 ${document.blocks.size} 个段落 / 表格。",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(vertical = Space.md),
                )
            }
        }
    }
}

@Composable
private fun docxRuns(block: DocxBlock.Paragraph): AnnotatedString = buildAnnotatedString {
    if (block.runs.isEmpty()) {
        append(block.text)
        return@buildAnnotatedString
    }
    block.runs.forEach { run ->
        pushStyle(
            SpanStyle(
                fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
            ),
        )
        append(run.text)
        pop()
    }
}

@Composable
private fun DocxTableBlock(block: DocxBlock.Table) {
    val scroll = rememberScrollState()
    val columns = block.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.xs)
            .clip(RoundedCornerShape(Radius.sm))
            .background(MiuixTheme.colorScheme.surface)
            .horizontalScroll(scroll),
    ) {
        block.rows.forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            Row {
                for (index in 0 until columns) {
                    Text(
                        row.getOrElse(index) { "" },
                        fontSize = FontSize.caption,
                        lineHeight = 18.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .width(130.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun XlsxReader(document: OfficeDocument.Xlsx) {
    if (document.sheets.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("工作簿中没有可显示的工作表", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        return
    }
    var selected by remember(document) { mutableIntStateOf(0) }
    val safeIndex = selected.coerceIn(0, document.sheets.lastIndex)
    val sheet = document.sheets[safeIndex]
    Column(Modifier.fillMaxSize()) {
        TabRow(
            tabs = document.sheets.map { it.name },
            selectedTabIndex = safeIndex,
            modifier = Modifier.padding(horizontal = Space.md, vertical = 6.dp),
            maxWidth = 180.dp,
            onTabSelected = { selected = it },
        )
        val columns = (sheet.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val tableWidth = (XLSX_ROW_HEADER_WIDTH + XLSX_CELL_WIDTH * columns).dp
        Row(
            Modifier
                .fillMaxSize()
                .horizontalScroll(rememberScrollState()),
        ) {
            LazyColumn(Modifier.width(tableWidth).fillMaxHeight()) {
                item {
                    Row(Modifier.background(MiuixTheme.colorScheme.secondaryContainer)) {
                        TableCell("", XLSX_ROW_HEADER_WIDTH, header = true)
                        for (column in 0 until columns) {
                            TableCell(columnName(column), XLSX_CELL_WIDTH, header = true)
                        }
                    }
                }
                itemsIndexed(sheet.rows) { index, row ->
                    Row(Modifier.background(if (index % 2 == 0) MiuixTheme.colorScheme.surface else MiuixTheme.colorScheme.background)) {
                        TableCell("${index + 1}", XLSX_ROW_HEADER_WIDTH, header = true)
                        for (column in 0 until columns) {
                            TableCell(row.getOrElse(column) { "" }, XLSX_CELL_WIDTH)
                        }
                    }
                }
                if (document.truncated) {
                    item {
                        Text(
                            "表格较长，仅显示每个工作表的前 ${sheet.rows.size} 行 / $columns 列。",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.padding(Space.md),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(text: String, width: Int, header: Boolean = false) {
    Text(
        text = text,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = if (header) FontWeight.Medium else FontWeight.Normal,
        color = if (header) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    )
}

private fun columnName(index: Int): String {
    var value = index
    val out = StringBuilder()
    while (value >= 0) {
        out.append(('A' + value % 26))
        value = value / 26 - 1
    }
    return out.reverse().toString()
}

@Composable
private fun PptxReader(document: OfficeDocument.Pptx) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xs, bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        items(document.slides) { slide ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(Space.md),
            ) {
                Text(
                    "${slide.index}",
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Text(
                    slide.title,
                    fontSize = 18.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp),
                )
                slide.lines.forEach { line ->
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                        Text("•", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(14.dp))
                        Text(
                            line,
                            fontSize = FontSize.sub,
                            lineHeight = 22.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (document.truncated) {
            item {
                Text(
                    "幻灯片较多，仅显示前 ${document.slides.size} 页。",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(Space.md),
                )
            }
        }
    }
}

@Composable
private fun OfficeError(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            Spacer(Modifier.height(Space.sm))
            TextButton(
                text = "重试",
                onClick = onRetry,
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
internal fun OfficeContent(
    file: PanFile,
    extension: String,
    document: OfficeDocument?,
    error: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onDownload: (() -> Unit)?,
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
                append(
                    when (extension) {
                        "docx" -> "Word 文档"
                        "xlsx" -> "Excel 工作表"
                        "pptx" -> "PowerPoint 幻灯片"
                        else -> "Office 文档"
                    },
                )
                if (file.size > 0) append(" · ").append(formatSize(file.size))
            },
            onDownload = onDownload,
        )
        when {
            error.isNotEmpty() -> OfficeError(error, onRetry)
            document == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = 26.dp,
                )
            }
            else -> when (val value = document) {
                is OfficeDocument.Docx -> DocxReader(value)
                is OfficeDocument.Xlsx -> XlsxReader(value)
                is OfficeDocument.Pptx -> PptxReader(value)
            }
        }
    }
}
