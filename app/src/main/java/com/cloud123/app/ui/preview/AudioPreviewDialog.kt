package com.cloud123.app.ui.preview

import com.cloud123.app.ui.userMessage
import com.cloud123.app.data.AudioTags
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
import com.cloud123.app.ui.components.SeekSlider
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.util.UnstableApi
import com.cloud123.app.AppGraph
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.delay

/**
 * 纯音频预览：与鸿蒙 FileAudioStage 同口径的深色试听页。
 * 使用 Media3 + OkHttp 直连，支持播放 / 暂停、拖动进度、重试与下载。
 */
@Composable
fun AudioPreviewDialog(
    file: PanFile,
    onClose: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    var url by remember(file.id) { mutableStateOf<String?>(null) }
    var loading by remember(file.id) { mutableStateOf(true) }
    var error by remember(file.id) { mutableStateOf("") }
    var attempt by remember(file.id) { mutableStateOf(0) }

    LaunchedEffect(file.id, attempt) {
        loading = true
        error = ""
        url = null
        try {
            url = resolvePreviewUrl(file)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            error = e.userMessage("获取播放地址失败")
        } finally {
            loading = false
        }
    }

    FullScreenLayer(onClose = onClose) {
        AudioContent(
            file = file,
            onClose = onClose,
            onDownload = onDownload,
            stage = {
                when {
                    loading -> CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.align(Alignment.Center).size(36.dp),
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                        size = 36.dp,
                    )
                    error.isNotEmpty() -> Column(
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(error, color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                        TextButton(
                            text = "重试",
                            onClick = { attempt += 1 },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    url != null -> AudioStage(
                        url = url.orEmpty(),
                        file = file,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AudioStage(
    url: String,
    file: PanFile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var tags by remember(file.id, file.etag) { mutableStateOf(com.cloud123.app.data.AudioTags()) }
    LaunchedEffect(file.id, file.etag, url) { tags = com.cloud123.app.data.AudioTagRepository.read(file, url) }
    val player = remember(url) {
        val headers = DeviceIdentity.headers().toMutableMap().apply {
            put("Referer", "https://www.123pan.com/")
            put("Accept", "*/*")
        }
        val factory = OkHttpDataSource.Factory(AppGraph.http)
            .setDefaultRequestProperties(headers)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .build()
            .apply {
                setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
            }
    }
    var playing by remember(player) { mutableStateOf(false) }
    var buffering by remember(player) { mutableStateOf(false) }
    var ended by remember(player) { mutableStateOf(false) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var playerError by remember(player) { mutableStateOf("") }
    var dragging by remember(player) { mutableStateOf(false) }
    var dragValue by remember(player) { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) {
                    duration = player.duration.coerceAtLeast(0L)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.localizedMessage?.takeIf { it.isNotBlank() } ?: "播放失败"
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            if (!dragging) position = player.currentPosition.coerceAtLeast(0L)
            if (duration <= 0L && player.duration > 0L) duration = player.duration
            delay(400)
        }
    }

    AudioControls(
        file = file,
        tags = tags,
        duration = duration,
        position = position,
        dragging = dragging,
        dragValue = dragValue,
        playing = playing,
        buffering = buffering,
        playerError = playerError,
        onDrag = { dragging = true; dragValue = it },
        onFinish = {
            player.seekTo(dragValue.toLong())
            position = dragValue.toLong()
            dragging = false
        },
        onPlay = {
            if (ended) {
                player.seekTo(0)
                player.play()
            } else if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
            }
        },
        modifier = modifier,
    )
}

private fun formatAudioTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
internal fun AudioContent(
    file: PanFile,
    onClose: () -> Unit,
    onDownload: (() -> Unit)?,
    stage: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 1f))) {
        stage()

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(36.dp),
                backgroundColor = MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.4f),
            ) {
                Icon(
                    imageVector = MiuixSymbols.close1,
                    contentDescription = "关闭",
                    tint = MiuixTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = file.name,
                color = MiuixTheme.colorScheme.onPrimary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onDownload != null) {
                Spacer(Modifier.width(10.dp))
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.size(36.dp),
                    backgroundColor = MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.4f),
                ) {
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
}

@Composable
internal fun AudioControls(
    file: PanFile,
    tags: AudioTags,
    duration: Long,
    position: Long,
    dragging: Boolean,
    dragValue: Float,
    playing: Boolean,
    buffering: Boolean,
    playerError: String,
    onDrag: (Float) -> Unit,
    onFinish: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val max = duration.coerceAtLeast(1L).toFloat()
    val shown = if (dragging) dragValue else position.toFloat().coerceIn(0f, max)

    Column(
        modifier = modifier
            .padding(top = 88.dp, bottom = 32.dp)
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(220.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (tags.cover != null) {
                coil.compose.AsyncImage(model = tags.cover, contentDescription = "音频封面", modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            } else Icon(
                imageVector = MiuixSymbols.music1,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onPrimary,
                modifier = Modifier.size(88.dp),
            )
        }

        Spacer(Modifier.height(34.dp))
        Text(
            text = tags.title.ifBlank { file.name },
            color = MiuixTheme.colorScheme.onPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val subtitle = listOf(tags.artist, tags.album, tags.year).filter { it.isNotBlank() }.joinToString(" · ")
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(28.dp))
        if (playerError.isNotEmpty()) {
            Text(
                text = playerError,
                color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
        } else {
            SeekSlider(
                progress = shown,
                onProgressChange = onDrag,
                onFinished = onFinish,
                maxValue = max,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatAudioTime(if (dragging) dragValue.toLong() else position), color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f), fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Text(formatAudioTime(duration), color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(26.dp))
        IconButton(
            onClick = onPlay,
            modifier = Modifier.size(72.dp),
            backgroundColor = MiuixTheme.colorScheme.primary,
        ) {
            Icon(
                imageVector = if (playing) MiuixSymbols.pause else MiuixSymbols.play,
                contentDescription = if (playing) "暂停" else "播放",
                tint = MiuixTheme.colorScheme.onPrimary,
                modifier = Modifier.size(36.dp),
            )
        }

        if (buffering) {
            Spacer(Modifier.height(16.dp))
            Text("缓冲中", color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}
