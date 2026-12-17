package com.cloud123.app.ui.preview

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cloud123.app.AppGraph
import com.cloud123.app.data.MediaSourceRepository
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.filePreviewImageUrl
import com.cloud123.app.ui.components.fileImageCacheKey

/**
 * 图片画廊：当前目录内全部图片组成横向画廊，左右滑动切换；
 * 单张支持双指缩放 / 拖动 / 双击 2.5x，单击切换顶栏与计数显隐。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImagePreviewDialog(
    file: PanFile,
    siblings: List<PanFile> = emptyList(),
    onClose: () -> Unit,
    onDownload: ((PanFile) -> Unit)? = null,
) {
    val images = remember(file.id, siblings) {
        val list = siblings.filter {
            !it.isFolder && fileCategoryOf(it.name) == FileCategory.IMAGE
        }.toMutableList()
        if (list.none { it.id == file.id }) list.add(0, file)
        list
    }
    val initial = images.indexOfFirst { it.id == file.id }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initial) { images.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val current = images.getOrNull(pagerState.currentPage) ?: file
    var motion by remember(current.id) { mutableStateOf(false) }
    var original by remember(current.id) { mutableStateOf(false) }
    LaunchedEffect(current.id) { zoomed = false }

    FullScreenLayer(onClose = onClose) {
        ImageContent(
            current = current,
            motion = motion,
            original = original,
            chromeVisible = chromeVisible,
            index = pagerState.currentPage,
            count = images.size,
            onClose = onClose,
            onDownload = onDownload,
            onMotion = { motion = !motion },
            onOriginal = { original = !original },
            image = {
                if (motion) {
                    LivePhotoStage(current, onClose = { motion = false })
                } else HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    ImageSlide(
                        file = images[page],
                        original = original && page == pagerState.currentPage,
                        onTap = { chromeVisible = !chromeVisible },
                        onZoomChanged = { if (page == pagerState.currentPage) zoomed = it },
                    )
                }
            },
        )
    }
}

@Composable
private fun CircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp),
        backgroundColor = MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.4f),
    ) {
        content()
    }
}

private fun fittedImagePanBounds(imageSize: IntSize, containerSize: IntSize, scale: Float): Offset {
    if (imageSize.width <= 0 || imageSize.height <= 0 || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val fitScale = minOf(
        containerSize.width.toFloat() / imageSize.width,
        containerSize.height.toFloat() / imageSize.height,
    )
    val fittedWidth = imageSize.width * fitScale * scale
    val fittedHeight = imageSize.height * fitScale * scale
    return Offset(
        x = ((fittedWidth - containerSize.width) / 2f).coerceAtLeast(0f),
        y = ((fittedHeight - containerSize.height) / 2f).coerceAtLeast(0f),
    )
}

private fun boundedImageOffset(offset: Offset, bounds: Offset): Offset = Offset(
    x = offset.x.coerceIn(-bounds.x, bounds.x),
    y = offset.y.coerceIn(-bounds.y, bounds.y),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImageSlide(
    file: PanFile,
    original: Boolean,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    var url by remember(file.id, original) { mutableStateOf<String?>(if (!original) filePreviewImageUrl(file) else null) }
    var resolving by remember(file.id, original) { mutableStateOf(false) }
    var resolutionError by remember(file.id, original) { mutableStateOf("") }
    var resolveAttempt by remember(file.id, original) { mutableIntStateOf(0) }
    LaunchedEffect(file.id, file.downloadUrl, original, resolveAttempt) {
        resolving = true
        resolutionError = ""
        if (resolveAttempt > 0) url = null
        try {
            url = if (original || filePreviewImageUrl(file) == null) {
                file.downloadUrl.takeIf { resolveAttempt == 0 && MediaSourceRepository.isDirectMediaUrl(it) } ?: MediaSourceRepository.downloadInfo(file)
            } else if (resolveAttempt == 0) filePreviewImageUrl(file) else {
                filePreviewImageUrl(file.copy(downloadUrl = MediaSourceRepository.downloadInfo(file)))
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { resolutionError = e.message ?: "无法读取图片地址" }
        finally { resolving = false }
    }
    val context = LocalContext.current
    var scale by remember(file.id) { mutableFloatStateOf(1f) }
    var offset by remember(file.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(file.id) { mutableStateOf(IntSize.Zero) }
    var imageSize by remember(file.id) { mutableStateOf(IntSize.Zero) }
    var attempt by remember(file.id) { mutableIntStateOf(0) }
    LaunchedEffect(scale) { onZoomChanged(scale > 1.01f) }

    if (url == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (resolving) CircularProgressIndicator(
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
            )
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(resolutionError.ifEmpty { "无法预览该图片" }, color = MiuixTheme.colorScheme.onPrimary)
                TextButton(
                    text = "重试",
                    onClick = { resolveAttempt++ },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
        return
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 6f)
        scale = next
        offset = if (next <= 1f) Offset.Zero else boundedImageOffset(
            offset + panChange,
            fittedImagePanBounds(imageSize, containerSize, next),
        )
    }
    val cacheKey = fileImageCacheKey(
        file = file,
        widthPx = if (original) 0 else 1920,
        original = original,
        attempt = attempt,
    )
    val model = remember(
        file.id, file.name, file.etag, file.size, file.modifiedAt, file.thumbnail,
        original, url, attempt, cacheKey,
    ) {
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .addHeader("Accept", "*/*")
            .addHeader("Referer", "https://www.123pan.com/")
            .addHeader("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
            .build()
    }

    SubcomposeAsyncImage(
        model = model,
        contentDescription = file.name,
        contentScale = ContentScale.Fit,
        loading = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    strokeWidth = 2.5.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                )
            }
        },
        onSuccess = { state ->
            val drawable = state.result.drawable
            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                val size = IntSize(drawable.intrinsicWidth, drawable.intrinsicHeight)
                imageSize = size
                offset = boundedImageOffset(offset, fittedImagePanBounds(size, containerSize, scale))
            }
        },
        error = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("图片加载失败", color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f))
                    TextButton(
                        text = "重试",
                        onClick = { attempt += 1; resolveAttempt += 1 },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                containerSize = it
                offset = boundedImageOffset(offset, fittedImagePanBounds(imageSize, it, scale))
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y,
            )
            .transformable(state = transformState, canPan = { scale > 1f })
            .pointerInput(file.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            },
    )
}

/** 只在用户点击“动态”后创建播放器；离开图片/页面释放，切后台暂停，不替换现有内核。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun LivePhotoStage(file: PanFile, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var url by remember(file.id) { mutableStateOf("") }
    var error by remember(file.id) { mutableStateOf("") }
    var attempt by remember(file.id) { mutableIntStateOf(0) }
    LaunchedEffect(file.id, attempt) {
        url = ""; error = ""
        try {
            url = if (attempt == 0 && MediaSourceRepository.isDirectMediaUrl(file.liveLink)) file.liveLink else AppGraph.files.livePhotoLink(file.id)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "动态照片加载失败" }
    }
    val player = remember(url, attempt) {
        if (url.isEmpty()) null else ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(AppGraph.http)
                .setDefaultRequestProperties(DeviceIdentity.headers() + mapOf("Referer" to "https://www.123pan.com/"))))
            .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(url)); prepare(); playWhenReady = true
            }
    }
    DisposableEffect(player, owner) {
        val listener = object : Player.Listener {
            override fun onPlayerError(failure: PlaybackException) { error = failure.localizedMessage ?: "动态照片播放失败" }
        }
        player?.addListener(listener)
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player?.pause() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); player?.removeListener(listener); player?.release() }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (player != null && error.isEmpty()) AndroidView(
            factory = { PlayerView(it).apply { useController = false } },
            update = { it.player = player },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        ) else if (error.isEmpty()) CircularProgressIndicator(
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
        )
        if (error.isNotEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, color = MiuixTheme.colorScheme.onPrimary)
            TextButton(
                text = "重试",
                onClick = { attempt++ },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "查看静态图片",
                onClick = onClose,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        if (player != null && error.isEmpty()) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp)) {
            TextButton(
                text = "声音开/关",
                onClick = { player.volume = if (player.volume == 0f) 1f else 0f },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "播放/暂停",
                onClick = { if (player.isPlaying) player.pause() else player.play() },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
    }
}

@Composable
internal fun ImageContent(
    current: PanFile,
    motion: Boolean,
    original: Boolean,
    chromeVisible: Boolean,
    index: Int,
    count: Int,
    onClose: () -> Unit,
    onDownload: ((PanFile) -> Unit)?,
    onMotion: () -> Unit,
    onOriginal: () -> Unit,
    image: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 1f))) {
        image()

        if (chromeVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleButton(onClick = onClose) {
                    Icon(
                        imageVector = MiuixSymbols.close1,
                        contentDescription = "关闭",
                        tint = MiuixTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = current.name,
                    color = MiuixTheme.colorScheme.onPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (current.liveSize > 0) {
                    TextButton(
                        text = if (motion) "静态" else "动态",
                        onClick = onMotion,
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
                if (!motion) TextButton(
                    text = if (original) "适配图" else "原图",
                    onClick = onOriginal,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                if (onDownload != null) {
                    Spacer(Modifier.width(10.dp))
                    CircleButton(onClick = { onDownload(current) }) {
                        Icon(
                            imageVector = MiuixSymbols.download,
                            contentDescription = "下载",
                            tint = MiuixTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        if (chromeVisible && count > 1) {
            Text(
                text = "${index + 1} / ${count}",
                color = MiuixTheme.colorScheme.onPrimary,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}
