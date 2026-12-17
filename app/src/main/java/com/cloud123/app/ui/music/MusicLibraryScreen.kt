package com.cloud123.app.ui.music

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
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
import androidx.compose.foundation.layout.navigationBarsPadding
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.data.music.MusicDeck as Deck
import com.cloud123.app.data.music.MusicLibrary
import com.cloud123.app.data.music.MusicScanCache
import com.cloud123.app.data.music.Song
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MusicLibraryScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AccountStorage.preferences(context, "cloud123_music") }
    var root by remember { mutableStateOf(prefs.getString("id", "").orEmpty()) }
    var name by remember { mutableStateOf(prefs.getString("name", "").orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var scan by remember(root, refresh) { mutableStateOf<MusicLibrary.Scan?>(null) }
    var progress by remember(root, refresh) { mutableStateOf("") }
    var error by remember(root, refresh) { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var selected by remember(root, refresh, tab) { mutableStateOf("") }
    LaunchedEffect(root, refresh) {
        if (root.isBlank()) return@LaunchedEffect
        error = ""
        // Re-entering the music page restores the last completed scan. The refresh button
        // increments refresh and deliberately bypasses this cache to rescan remote changes.
        if (refresh == 0) {
            progress = "正在读取音乐缓存…"
            val cached = withContext(Dispatchers.IO) { MusicScanCache.load(context, root) }
            if (cached != null) {
                scan = cached
                progress = ""
                return@LaunchedEffect
            }
        }
        progress = "正在扫描音乐…"
        try {
            val result = MusicLibrary.scan(
                root,
                name,
                progress = { folders, count -> progress = "已扫描 $folders 个文件夹 · $count 首" },
                onUpdate = { partial -> scan = partial },
            )
            scan = result
            try {
                withContext(Dispatchers.IO) { MusicScanCache.save(context, root, result) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep the live scan usable; a later entry can retry the scan if the cache write failed.
            }
        } catch (e: CancellationException) { throw e } catch (failure: Exception) {
            error = com.cloud123.app.data.music.musicScanErrorMessage(failure)
        } finally { progress = "" }
    }
    if (picking) {
        OrganizeFolderPicker(title = "选择音乐库目录", selectedId = root, onClose = { picking = false }) { id, title ->
            prefs.edit().putString("id", id).putString("name", title).apply()
            name = title
            root = id
            refresh = 0
            picking = false
        }
        return
    }
    val back: () -> Unit = { if (selected.isNotEmpty()) selected = "" else onClose() }
    BackHandler(onBack = back)
    MusicLibraryContent(
        root = root,
        name = name,
        tab = tab,
        selected = selected,
        scan = scan,
        currentId = Deck.current?.id,
        currentCover = Deck.tags.cover,
        progress = progress,
        error = error,
        back = back,
        onRefresh = { refresh++ },
        onPick = { picking = true },
        onTab = { tab = it },
        onSelect = { selected = it },
        onPlay = { songs, index, shuffle -> Deck.play(songs, index, shuffle) },
        player = { MusicBar(it) },
    )
}

@Composable
internal fun Artwork(song: Song, modifier: Modifier, cover: ByteArray?) {
    // 列表行也提取封面：先查内存/磁盘缓存，未命中才读音频头，结果落盘，下次直接显示。
    var loaded by remember(song.id, song.file.etag, song.file.size) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(song.id, song.file.etag, song.file.size, cover) {
        if (cover == null && song.file.thumbnail.isBlank() && loaded == null) {
            kotlinx.coroutines.delay(150)
            loaded = com.cloud123.app.data.AudioTagRepository.read(song.file).cover
        }
    }
    val shown = cover ?: loaded
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MiuixTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
        Icon(MiuixSymbols.music1, null, Modifier.fillMaxSize(.52f), tint = MiuixTheme.colorScheme.primary)
        if (shown != null || song.file.thumbnail.isNotBlank()) AsyncImage(shown ?: song.file.thumbnail,
            "封面", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun SongRow(
    song: Song,
    currentId: String?,
    currentCover: ByteArray?,
    title: String = song.title,
    detail: String = "${song.artist} · ${song.format}${if (song.lossless) " 无损" else ""}",
    onClick: () -> Unit,
) {
    val isCurrent = currentId == song.id
    ArrowPreference(
        title = title,
        titleColor = BasicComponentDefaults.titleColor(
            if (isCurrent) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        ),
        summary = detail,
        startAction = { Artwork(song, Modifier.padding(end = 12.dp).size(48.dp), if (isCurrent) currentCover else null) },
        onClick = onClick,
    )
}

@Composable
internal fun MusicLibraryContent(
    root: String,
    name: String,
    tab: Int,
    selected: String,
    scan: MusicLibrary.Scan?,
    currentId: String?,
    currentCover: ByteArray?,
    progress: String,
    error: String,
    back: () -> Unit,
    onRefresh: () -> Unit,
    onPick: () -> Unit,
    onTab: (Int) -> Unit,
    onSelect: (String) -> Unit,
    onPlay: (List<Song>, Int, Boolean) -> Unit,
    player: @Composable (Modifier) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val tracks = scan?.tracks.orEmpty()
    val groups = remember(tab, tracks) {
        when (tab) {
            1 -> tracks.groupBy { it.file.parentId }
            2 -> tracks.groupBy { it.artist }.toSortedMap()
            else -> emptyMap()
        }
    }
    val entries = remember(groups) { groups.entries.toList() }
    val list = if (selected.isEmpty()) tracks else groups[selected].orEmpty()
    PageScaffold(
        title = when {
                selected.isEmpty() -> "音乐库"
                tab == 1 -> list.firstOrNull()?.album.orEmpty()
                else -> selected
            },
        onBack = back,
        modifier = Modifier.navigationBarsPadding(),
        actions = {
            if (root.isNotEmpty()) PageIconButton(onRefresh, enabled = progress.isEmpty()) { Icon(MiuixSymbols.refresh, "重新扫描") }
        },
    ) {

        if (selected.isEmpty() && root.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                ArrowPreference(
                    title = name,
                    summary = progress.ifBlank { "音乐库目录 · 共 ${tracks.size} 首" },
                    startAction = { Icon(MiuixSymbols.folderFill, null, Modifier.padding(end = 12.dp), tint = colors.primary) },
                    endActions = { Text("更改", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = onPick,
                )
            }
        }
        when {
            progress.isNotBlank() -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
            error.isNotBlank() || tracks.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(MiuixSymbols.music2, null, Modifier.size(68.dp), tint = colors.primary)
                Spacer(Modifier.height(14.dp))
                Text(when { error.isNotEmpty() -> error; root.isBlank() -> "选择你的音乐目录"; else -> "这里还没有音乐" },
                    color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                Text(
                    when {
                        error.isNotEmpty() -> "请重试；如果仍然失败，请重新选择一个有读取权限的目录。"
                        (scan?.encrypted ?: 0) > 0 && (scan?.tracks?.isEmpty() != false) ->
                            "检测到 "+ scan?.encrypted +" 个受保护或加密音频，暂不支持直接播放。"
                        scan?.truncated == true || (scan?.failures ?: 0) > 0 ->
                            "已找到 "+ (scan?.tracks?.size ?: 0) +" 首；部分目录未读完，请重试或缩小范围。"
                        (scan?.files ?: 0) > 0 ->
                            "找到 "+ scan?.files +" 个文件，但没有识别到可播放的音频格式。"
                        else -> "扫描云盘目录，按歌曲、专辑和艺术家浏览播放。"
                    },
                    Modifier.padding(vertical = 12.dp),
                    color = colors.onSurfaceVariantSummary,
                )
                Button(
                    onClick = onPick,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) { Text(if (root.isBlank()) "选择目录" else "更换目录", color = MiuixTheme.colorScheme.onPrimary) }
                if (root.isNotBlank()) TextButton(
                    text = "重新扫描",
                    onClick = onRefresh,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            else -> {
                if (scan?.truncated == true || (scan?.failures ?: 0) > 0) {
                    Text("仅显示部分结果 · ${scan?.failures} 个目录读取失败${if (scan?.truncated == true) " · 已达扫描上限" else ""}",
                        Modifier.padding(horizontal = 18.dp), color = colors.error, fontSize = 13.sp)
                }
                if (selected.isEmpty()) TabRowWithContour(
                    tabs = listOf("歌曲", "专辑", "艺术家"),
                    selectedTabIndex = tab,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    onTabSelected = onTab,
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { onPlay(list, 0, false) },
                        colors = ButtonDefaults.buttonColors(color = Color.Transparent),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Icon(MiuixSymbols.play, null); Text(" 播放全部 · ${list.size}") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { if (list.isNotEmpty()) onPlay(list, list.indices.random(), true) },
                        enabled = list.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(color = Color.Transparent),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Icon(MiuixSymbols.replace, null); Text(" 随机") }
                }
                key(tab, selected, root) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                        if (tab == 0 || selected.isNotEmpty()) {
                            itemsIndexed(list, key = { _, s -> s.id }, contentType = { _, _ -> "song" }) { index, song ->
                                SongRow(song, currentId, currentCover) { onPlay(list, index, false) }
                            }
                        } else {
                            if (tab == 1) item(key = "album_header", contentType = "header") { Text("${entries.size} 张专辑 · 按目录归类", Modifier.padding(start = 18.dp),
                                fontSize = 13.sp, color = colors.onSurfaceVariantSummary) }
                            itemsIndexed(entries, key = { _, e -> e.key }, contentType = { _, _ -> "group" }) { _, entry ->
                                val songs = entry.value
                                val groupName = if (tab == 1) songs.first().album else entry.key
                                val artists = if (tab == 1) songs.map { it.artist }.distinct().singleOrNull() ?: "群星" else ""
                                SongRow(
                                    songs.first(), currentId, currentCover, groupName,
                                    listOf(artists, "${songs.size} 首").filter { it.isNotEmpty() }.joinToString(" · "),
                                ) { onSelect(entry.key) }
                            }
                        }
                    }
                }
            }
        }
        if (progress.isNotBlank()) Spacer(Modifier.weight(1f))
        player(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
