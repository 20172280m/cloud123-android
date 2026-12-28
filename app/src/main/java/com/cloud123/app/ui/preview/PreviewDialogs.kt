package com.cloud123.app.ui.preview

import java.io.InputStream
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.FullScreenLayer
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

internal const val MAX_TEXT_BYTES = 20 * 1024 * 1024
private const val MAX_PDF_PAGES = 24

internal suspend fun resolvePreviewUrl(file: PanFile): String =
    file.downloadUrl.takeIf(com.cloud123.app.data.MediaSourceRepository::isDirectMediaUrl)
        ?: com.cloud123.app.data.MediaSourceRepository.downloadInfo(file)

internal fun Request.Builder.cloudHeaders(): Request.Builder {
    val headers = DeviceIdentity.headers()
    return header("User-Agent", headers.getValue("user-agent"))
        .header("Referer", "https://www.123pan.com/")
        .header("Accept", "*/*")
}

private suspend fun <T> readPreviewStream(
    url: String,
    maxBytes: Long,
    read: (InputStream, () -> Unit) -> T,
): T {
    require(maxBytes in 1..80L * 1024 * 1024)
    val request = Request.Builder().url(url).cloudHeaders().build()
    return CancellableHttp.use(AppGraph.http.newCall(request)) { response, job ->
        check(response.isSuccessful) { "下载失败（HTTP ${response.code}）" }
        val body = response.body ?: error("文件内容为空")
        require(body.contentLength() <= maxBytes) { "文件过大，暂时无法内置预览" }
        body.byteStream().use { input -> read(input) { job.ensureActive() } }
    }
}

internal suspend fun downloadUrlBytes(url: String, maxBytes: Long): ByteArray =
    readPreviewStream(url, maxBytes) { input, checkActive -> BoundedInput.read(input, maxBytes, checkActive) }

internal suspend fun downloadPreviewBytes(file: PanFile, maxBytes: Long = MAX_TEXT_BYTES.toLong()): ByteArray =
    downloadUrlBytes(resolvePreviewUrl(file), maxBytes)

@Composable
fun TextPreviewDialog(
    file: PanFile,
    onClose: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    ReadingPreviewDialog(file = file, onClose = onClose, onDownload = onDownload)
}

@Composable
fun PdfPreviewDialog(file: PanFile, onClose: () -> Unit, onDownload: (() -> Unit)? = null) {
    var retryToken by remember(file.id) { mutableIntStateOf(0) }
    var pages by remember(file.id) { mutableStateOf<List<Bitmap>?>(null) }
    var error by remember(file.id) { mutableStateOf("") }
    var truncated by remember(file.id) { mutableStateOf(false) }
    val owner = remember(file.id, retryToken) { PdfBitmapOwner() }
    androidx.compose.runtime.DisposableEffect(owner) {
        onDispose {
            pages = null
            owner.close()
        }
    }
    LaunchedEffect(file.id, retryToken) {
        pages = null
        error = ""
        truncated = false
        try {
            val result = withContext(Dispatchers.IO) {
                val maxBytes = 80L * 1024 * 1024
                val cache = File.createTempFile("pdf-preview-", ".pdf", AppGraph.appContext.cacheDir)
                try {
                    readPreviewStream(resolvePreviewUrl(file), maxBytes) { input, checkActive ->
                        cache.outputStream().use { output -> BoundedInput.copy(input, output, maxBytes, checkActive) }
                    }
                    ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            val count = minOf(renderer.pageCount, MAX_PDF_PAGES)
                            val output = mutableListOf<Bitmap>()
                            var used = 0L
                            for (index in 0 until count) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                renderer.openPage(index).use { page ->
                                    val size = PdfRenderPlan.size(page.width, page.height)
                                    if (used + size.bytes <= PdfRenderPlan.MAX_TOTAL_BYTES) {
                                        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                                        owner.render(bitmap) {
                                            bitmap.eraseColor(AndroidColor.WHITE)
                                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        }
                                        output += bitmap
                                        used += size.bytes
                                    }
                                }
                                if (output.size != index + 1) break
                            }
                            output to (renderer.pageCount > output.size)
                        }
                    }
                } finally { cache.delete() }
            }
            owner.transferToUi()
            pages = result.first
            truncated = result.second
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (failure: Exception) { owner.close(); error = failure.userMessage("PDF 加载失败，请下载后查看") }
    }
    FullScreenLayer(onClose = onClose) {
        PdfContent(
            file = file,
            pages = pages,
            truncated = truncated,
            error = error,
            onClose = onClose,
            onRetry = { retryToken++ },
            onDownload = onDownload,
        )
    }
}

/** 所有权覆盖取消后的后台返回，避免未交付给 UI 的 Bitmap 泄漏。 */
private class PdfBitmapOwner {
    private var closed = false
    private var transferredToUi = false
    private val images = mutableListOf<Bitmap>()
    fun render(bitmap: Bitmap, draw: () -> Unit) {
        // 渲染期间只有后台线程持有当前页，关闭预览时主线程无需等待绘制。
        try {
            draw()
            synchronized(this) {
                if (closed) throw kotlinx.coroutines.CancellationException("PDF preview closed")
                images += bitmap
            }
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }
    @Synchronized fun transferToUi() {
        check(!closed) { "PDF preview closed before images were delivered" }
        transferredToUi = true
        images.clear()
    }
    @Synchronized fun close() {
        if (closed) return
        closed = true
        // UI-owned bitmaps may still be referenced by a recorded Compose draw pass.
        // Drop our references and let Bitmap's native allocation be reclaimed after UI release.
        if (!transferredToUi) images.forEach { if (!it.isRecycled) it.recycle() }
        images.clear()
    }
}

@Composable
fun OfficePreviewDialog(file: PanFile, onClose: () -> Unit, onDownload: () -> Unit) {
    if (com.cloud123.app.core.fileExtOf(file.name) in setOf("docx", "xlsx", "pptx")) {
        OfficeDocumentPreviewDialog(file = file, onClose = onClose, onDownload = onDownload)
    } else {
        LegacyOfficePreviewDialog(file = file, onClose = onClose, onDownload = onDownload)
    }
}

@Composable
private fun LegacyOfficePreviewDialog(file: PanFile, onClose: () -> Unit, onDownload: () -> Unit) {
    OverlayDialog(show = true, onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MiuixTheme.colorScheme.surface).padding(Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(58.dp).clip(RoundedCornerShape(Radius.md)).background(MiuixTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MiuixSymbols.file, null, modifier = Modifier.size(30.dp), tint = MiuixTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(Space.sm))
            Text(file.name, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.xs))
            Text(
                "Office 文档暂不支持内置预览，下载后可用 WPS / Office 打开。",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "关闭",
                    onClick = onClose,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                TextButton(
                    text = "下载文件",
                    onClick = {
                    onDownload()
                    onClose()
                },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@Composable
internal fun PreviewTopBar(
    file: PanFile,
    onClose: () -> Unit,
    subtitle: String = "预览",
    onDownload: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(Control.touch)) {
            Icon(MiuixSymbols.close1, "关闭", tint = MiuixTheme.colorScheme.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(file.name, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
        if (onDownload != null) {
            IconButton(onClick = onDownload, modifier = Modifier.size(Control.touch)) {
                Icon(MiuixSymbols.download, "下载", tint = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun PreviewLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                size = 26.dp,
            )
            Spacer(Modifier.height(Space.sm))
            Text("正在加载…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun PreviewError(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            Spacer(Modifier.height(Space.sm))
            TextButton(
                text = "重试",
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.lg, vertical = 8.dp),
                minWidth = 0.dp,
                minHeight = 34.dp,
            )
        }
    }
}

fun previewKindOf(file: PanFile): PreviewKind = when (fileCategoryOf(file.name)) {
    com.cloud123.app.core.FileCategory.IMAGE -> PreviewKind.IMAGE
    com.cloud123.app.core.FileCategory.AUDIO -> PreviewKind.AUDIO
    com.cloud123.app.core.FileCategory.PDF -> PreviewKind.PDF
    com.cloud123.app.core.FileCategory.TEXT,
    com.cloud123.app.core.FileCategory.CODE,
    com.cloud123.app.core.FileCategory.SUBTITLE,
    -> PreviewKind.TEXT
    com.cloud123.app.core.FileCategory.DOC,
    com.cloud123.app.core.FileCategory.SHEET,
    com.cloud123.app.core.FileCategory.SLIDE,
    -> PreviewKind.OFFICE
    com.cloud123.app.core.FileCategory.ARCHIVE -> PreviewKind.ARCHIVE
    else -> PreviewKind.NONE
}

enum class PreviewKind { IMAGE, AUDIO, PDF, TEXT, OFFICE, ARCHIVE, NONE }

@Composable
internal fun PdfContent(
    file: PanFile,
    pages: List<Bitmap>?,
    truncated: Boolean,
    error: String,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onDownload: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background).statusBarsPadding()) {
        PreviewTopBar(file, onClose, onDownload = onDownload)
        when {
            error.isNotEmpty() -> PreviewError(error, onRetry)
            pages == null -> PreviewLoading()
            else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (truncated) {
                    item {
                        Text(
                            "受页数及预览内存上限限制，仅显示前 ${pages.size} 页；下载后可查看完整 PDF。",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = Space.md),
                        )
                    }
                }
                itemsIndexed(pages) { index, bitmap ->
                    if (bitmap.isRecycled) return@itemsIndexed
                    Column(Modifier.fillMaxWidth().padding(horizontal = Space.xs)) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "第 ${index + 1} 页",
                            modifier = Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.onPrimary),
                            contentScale = ContentScale.FillWidth,
                        )
                        Text(
                            "${index + 1}",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
