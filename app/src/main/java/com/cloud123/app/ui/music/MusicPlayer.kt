package com.cloud123.app.ui.music

import com.cloud123.app.data.music.Lyric
import com.cloud123.app.data.AudioTags
import com.cloud123.app.data.music.Song
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.BadgedBox
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import com.cloud123.app.ui.components.SeekSlider
import com.cloud123.app.ui.components.FullScreenLayer
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.data.music.MusicDeck as Deck
import com.cloud123.app.data.music.PlayOrder

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
internal fun MusicBar(modifier: Modifier = Modifier) {
    val song = Deck.current ?: return
    MusicBarContent(
        song = song,
        cover = Deck.tags.cover,
        title = Deck.tags.title.ifBlank { song.title },
        subtitle = Deck.error.ifBlank { Deck.tags.artist.ifBlank { song.artist } },
        playing = Deck.playing,
        loading = Deck.loading,
        modifier = modifier,
        onOpen = { Deck.expanded = true },
        onToggle = Deck::toggle,
        onNext = { Deck.skip(1) },
        onClose = Deck::close,
    )
}

@Composable
private fun PlayButton(
    big: Boolean,
    playing: Boolean,
    loading: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    IconButton(onToggle, Modifier.size(if (big) 64.dp else 44.dp).clip(CircleShape)
        .background(if (big) colors.primary else colors.surface), enabled = !loading) {
        val tint = if (big) colors.onPrimary else colors.primary
        if (loading) CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 2.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = tint),
            size = 24.dp,
        )
        else Icon(if (playing) MiuixSymbols.pause else MiuixSymbols.play,
            if (playing) "暂停" else "播放", Modifier.size(if (big) 40.dp else 28.dp), tint)
    }
}

@Composable
internal fun MusicPlayer() {
    val song = Deck.current ?: return
    if (!Deck.expanded) return
    val context = LocalContext.current
    val tags = Deck.tags
    var panel by remember { mutableStateOf("") }
    var showLyrics by remember { mutableStateOf(false) }
    val favorite = remember(song.id, LocalLibraryStore.revision) { LocalLibraryStore.isFavorite(song.id) }
    fun toast(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    FullScreenLayer(onClose = { Deck.expanded = false }) {
        MusicPlayerContent(
            song = song,
            tags = tags,
            favorite = favorite,
            showLyrics = showLyrics,
            error = Deck.error,
            playing = Deck.playing,
            loading = Deck.loading,
            order = Deck.order,
            timer = Deck.timer,
            secondsLeft = Deck.secondsLeft,
            onClose = { Deck.expanded = false },
            onLyrics = { showLyrics = it },
            onPanel = { panel = it },
            onFavorite = {
                try {
                    if (favorite) LocalLibraryStore.removeFavorite(song.id) else LocalLibraryStore.addFavorite(song.file)
                    toast(if (LocalLibraryStore.isFavorite(song.id)) "已收藏" else "已取消收藏")
                } catch (_: Exception) { toast("收藏操作失败，请重试") }
            },
            onRetry = { Deck.select(Deck.index) },
            onOrder = { Deck.cycleOrder(); toast(Deck.order.label) },
            onSkip = { Deck.skip(it) },
            onToggle = Deck::toggle,
            progress = { MusicProgress(song.id, Deck.duration, Deck.position) { Deck.seek(it) } },
            lyrics = { LyricList(song.id) },
        )
        if (panel.isNotEmpty()) OverlayDialog(show = true, onDismissRequest = { panel = "" }) {
            MusicMenuContent(
                panel = panel,
                song = song,
                tags = tags,
                queue = Deck.queue,
                index = Deck.index,
                timer = Deck.timer,
                onClose = Deck::close,
                onSelect = { Deck.select(it) },
                onRemove = { Deck.remove(it) },
                onSchedule = { Deck.scheduleStop(it) },
                onPanel = { panel = it },
                onDownload = {
                    AppGraph.downloads.enqueue(song.file).onSuccess { toast("已加入下载") }.onFailure { toast(it.message ?: "下载失败") }
                },
            )
        }
    }
}

@Composable
internal fun MusicProgress(id: String, duration: Long, position: Long, onSeek: (Long) -> Unit) {
    var drag by remember(id) { mutableStateOf<Float?>(null) }
    val value = drag ?: position.toFloat()
    SeekSlider(
        progress = value,
        onProgressChange = { drag = it },
        onFinished = { drag?.let { onSeek(it.toLong()) }; drag = null },
        maxValue = maxOf(1f, duration.toFloat()),
        enabled = duration > 0,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock(value.toLong()), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
        Text(clock(duration), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
    }
}

@Composable
private fun LyricList(id: String) {
    val lines = Deck.lyrics
    if (lines.isEmpty()) {
        Text(if (Deck.readingLyrics) "歌词加载中…" else "暂无歌词", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        return
    }
    val list = rememberLazyListState()
    val active by remember(id, lines) { derivedStateOf { lines.binarySearchBy(Deck.position) { it.ms }.let { if (it < 0) -it - 2 else it } } }
    LaunchedEffect(id, active) { if (active >= 0) list.animateScrollToItem((active - 2).coerceAtLeast(0)) }
    LyricContent(
        lines = lines,
        active = active,
        list = list,
        onSeek = { Deck.seek(it) },
    )
}

@Composable
internal fun MusicBarContent(
    song: Song,
    cover: ByteArray?,
    title: String,
    subtitle: String,
    playing: Boolean,
    loading: Boolean,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Surface(modifier = modifier.fillMaxWidth(), onClick = onOpen, shape = RoundedCornerShape(22.dp),
        color = colors.surface, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song, Modifier.size(42.dp), cover)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(title, color = colors.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PlayButton(false, playing, loading, onToggle)
            IconButton(onNext) { Icon(MiuixSymbols.jumpNext, "下一首", tint = colors.onSurface) }
            IconButton(onClose) { Icon(MiuixSymbols.close1, "关闭播放", tint = colors.onSurfaceVariantSummary) }
        }
    }
}

@Composable
internal fun MusicPlayerContent(
    song: Song,
    tags: AudioTags,
    favorite: Boolean,
    showLyrics: Boolean,
    error: String,
    playing: Boolean,
    loading: Boolean,
    order: PlayOrder,
    timer: Int,
    secondsLeft: Long,
    onClose: () -> Unit,
    onLyrics: (Boolean) -> Unit,
    onPanel: (String) -> Unit,
    onFavorite: () -> Unit,
    onRetry: () -> Unit,
    onOrder: () -> Unit,
    onSkip: (Int) -> Unit,
    onToggle: () -> Unit,
    progress: @Composable () -> Unit,
    lyrics: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.tertiaryContainer, colors.background)))
        .systemBarsPadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(MiuixSymbols.expandMore1, "收起播放页", tint = colors.onSurface) }
            TabRowWithContour(
                tabs = listOf("歌曲", "歌词"),
                selectedTabIndex = if (showLyrics) 1 else 0,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                maxWidth = 240.dp,
                onTabSelected = { onLyrics(it == 1) },
            )
            IconButton({ onPanel("更多操作") }) { Icon(MiuixSymbols.more, "更多操作", tint = colors.onSurface) }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (showLyrics) lyrics()
            else Card(
                modifier = Modifier.padding(20.dp).aspectRatio(1f, matchHeightConstraintsFirst = true),
                onClick = { onLyrics(true) },
                showIndication = true,
            ) {
                Artwork(song, Modifier.fillMaxSize(), tags.cover)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tags.title.ifBlank { song.title }, color = colors.onSurface, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${tags.artist.ifBlank { song.artist }} · ${tags.album.ifBlank { song.album }}", color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onFavorite) { Icon(if (favorite) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                if (favorite) "取消收藏" else "收藏", tint = if (favorite) colors.error else colors.onSurface) }
        }
        if (error.isNotEmpty()) TextButton(
            text = "${error} · 重试",
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = colors.error),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        progress()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onOrder) {
                BadgedBox(
                    badge = {
                        if (order == PlayOrder.ONE) {
                            Badge(containerColor = colors.primary, contentColor = colors.onPrimary) {
                                Text("1", color = colors.onPrimary)
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = when (order) {
                            PlayOrder.LOOP, PlayOrder.ONE -> MiuixSymbols.cycle
                            PlayOrder.RANDOM -> MiuixSymbols.replace
                            PlayOrder.SEQUENCE -> MiuixSymbols.listView
                        },
                        contentDescription = order.label,
                        tint = colors.primary,
                    )
                }
            }
            IconButton({ onSkip(-1) }) { Icon(MiuixSymbols.jumpPrevious, "上一首", Modifier.size(36.dp), colors.onSurface) }
            PlayButton(true, playing, loading, onToggle)
            IconButton({ onSkip(1) }) { Icon(MiuixSymbols.jumpNext, "下一首", Modifier.size(36.dp), colors.onSurface) }
            IconButton({ onPanel("播放队列") }) { Icon(MiuixSymbols.playlist, "播放队列", tint = colors.primary) }
        }
        Button(
            onClick = { onPanel("定时关闭") },
            colors = ButtonDefaults.buttonColors(color = Color.Transparent),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(MiuixSymbols.timer, null, Modifier.size(18.dp))
            Text(when (timer) { -1 -> " 本曲后"; 0 -> " 定时关闭"; else -> " ${clock(secondsLeft * 1000)}" })
        }
    }
}

@Composable
internal fun MusicMenuContent(
    panel: String,
    song: Song,
    tags: AudioTags,
    queue: List<Song>,
    index: Int,
    timer: Int,
    onClose: () -> Unit,
    onSelect: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onSchedule: (Int) -> Unit,
    onPanel: (String) -> Unit,
    onDownload: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(panel, Modifier.weight(1f), color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (panel == "播放队列") TextButton(
                text = "清空 · ${queue.size} 首",
                onClick = onClose,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = colors.error),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        when (panel) {
            "播放队列" -> LazyColumn(Modifier.heightIn(max = 420.dp), state = rememberLazyListState(index)) {
                itemsIndexed(queue, key = { _, track -> track.id }) { i, track ->
                    BasicComponent(
                        title = track.title,
                        summary = track.artist,
                        endActions = {
                            IconButton(onClick = { onRemove(i) }) {
                                Icon(MiuixSymbols.close1, "从队列移除", tint = colors.onSurfaceVariantSummary)
                            }
                        },
                        onClick = { onSelect(i) },
                        titleColor = BasicComponentDefaults.titleColor(if (index == i) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface),
                    )
                }
            }
            "定时关闭" -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                itemsIndexed(listOf(0, -1, 10, 15, 20, 30, 45, 60, 90, 120)) { _, minutes ->
                    Button(
                        onClick = { onSchedule(minutes); onPanel("") },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(color = Color.Transparent),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        if (timer == minutes) Icon(MiuixSymbols.ok, null)
                        Text(when (minutes) { 0 -> "不开启"; -1 -> "播完当前歌曲"; else -> "$minutes 分钟" })
                    }
                }
            }
            "歌曲信息" -> Text(listOf(song.file.name, "${song.format} · ${formatSize(song.file.size)}", tags.title.ifBlank { song.title },
                tags.artist.ifBlank { song.artist }, tags.album.ifBlank { song.album }, tags.genre, tags.year,
                tags.track.takeIf(String::isNotEmpty)?.let { "曲序 $it" }.orEmpty(), song.lrc?.name.orEmpty())
                .filter(String::isNotBlank).joinToString("\n"), Modifier.verticalScroll(rememberScrollState()).padding(20.dp), color = colors.onSurface)
            else -> {
                TextButton(
                    text = "歌曲信息",
                    onClick = { onPanel("歌曲信息") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                TextButton(
                    text = "下载到本机",
                    onClick = {
                    onDownload()
                    onPanel("")
                },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                TextButton(
                    text = "定时关闭",
                    onClick = { onPanel("定时关闭") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                TextButton(
                    text = "关闭播放",
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = colors.error),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
internal fun LyricContent(
    lines: List<Lyric>,
    active: Int,
    list: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    onSeek: (Long) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 30.dp)) {
        itemsIndexed(lines, key = { index, line -> "${index}_${line.ms}" }, contentType = { _, _ -> "lyric" }) { index, line ->
            Button(
                onClick = { onSeek((line.ms - 120L).coerceAtLeast(0L)) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                minWidth = 0.dp,
                insideMargin = PaddingValues(vertical = 12.dp),
            ) {
                Text(line.text, Modifier,
                textAlign = TextAlign.Center, fontSize = if (index == active) 21.sp else 16.sp,
                fontWeight = if (index == active) FontWeight.Bold else FontWeight.Normal,
                color = if (index == active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}
