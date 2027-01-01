package com.cloud123.app.ui.resource

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtImageDecoder
import com.cloud123.app.data.ExtImageLoader
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import java.io.File
import java.io.FileOutputStream

internal enum class ExtPhotoViewMode {
    GRID,
    GALLERY,
}

/** 剧照导出辅助工具（纯函数便于单测）。 */
internal object ExtPhotoExportHelper {
    fun mimeAndExtension(bytes: ByteArray?): Pair<String, String> {
        if (bytes == null || bytes.isEmpty()) return "image/jpeg" to "jpg"
        val mime = ExtImageDecoder.detectMimeType(bytes)
        val ext = when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
        return mime to ext
    }

    fun compressFormatFor(mime: String): Bitmap.CompressFormat = when (mime) {
        "image/png" -> Bitmap.CompressFormat.PNG
        "image/webp" -> Bitmap.CompressFormat.WEBP_LOSSY
        else -> Bitmap.CompressFormat.JPEG
    }
}

private suspend fun loadImageBitmap(
    context: Context,
    url: String,
    headers: Map<String, String>,
    useDirectLoader: Boolean = false,
): Bitmap? = withContext(Dispatchers.IO) {
    val req = buildDetailImageRequest(context, url, if (useDirectLoader) emptyMap() else headers, applyMirror = !useDirectLoader)
        .newBuilder()
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .build()
    val loader = if (useDirectLoader) com.cloud123.app.data.ExtDirectImageLoader.get(context) else ExtImageLoader.get(context)
    val res = runCatching { loader.execute(req) }.getOrNull()
    (res as? SuccessResult)?.drawable?.let { (it as? BitmapDrawable)?.bitmap }
}

private fun saveBitmapToSharedCache(context: Context, bitmap: Bitmap): Pair<Uri, String>? {
    val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
    val outFile = File(dir, "yunhe_still_${System.currentTimeMillis()}.png")
    FileOutputStream(outFile).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    return uri to "image/png"
}

private suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val fileName = "yunhe_still_${System.currentTimeMillis()}.jpg"
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/云合")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册条目")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) error("图片编码失败")
                } ?: error("无法写入相册")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (err: Exception) {
                resolver.delete(uri, null, null)
                throw err
            }
            "已保存到相册 Pictures/云合"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "云合").apply { mkdirs() }
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) error("图片编码失败")
            }
            "已保存到 ${outFile.absolutePath}"
        }
    }
}

/**
 * 全屏剧照浏览器（支持「多列网格墙」与「双指缩放/缩略图条大图浏览」切换，含保存相册、复制图片与系统分享）。
 */
@Composable
internal fun ExtPhotoBrowserOverlay(
    images: List<String>,
    initialIndex: Int,
    initialMode: ExtPhotoViewMode,
    refererResolver: (String) -> String,
    bottomClearance: androidx.compose.ui.unit.Dp = 0.dp,
    titlePrefix: String = "剧照",
    magnetMosaic: Boolean = false,
    useDirectLoader: Boolean = false,
    onDismiss: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val context = LocalContext.current
    if (magnetMosaic) {
        val window = LocalActivity.current?.window
        val view = LocalView.current
        if (window != null) DisposableEffect(window, view) {
            val bars = WindowCompat.getInsetsController(window, view)
            val restoreLight = bars.isAppearanceLightStatusBars
            bars.isAppearanceLightStatusBars = false
            onDispose { bars.isAppearanceLightStatusBars = restoreLight }
        }
    }
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    var mode by remember(initialMode, images.size) { mutableStateOf(initialMode) }
    var enteredFromGrid by remember(initialMode) { mutableStateOf(initialMode == ExtPhotoViewMode.GRID) }
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })
    val gridState = rememberLazyGridState()
    val thumbListState = rememberLazyListState()
    var exporting by remember { mutableStateOf(false) }

    val handleBack: () -> Unit = {
        if (mode == ExtPhotoViewMode.GALLERY && enteredFromGrid) {
            mode = ExtPhotoViewMode.GRID
        } else {
            onDismiss()
        }
    }
    BackHandler(onBack = handleBack)

    LaunchedEffect(pagerState.currentPage, mode) {
        if (mode == ExtPhotoViewMode.GALLERY && images.size > 1) {
            runCatching { thumbListState.animateScrollToItem(pagerState.currentPage) }
        }
    }

    fun withCurrentBitmap(action: suspend (Bitmap) -> Unit) {
        if (exporting) return
        val url = images.getOrNull(pagerState.currentPage) ?: return
        val headers = if (useDirectLoader) emptyMap() else ExtCatalogService.imageHeadersFor(refererResolver(url), url)
        exporting = true
        scope.launch {
            try {
                val bmp = loadImageBitmap(context, url, headers)
                if (bmp == null) {
                    onShowToast("图片尚未加载完成，请稍后重试")
                } else {
                    action(bmp)
                }
            } catch (err: Exception) {
                onShowToast(err.message ?: "操作失败")
            } finally {
                exporting = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0D12)),
    ) {
        when (mode) {
            ExtPhotoViewMode.GRID -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PhotoIconBtn(MiuixSymbols.chevronBackward, "返回", onClick = onDismiss)
                        Text(
                            text = "全部$titlePrefix (${images.size})",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val edge = 6.dp
                        val gap = 4.dp
                        val bottom = if (magnetMosaic) bottomClearance else bottomClearance + 24.dp
                        val mosaic = if (magnetMosaic) magnetGrid(
                            images.size, (maxWidth - edge * 2).value, (maxHeight - bottom).value, gap.value,
                        ) else null
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(mosaic?.columns ?: 3),
                            state = gridState,
                            modifier = Modifier.align(Alignment.TopCenter)
                                .widthIn(max = mosaic?.let { it.contentWidth.dp + edge * 2 } ?: maxWidth)
                                .fillMaxSize(),
                            contentPadding = PaddingValues(start = edge, end = edge, bottom = bottom),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            itemsIndexed(
                                images,
                                key = { idx, url -> "${idx}_$url" },
                                span = { idx, _ -> GridItemSpan(mosaic?.span(idx) ?: 1) },
                            ) { idx, url ->
                                val headers = remember(url, useDirectLoader) {
                                    if (useDirectLoader) emptyMap() else ExtCatalogService.imageHeadersFor(refererResolver(url), url)
                                }
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(mosaic?.ratio ?: 0.78f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .clickable {
                                            enteredFromGrid = true
                                            mode = ExtPhotoViewMode.GALLERY
                                            scope.launch { pagerState.scrollToPage(idx) }
                                        },
                                ) {
                                    AsyncImage(
                                        model = remember(url, headers) {
                                            buildDetailImageRequest(context, url, if (useDirectLoader) emptyMap() else headers, applyMirror = !useDirectLoader)
                                        },
                                        imageLoader = remember(url) {
                                            if (useDirectLoader) com.cloud123.app.data.ExtDirectImageLoader.get(context) else ExtImageLoader.get(context)
                                        },
                                        contentDescription = "$titlePrefix ${idx + 1}",
                                        contentScale = if (magnetMosaic) ContentScale.Fit else ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.Black.copy(alpha = 0.58f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text("${idx + 1}", color = Color.White, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ExtPhotoViewMode.GALLERY -> {
                var currentZoomed by remember { mutableStateOf(false) }
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PhotoIconBtn(MiuixSymbols.chevronBackward, "返回", onClick = handleBack)
                        Text(
                            text = "${pagerState.currentPage + 1} / ${images.size}",
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        )
                        if (exporting) {
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                            }
                        }
                        if (images.size > 1) {
                            PhotoIconBtn(MiuixSymbols.gridView, "网格预览") {
                                enteredFromGrid = true
                                mode = ExtPhotoViewMode.GRID
                            }
                        }
                        PhotoIconBtn(MiuixSymbols.download, "保存图片") {
                            withCurrentBitmap { bmp ->
                                saveBitmapToGallery(context, bmp)
                                    .onSuccess { onShowToast(it) }
                                    .onFailure { onShowToast("保存失败：${it.message}") }
                            }
                        }
                        PhotoIconBtn(MiuixSymbols.copy, "复制图片") {
                            withCurrentBitmap { bmp ->
                                val saved = withContext(Dispatchers.IO) { saveBitmapToSharedCache(context, bmp) }
                                if (saved != null) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newUri(context.contentResolver, titlePrefix, saved.first))
                                    onShowToast("已复制图片")
                                }
                            }
                        }
                        PhotoIconBtn(MiuixSymbols.share, "分享图片") {
                            withCurrentBitmap { bmp ->
                                val saved = withContext(Dispatchers.IO) { saveBitmapToSharedCache(context, bmp) }
                                if (saved != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = saved.second
                                        putExtra(Intent.EXTRA_STREAM, saved.first)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "分享$titlePrefix"))
                                }
                            }
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !currentZoomed,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { i ->
                        val url = images[i]
                        val headers = remember(url, useDirectLoader) {
                    if (useDirectLoader) emptyMap() else ExtCatalogService.imageHeadersFor(refererResolver(url), url)
                }
                        ZoomableGalleryImage(
                            url = url,
                            headers = headers,
                            contentDescription = "$titlePrefix ${i + 1}",
                            isActivePage = i == pagerState.currentPage,
                            onZoomStateChange = { zoomed ->
                                if (i == pagerState.currentPage) currentZoomed = zoomed
                            },
                            useDirectLoader = useDirectLoader,
                        )
                    }

                    if (images.size > 1) {
                        LazyRow(
                            state = thumbListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = Space.sm, end = Space.sm, top = 12.dp, bottom = bottomClearance + 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            lazyRowItemsIndexed(images, key = { idx, url -> "t_${idx}_$url" }) { idx, url ->
                                val selected = idx == pagerState.currentPage
                                val headers = remember(url, useDirectLoader) {
                                    if (useDirectLoader) emptyMap() else ExtCatalogService.imageHeadersFor(refererResolver(url), url)
                                }
                                AsyncImage(
                                    model = remember(url, headers) {
                                        buildDetailImageRequest(context, url, if (useDirectLoader) emptyMap() else headers, applyMirror = !useDirectLoader)
                                    },
                                    imageLoader = remember(url) {
                                        if (useDirectLoader) com.cloud123.app.data.ExtDirectImageLoader.get(context) else ExtImageLoader.get(context)
                                    },
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = if (selected) 58.dp else 48.dp, height = if (selected) 58.dp else 48.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(
                                            width = if (selected) 2.dp else 0.dp,
                                            color = if (selected) Color.White else Color.Transparent,
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                        .clickable {
                                            currentZoomed = false
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        },
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.navigationBarsPadding().height(bottomClearance + Space.md))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoIconBtn(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ZoomableGalleryImage(
    url: String,
    headers: Map<String, String>,
    contentDescription: String,
    isActivePage: Boolean,
    onZoomStateChange: (Boolean) -> Unit,
    useDirectLoader: Boolean = false,
) {
    val context = LocalContext.current
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            scale = 1f
            offset = Offset.Zero
        } else {
            onZoomStateChange(scale > 1.02f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(url) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.02f) {
                            scale = 1f
                            offset = Offset.Zero
                            onZoomStateChange(false)
                        } else {
                            scale = 2.4f
                            onZoomStateChange(true)
                        }
                    },
                )
            }
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (pointerCount >= 2 || scale > 1.02f) {
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            if (newScale > 1.02f) {
                                val maxX = (boxSize.width * (newScale - 1f)) / 2f
                                val maxY = (boxSize.height * (newScale - 1f)) / 2f
                                scale = newScale
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                                onZoomStateChange(true)
                                event.changes.forEach { if (it.pressed) it.consume() }
                            } else {
                                scale = 1f
                                offset = Offset.Zero
                                onZoomStateChange(false)
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = remember(url, headers) {
                buildDetailImageRequest(context, url, if (useDirectLoader) emptyMap() else headers, applyMirror = !useDirectLoader)
            },
            imageLoader = remember(url) {
                if (useDirectLoader) com.cloud123.app.data.ExtDirectImageLoader.get(context) else ExtImageLoader.get(context)
            },
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}
