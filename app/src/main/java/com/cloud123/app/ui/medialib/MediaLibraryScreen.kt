package com.cloud123.app.ui.medialib

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CancellationException
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import android.icu.text.Transliterator
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.data.LibraryFile
import com.cloud123.app.data.LibraryItem
import com.cloud123.app.data.MediaLibraryScanner
import com.cloud123.app.data.MediaLibraryStore
import com.cloud123.app.data.PlaybackRecord
import com.cloud123.app.data.TmdbApi
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun librarySetupMessage(config: OrganizePrefs.Config): String = when {
    config.ready -> ""
    config.apiKey.isNotBlank() -> "请在「媒体整理」里选择媒体库目录。"
    config.rootId.isNotBlank() -> "请在「媒体整理」里填写 TMDB Key。"
    else -> "请在「媒体整理」里选择媒体库目录并填写 TMDB Key。"
}

internal data class ContinueItem(val item: LibraryItem, val record: PlaybackRecord)

/**
 * 媒体库：把整理页的 TMDB 匹配结果变成独立海报墙。
 * 首屏是 SenPlayer 风格的继续观看大卡 + 最近添加三列海报；点海报进详情，可直接续播或打开云盘目录。
 */
@Composable
fun MediaLibraryScreen(
    bottomClearance: androidx.compose.ui.unit.Dp,
    onPlayMedia: (PanFile, String) -> Unit,
    onOpenFolder: (PanFile) -> Unit,
    onOpenOrganize: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
    refreshKey: Int = 0,
    lastHandledScan: Long = 0L,
    onScanHandled: (Long) -> Unit = {},
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { AppGraph.mediaLibraryStore }
    var prefs by remember { mutableStateOf(OrganizePrefs.load(context)) }
    val scope = rememberCoroutineScope()
    val scanner = remember { AppGraph.mediaLibraryScan }
    var items by remember { mutableStateOf(emptyList<LibraryItem>()) }
    var reading by remember { mutableStateOf(true) }
    var lastScanAt by remember { mutableStateOf(0L) }
    var scanState by remember(scanner) { mutableStateOf(scanner.state.value) }
    var scanFinishedAtForLoad by remember(scanner) { mutableStateOf(scanner.state.value.finishedAt) }
    var scanLoadRevision by remember(scanner) { mutableStateOf(0) }
    var hasLoaded by remember { mutableStateOf(false) }
    var loadedFinishedAt by remember { mutableStateOf(0L) }
    var loadVersion by remember { mutableStateOf(0) }
    val scanning = scanState.scanning
    val progress = if (scanState.total > 0) {
        MediaLibraryScanner.Progress(scanState.done, scanState.total, scanState.current)
    } else null
    var query by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("all") }
    var ratingFirst by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<LibraryItem?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    var refreshAfterEdit by remember { mutableStateOf(0) }

    fun scan(force: Boolean = false) {
        if (!active) return
        val config = OrganizePrefs.load(context)
        prefs = config
        if (!config.ready) {
            settingsOpen = true
            Toast.makeText(context, librarySetupMessage(config), Toast.LENGTH_SHORT).show()
            return
        }
        if (scanner.state.value.scanning || clearing) return
        scanError = ""
        scanner.start(force)
    }

    // 页面隐藏时停止订阅扫描进度，但扫描控制器仍可在后台完成任务。
    LaunchedEffect(scanner, active) {
        if (active) scanner.state.collect { scanState = it }
    }
    // 页面隐藏时仅跟踪扫描完成时间，以便刷新本地索引。
    LaunchedEffect(scanner) {
        var previousFinishedAt = scanFinishedAtForLoad
        scanner.state
            .map { it.finishedAt }
            .distinctUntilChanged()
            .collect { finishedAt ->
                if (finishedAt != previousFinishedAt) {
                    previousFinishedAt = finishedAt
                    if (finishedAt > 0) {
                        scanFinishedAtForLoad = finishedAt
                        scanLoadRevision++
                    }
                }
            }
    }
    LaunchedEffect(active) {
        if (active) prefs = OrganizePrefs.load(context)
    }

    // 本地索引预热和刷新不依赖页面是否可见，切页不会重复读取 JSON。
    LaunchedEffect(store, refreshKey, refreshAfterEdit, scanLoadRevision, clearing) {
        if (clearing) return@LaunchedEffect
        prefs = OrganizePrefs.load(context)
        val finishedAt = scanFinishedAtForLoad
        val latest = try {
            withContext(Dispatchers.IO) { store.load() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            scanError = "媒体库读取失败，原文件已保留：${error.message}"
            return@LaunchedEffect
        } finally {
            reading = false
        }
        items = latest
        lastScanAt = store.lastScanAt()
        loadedFinishedAt = finishedAt
        hasLoaded = true
        loadVersion++
    }

    // 通知和首次自动扫描属于可见 UI 行为，并等待对应的本地索引读取完成。
    LaunchedEffect(active, loadVersion, loadedFinishedAt, scanState.finishedAt, lastHandledScan, clearing) {
        if (!active || clearing || !hasLoaded || loadedFinishedAt != scanState.finishedAt) return@LaunchedEffect
        val finishedAt = scanState.finishedAt
        if (finishedAt > 0 && finishedAt != lastHandledScan) {
            onScanHandled(finishedAt)
            scanError = when {
                scanState.cancelled -> ""
                scanState.error.isNotBlank() -> scanState.error
                items.isEmpty() -> "没有匹配到影片，请检查目录结构或 TMDB Key"
                else -> ""
            }
            val message = when {
                scanState.cancelled -> "已停止扫描，保留已匹配的 ${items.size} 部"
                scanError.isNotBlank() -> scanError
                else -> "媒体库已更新：${items.size} 部"
            }
            Toast.makeText(context, message, if (scanError.isBlank()) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        } else if (items.isEmpty() && prefs.ready && !store.autoScanAttempted() && !scanner.state.value.scanning) {
            delay(250)
            if (active && !clearing && !store.autoScanAttempted() && !scanner.state.value.scanning) scan()
        }
    }

    LaunchedEffect(active, detail) { if (active) onImmersiveChange(detail != null) }
    DisposableEffect(active) { onDispose { if (active) onImmersiveChange(false) } }
    BackHandler(enabled = active && detail != null) { detail = null }
    BackHandler(enabled = active && detail == null && searchMode) {
        searchMode = false
        query = ""
    }

    // Pager may compose this page before it is selected. Warm only the local index: do not
    // mount remote poster requests, rematch effects or global overlays while it is offscreen.
    // The application-scoped controller still owns scans explicitly started by the user.
    if (!active) {
        Box(modifier.fillMaxSize().background(MiuixTheme.colorScheme.background))
        return
    }

    detail?.let { item ->
        MediaDetailScreen(
            item = item,
            onBack = { detail = null },
            onPlay = { file -> file?.let { playLibraryFile(item, it, onPlayMedia) } },
            onOpenFolder = { onOpenFolder(item.toFolderFile()) },
            onUpdate = { updated ->
                detail = updated
                items = items.map { if (it.key == updated.key) updated else it }
                refreshAfterEdit++
            },
            modifier = modifier,
        )
        return
    }

    val continueItems = continueWatching(items)
    // 5000 部时逐条转拼音会卡住首帧，放到后台构建；未进入搜索时不构建。
    val searchIndex by produceState(emptyMap<String, String>(), items, searchMode) {
        value = if (!searchMode) {
            emptyMap()
        } else {
            withContext(Dispatchers.Default) {
                items.associate { it.key to searchTextOf(it) }
            }
        }
    }
    val normalizedQuery = query.trim().lowercase().replace(Regex("\\s+"), "")
    val visible = remember(items, filter, normalizedQuery, searchIndex, ratingFirst) {
        items.asSequence()
            .filter { filter == "all" || it.mediaType == filter }
            .filter { normalizedQuery.isBlank() || searchIndex[it.key]?.contains(normalizedQuery) == true }
            .sortedWith(if (ratingFirst) compareByDescending { it.rating } else compareByDescending { it.addedAt })
            .toList()
    }

    MediaLibraryContent(
        bottomClearance = bottomClearance,
        items = items,
        visible = visible,
        continueItems = continueItems,
        lastScanAt = lastScanAt,
        query = query,
        searchMode = searchMode,
        filter = filter,
        ratingFirst = ratingFirst,
        reading = reading,
        scanning = scanning,
        progress = progress,
        scanError = scanError,
        configured = prefs.ready,
        setupMessage = librarySetupMessage(prefs),
        rootName = prefs.rootName,
        modifier = modifier,
        onPlayMedia = onPlayMedia,
        onOpenOrganize = onOpenOrganize,
        onSearchMode = { searchMode = it },
        onQuery = { query = it },
        onFilter = { filter = it },
        onToggleRating = { ratingFirst = !ratingFirst },
        onDetail = { detail = it },
        onSettings = { settingsOpen = true },
        onScan = { scan() },
        onCancelScan = { scanner.cancel() },
    )

    if (settingsOpen) {
        SettingsSheet(
            items = items,
            lastScanAt = lastScanAt,
            scanning = scanning,
            onDismiss = { settingsOpen = false },
            onScan = { force -> settingsOpen = false; scan(force = force) },
            onConfigure = { settingsOpen = false; onOpenOrganize() },
            onClear = { confirmClear = true },
        )
    }

    if (confirmClear) {
        OverlayDialog(
            show = true,
            title = "清空媒体库？",
            onDismissRequest = { if (!clearing) confirmClear = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("只删除本机海报记录，不会删除云盘文件。")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            enabled = !clearing,
                            onClick = { confirmClear = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = if (clearing) "清空中…" else "清空",
                            enabled = !clearing,
                            onClick = {
                                if (!clearing) {
                                    clearing = true
                                    scope.launch {
                                        try {
                                            scanner.stopAndJoin()
                                            withContext(Dispatchers.IO) {
                                                store.clear()
                                                store.markAutoScanAttempted()
                                            }
                                            items = emptyList()
                                            lastScanAt = 0L
                                            scanError = ""
                                            confirmClear = false
                                            settingsOpen = false
                                            Toast.makeText(context, "媒体库已清空，云端文件不受影响", Toast.LENGTH_SHORT).show()
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (error: Exception) {
                                            Toast.makeText(context, "清空失败：${error.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            clearing = false
                                        }
                                    }
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibrarySummary(count: Int, lastScanAt: Long) {
    Text(
        text = buildString {
                    append(if (count == 0) "还没有海报" else "$count 部作品")
                    if (lastScanAt > 0) {
                        append(" · 更新于 ")
                        append(SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(lastScanAt)))
                    }
                },
        modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.sm),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption,
    )
}

@Composable
private fun SearchHeader(query: String, onQuery: (String) -> Unit, onCancel: () -> Unit) {
    CloudSearch(query, onQuery, "搜索片名 / 原名 / 文件夹", onCancel = onCancel)
}

/** Draw behind Coil so blank paths, image loading and failed requests share the same cover. */
private fun Modifier.libraryCover(key: String) = drawWithCache {
    val seed = key.hashCode().and(Int.MAX_VALUE)
    val sky = when (seed % 5) {
        0 -> Color(0xFF3779B6)
        1 -> Color(0xFF346E82)
        2 -> Color(0xFF6B629C)
        3 -> Color(0xFF93596B)
        else -> Color(0xFF406397)
    }
    val w = size.width
    val h = size.height
    val portrait = h > w
    val sun = Offset(w * (if (portrait) 0.40f + seed % 4 * 0.07f else 0.78f), h * 0.32f)
    val horizon = if (seed % 2 == 0) Color(0xFFFFCE9D) else Color(0xFF9CDAF3)
    val gradient = Brush.radialGradient(listOf(horizon, sky, Color(0xFF122446)), sun, maxOf(w, h) * 0.96f)
    val layers = List(3) { index ->
        val ridge = Path().apply {
            moveTo(0f, h)
            for (i in 0..12) {
                val peak = (seed shr ((i * 3 + index * 7) % 24)) and 15
                lineTo(w * i / 12f, h * (0.57f + index * 0.145f - peak * 0.013f))
            }
            lineTo(w, h)
            close()
        }
        ridge to lerp(sky, Color(0xFF081930), 0.27f + index * 0.30f).copy(alpha = 0.78f)
    }
    onDrawBehind {
        drawRect(gradient)
        drawCircle(Color(0xFFFFF5DE), size.minDimension * 0.082f, sun)
        layers.forEach { (path, color) -> drawPath(path, color) }
    }
}

@Composable
private fun HeroCard(
    featured: LibraryItem,
    continueRecord: PlaybackRecord?,
    total: Int,
    onPlay: () -> Unit,
) {
    val image = when {
        featured.backdropPath.isNotBlank() -> TmdbApi.posterUrl(featured.backdropPath, "w780")
        featured.posterPath.isNotBlank() -> TmdbApi.posterUrl(featured.posterPath, "w500")
        else -> ""
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (image.isBlank()) 198.dp else 238.dp)
            .squircleClip(20.dp)
            .libraryCover(featured.key)
            .clickable(onClickLabel = "播放", onClick = onPlay),
    ) {
        if (image.isNotEmpty()) {
            AsyncImage(
                model = image,
                contentDescription = featured.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)),
            ).background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f))),
            )
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(Space.md),
        ) {
            Text(
                text = if (continueRecord != null) "继续观看" else "媒体库精选",
                fontSize = FontSize.caption,
                color = Color.White.copy(alpha = 0.82f),
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = featured.title,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    if (featured.year.isNotBlank()) append(featured.year)
                    if (featured.genres.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(featured.genres)
                    }
                    if (featured.rating > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("★ %.1f".format(featured.rating))
                    }
                },
                fontSize = FontSize.caption,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).background(Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.play, null, Modifier.size(23.dp), tint = Color(0xFF182E4F))
                }
                Spacer(Modifier.width(Space.sm))
                Text(
                    text = when {
                        continueRecord == null -> "立即播放 · 共 $total 部作品"
                        continueRecord.durationMs <= 0 -> "从 ${formatDuration(continueRecord.positionMs)} 继续"
                        else -> "${formatDuration(continueRecord.positionMs)} / ${formatDuration(continueRecord.durationMs)}"
                    },
                    fontSize = FontSize.caption,
                    color = Color.White.copy(alpha = 0.82f),
                )
            }
            if (continueRecord != null) {
                val fraction = if (continueRecord.durationMs > 0) {
                    (continueRecord.positionMs.toFloat() / continueRecord.durationMs).coerceIn(0f, 1f)
                } else 0f
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = fraction,
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(Radius.pill)),
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = Color(0xFF83C6FF),
                        backgroundColor = Color.White.copy(alpha = 0.28f),
                    ),
                    height = 3.dp,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, trailing: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = FontSize.headline, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.xs))
        Text(trailing, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
    }
}

@Composable
private fun ContinueCard(row: ContinueItem, onClick: () -> Unit) {
    val image = when {
        row.item.backdropPath.isNotBlank() -> TmdbApi.posterUrl(row.item.backdropPath, "w300")
        row.item.posterPath.isNotBlank() -> TmdbApi.posterUrl(row.item.posterPath, "w185")
        else -> ""
    }
    Card(
        modifier = Modifier.width(214.dp).height(124.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
        onClick = onClick,
        showIndication = true,
    ) {
        Box(modifier = Modifier.fillMaxSize().libraryCover(row.item.key)) {
            if (image.isNotEmpty()) {
                AsyncImage(image, row.item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.86f),
                    )
                )
            )
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Text(
                    text = row.item.title,
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val fraction = if (row.record.durationMs > 0) {
                    (row.record.positionMs.toFloat() / row.record.durationMs).coerceIn(0f, 1f)
                } else 0f
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = fraction,
                    modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(Radius.pill)),
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = MiuixTheme.colorScheme.primary,
                        backgroundColor = Color.White.copy(alpha = 0.26f),
                    ),
                    height = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun PosterCard(item: LibraryItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier,
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onClick,
        showIndication = true,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .squircleClip(13.dp)
                .libraryCover(item.key),
        ) {
            if (item.posterPath.isNotBlank()) {
                AsyncImage(
                    model = TmdbApi.posterUrl(item.posterPath, "w342"),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (item.rating > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "★ %.1f".format(item.rating),
                        fontSize = FontSize.caption,
                        color = Color(0xFFFFE59A),
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (item.mediaType == "tv") "剧集" else "电影",
                    fontSize = FontSize.caption,
                    color = Color.White,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 16.sp,
        )
        Text(
            text = buildString {
                if (item.year.isNotBlank()) append(item.year)
                if (item.mediaType == "tv" && item.seasonCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("${item.seasonCount} 季")
                }
            },
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FilterPill(label: String, active: Boolean, onClick: () -> Unit) {
    TextButton(
        text = label,
        onClick = onClick,
        modifier = Modifier.semantics { selected = active },
        colors = if (active) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        minWidth = 0.dp,
    )
}

@Composable
private fun EmptyLibrary(
    configured: Boolean,
    setupMessage: String,
    scanning: Boolean,
    error: String,
    rootName: String,
    onScan: () -> Unit,
    onConfigure: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 80.dp, start = Space.lg, end = Space.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(82.dp)
                .clip(RoundedCornerShape(Radius.lg))
                .background(MiuixTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MiuixSymbols.tune,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
        }
        Spacer(Modifier.height(Space.lg))
        Text(
            text = if (configured) "生成你的媒体库海报墙" else "先配置媒体库",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = if (configured) {
                "扫描「${rootName.ifBlank { "媒体库" }}」中的电影与剧集，自动匹配 TMDB 海报。" +
                    if (error.isNotBlank()) "\n$error" else ""
            } else {
                setupMessage
            },
            fontSize = FontSize.sub,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 21.sp,
        )
        Spacer(Modifier.height(Space.xl))
        Button(
            onClick = if (configured) onScan else onConfigure,
            enabled = !scanning,
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) { Text(if (configured) "扫描媒体库" else "去配置", color = MiuixTheme.colorScheme.onPrimary) }
    }
}

@Composable
internal fun ScanOverlay(progress: MediaLibraryScanner.Progress?, onCancel: () -> Unit) {
    OverlayDialog(
        show = true,
        title = progress?.let { "正在识别 ${it.done}/${it.total}" } ?: "正在扫描媒体库",
        summary = progress?.current ?: "读取目录与 TMDB 匹配…",
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (progress != null && progress.total > 0) {
                LinearProgressIndicator(
                    progress = (progress.done.toFloat() / progress.total).coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                CircularProgressIndicator()
            }
            Spacer(Modifier.height(Space.md))
            TextButton("停止", onClick = onCancel, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MediaDetailScreen(
    item: LibraryItem,
    onBack: () -> Unit,
    onPlay: (LibraryFile?) -> Unit,
    onOpenFolder: () -> Unit,
    onUpdate: (LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var rematchOpen by remember(item.key) { mutableStateOf(false) }
    val image = when {
        item.backdropPath.isNotBlank() -> TmdbApi.posterUrl(item.backdropPath, "w780")
        item.posterPath.isNotBlank() -> TmdbApi.posterUrl(item.posterPath, "w500")
        else -> ""
    }
    val continuation = remember(item.key) {
        AppGraph.playback.list().firstOrNull { record ->
            record.fileId.isNotEmpty() && item.files.any { it.id == record.fileId } &&
                !record.finished && record.positionMs > 5_000
        }
    }
    BackHandler(onBack = onBack)

    Box(modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        MediaDetailContent(
            item = item,
            image = image,
            continuation = continuation,
            recordFor = { id -> AppGraph.playback.list().firstOrNull { it.fileId == id } },
            onBack = onBack,
            onPlay = onPlay,
            onOpenFolder = onOpenFolder,
            onRematch = { rematchOpen = true },
        )
        if (rematchOpen) {
            RematchSheet(
                item = item,
                onDismiss = { rematchOpen = false },
                onPicked = { updated ->
                    onUpdate(updated)
                    rematchOpen = false
                },
            )
        }
    }
}

internal data class LibrarySeasonGroup(val season: Int, val files: List<LibraryFile>)

internal fun groupLibraryFilesBySeason(files: List<LibraryFile>): List<LibrarySeasonGroup> =
    files.groupBy { it.season.coerceAtLeast(0) }
        .toSortedMap()
        .map { (season, rows) ->
            LibrarySeasonGroup(season, rows.sortedWith(compareBy({ it.episode }, { it.name }, { it.id })))
        }

@Composable
private fun SeasonGroupHeader(
    season: Int,
    count: Int,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val seasonNumber = if (season == 0) "S0" else "S$season"
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xxs),
        colors = CardDefaults.defaultColors(
            color = if (expanded) MiuixTheme.colorScheme.tertiaryContainer
                else MiuixTheme.colorScheme.secondaryContainer,
        ),
        onClick = onClick,
        showIndication = true,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(Radius.sm))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    seasonNumber,
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (season == 0) "特别篇" else "第 $season 季",
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$count 集 · ${if (expanded) "点击收起" else "点击查看"}",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Icon(
                imageVector = if (expanded) MiuixSymbols.expandLess else MiuixSymbols.expandMore1,
                contentDescription = if (expanded) "收起$seasonNumber" else "展开$seasonNumber",
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

@Composable
private fun EpisodeRow(file: LibraryFile, record: PlaybackRecord?, onClick: () -> Unit) {
    val name = if (file.season > 0 && file.episode > 0) {
        "S%02dE%02d · %s".format(file.season, file.episode, file.name)
    } else file.name
    val status = if (record != null && !record.finished && record.positionMs > 0) {
        "看到 ${formatDuration(record.positionMs)}" +
            if (record.durationMs > 0) " / ${formatDuration(record.durationMs)}" else ""
    } else null
    BasicComponent(
        title = name,
        summary = status,
        onClick = onClick,
        startAction = { Icon(MiuixSymbols.play, null, Modifier.padding(end = Space.sm), tint = MiuixTheme.colorScheme.primary) },
        endActions = {
            Text(if (record?.finished == true) "已看完" else "播放", color = MiuixTheme.colorScheme.primary, fontSize = FontSize.caption)
        },
    )
}

@Composable
private fun SettingsSheet(
    items: List<LibraryItem>,
    lastScanAt: Long,
    scanning: Boolean,
    onDismiss: () -> Unit,
    onScan: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = OrganizePrefs.load(context)
    AppSheet(onDismiss = onDismiss, scrollable = true) {
        MediaSettingsContent(
            prefs = prefs,
            items = items,
            lastScanAt = lastScanAt,
            scanning = scanning,
            onScan = onScan,
            onConfigure = onConfigure,
            onClear = onClear,
        )
    }
}

@Composable
private fun RematchSheet(
    item: LibraryItem,
    onDismiss: () -> Unit,
    onPicked: (LibraryItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apiKey = remember { OrganizePrefs.load(context).apiKey }
    val store = remember { AppGraph.mediaLibraryStore }
    var mediaType by remember(item.key) { mutableStateOf(if (item.mediaType == "tv") "tv" else "movie") }
    var query by remember(item.key) { mutableStateOf(item.title) }
    var results by remember(item.key) { mutableStateOf<List<TmdbApi.Match>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(query, mediaType) {
        val term = query.trim()
        val type = mediaType
        error = ""
        results = emptyList()
        loading = false
        if (term.isEmpty() || apiKey.isBlank()) return@LaunchedEffect
        loading = true
        try {
            delay(350)
            results = AppGraph.tmdb.search(apiKey, term, null, type)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.message ?: "搜索失败"
        } finally {
            loading = false
        }
    }

    fun pick(match: TmdbApi.Match) {
        if (saving) return
        saving = true
        scope.launch {
            error = ""
            try {
                val detail = try {
                    AppGraph.tmdb.details(apiKey, match.id, match.mediaType)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null // 详情不可用时仍可采用搜索结果。
                }
                val updated = item.copy(
                    tmdbId = match.id,
                    mediaType = match.mediaType,
                    title = detail?.title?.takeIf { it.isNotBlank() } ?: match.title,
                    originalTitle = detail?.originalTitle?.takeIf { it.isNotBlank() } ?: match.originalTitle,
                    year = detail?.year?.takeIf { it.isNotBlank() } ?: match.year,
                    posterPath = detail?.posterPath?.takeIf { it.isNotBlank() } ?: match.posterPath,
                    backdropPath = detail?.backdropPath ?: item.backdropPath,
                    overview = detail?.overview ?: item.overview,
                    rating = detail?.rating ?: item.rating,
                    genres = detail?.genres ?: item.genres,
                    runtimeMinutes = detail?.runtimeMinutes ?: item.runtimeMinutes,
                    seasonCount = detail?.seasonCount ?: item.seasonCount,
                    collectionName = detail?.collectionName ?: item.collectionName,
                    updatedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) {
                    store.update { current ->
                        val existing = current.firstOrNull { it.key == updated.key }
                        check(existing != null) { "该条目已移除，请刷新媒体库" }
                        check(existing == item) { "该条目已更新，请刷新后再匹配" }
                        current.map { if (it.key == updated.key) updated else it }
                    }
                }
                onPicked(updated)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = "媒体库保存失败：${failure.message ?: "请稍后重试"}"
            } finally {
                saving = false
            }
        }
    }

    AppSheet(onDismiss = { if (!saving) onDismiss() }, allowDismiss = !saving, scrollable = true) {
        RematchContent(
            item = item,
            mediaType = mediaType,
            query = query,
            results = results,
            saving = saving,
            loading = loading,
            error = error,
            onType = { mediaType = it },
            onQuery = { query = it },
            pick = ::pick,
        )
    }
}

/** 搜索索引：中文片名 + 原名 + 文件夹名，并额外生成拼音全拼与首字母。 */
private fun searchTextOf(item: LibraryItem): String {
    val raw = "${item.title} ${item.originalTitle} ${item.folderName}"
    val pinyin = pinyinOf(raw)
    return (raw.lowercase() + " " + pinyin)
        .replace(Regex("\\s+"), "")
}

private val pinyinTransliterator: Transliterator? by lazy {
    // android.icu.text.Transliterator 自 API 29 才存在；低版本退回无拼音索引，不影响其它搜索。
    if (android.os.Build.VERSION.SDK_INT < 29) null
    else runCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
}

private fun pinyinOf(text: String): String {
    if (android.os.Build.VERSION.SDK_INT < 29) return ""
    val transliterator = pinyinTransliterator ?: return ""
    val pinyin = runCatching { transliterator.transliterate(text).lowercase() }.getOrDefault("")
    if (pinyin.isBlank()) return ""
    val syllables = pinyin.split(Regex("[^a-z]+")).filter { it.isNotBlank() }
    val initials = syllables.mapNotNull { it.firstOrNull()?.toString() }.joinToString("")
    return pinyin.replace(Regex("[^a-z]"), "") + " " + initials
}

private fun continueWatching(items: List<LibraryItem>): List<ContinueItem> {
    val byFile = items.flatMap { item -> item.files.map { it.id to item } }.toMap()
    return AppGraph.playback.list()
        .asSequence()
        .filter { it.fileId.isNotEmpty() && !it.finished && it.positionMs > 5_000 }
        .mapNotNull { record -> byFile[record.fileId]?.let { ContinueItem(it, record) } }
        .distinctBy { it.item.key }
        .take(8)
        .toList()
}

private fun playLibraryFile(item: LibraryItem, file: LibraryFile, onPlay: (PanFile, String) -> Unit) {
    val pan = PanFile(
        id = file.id,
        name = file.name,
        isFolder = false,
        size = file.size,
        downloadSize = file.size,
        modifiedAt = 0,
        createdAt = 0,
        isSystem = false,
        parentId = file.parentId,
        etag = file.etag,
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0,
        liveLink = "",
    )
    onPlay(pan, file.parentId)
}

private fun LibraryItem.toFolderFile(): PanFile = PanFile(
    id = folderId,
    name = folderName,
    isFolder = true,
    size = 0,
    downloadSize = 0,
    modifiedAt = 0,
    createdAt = 0,
    isSystem = false,
    parentId = parentId,
    etag = "",
    s3KeyFlag = "",
    downloadUrl = "",
    thumbnail = "",
    directLink = 0,
    liveSize = 0,
    liveLink = "",
)

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
internal fun MediaLibraryContent(
    bottomClearance: Dp,
    items: List<LibraryItem>,
    visible: List<LibraryItem>,
    continueItems: List<ContinueItem>,
    lastScanAt: Long,
    query: String,
    searchMode: Boolean,
    filter: String,
    ratingFirst: Boolean,
    reading: Boolean,
    scanning: Boolean,
    progress: MediaLibraryScanner.Progress?,
    scanError: String,
    configured: Boolean,
    setupMessage: String,
    rootName: String,
    modifier: Modifier = Modifier,
    onPlayMedia: (PanFile, String) -> Unit,
    onOpenOrganize: () -> Unit,
    onSearchMode: (Boolean) -> Unit,
    onQuery: (String) -> Unit,
    onFilter: (String) -> Unit,
    onToggleRating: () -> Unit,
    onDetail: (LibraryItem) -> Unit,
    onSettings: () -> Unit,
    onScan: () -> Unit,
    onCancelScan: () -> Unit,
) {
    Box(modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "媒体库",
            showTitle = !searchMode,
            actions = {
                PageIconButton(onClick = { onSearchMode(true) }) { Icon(MiuixSymbols.search, "搜索媒体库") }
                PageIconButton(onClick = onScan, enabled = !scanning) { Icon(MiuixSymbols.refresh, "重新扫描") }
                PageIconButton(onClick = onSettings) { Icon(MiuixSymbols.settings, "媒体库设置") }
            },
        ) {
            if (searchMode) {
                SearchHeader(
                    query = query,
                    onQuery = onQuery,
                    onCancel = { onSearchMode(false); onQuery("") },
                )
            } else {
                LibrarySummary(items.size, lastScanAt)
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.sm,
                    end = Space.sm,
                    bottom = bottomClearance + 18.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                if (reading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyLibrary(
                            configured = configured,
                            setupMessage = setupMessage,
                            scanning = scanning,
                            error = scanError,
                            rootName = rootName,
                            onScan = onScan,
                            onConfigure = onOpenOrganize,
                        )
                    }
                } else {
                    if (!searchMode) item(span = { GridItemSpan(maxLineSpan) }) {
                        HeroCard(
                            featured = continueItems.firstOrNull()?.item ?: items.first(),
                            continueRecord = continueItems.firstOrNull()?.record,
                            total = items.size,
                            onPlay = {
                                val first = continueItems.firstOrNull()
                                if (first != null) {
                                    val file = first.item.files.firstOrNull { it.id == first.record.fileId }
                                        ?: first.item.firstFile
                                    if (file != null) playLibraryFile(first.item, file, onPlayMedia)
                                } else {
                                    val file = items.first().firstFile
                                    if (file != null) playLibraryFile(items.first(), file, onPlayMedia)
                                }
                            },
                        )
                    }
                    // The first playback record already occupies the hero.
                    if (!searchMode && continueItems.size > 1) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SectionTitle("其他观看记录", "${continueItems.size - 1} 部")
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                contentPadding = PaddingValues(end = Space.sm),
                            ) {
                                rowItems(continueItems.drop(1), key = { it.item.key }) { row ->
                                    ContinueCard(
                                        row = row,
                                        onClick = {
                                            val file = row.item.files.firstOrNull { it.id == row.record.fileId }
                                                ?: row.item.firstFile
                                            if (file != null) playLibraryFile(row.item, file, onPlayMedia)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (searchMode) "搜索结果" else if (ratingFirst) "按评分排序" else "最近添加",
                                fontSize = FontSize.headline,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                text = "${visible.size}",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                            Spacer(Modifier.weight(1f))
                            FilterPill("评分", ratingFirst) { onToggleRating() }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            FilterPill("全部", filter == "all") { onFilter("all") }
                            FilterPill("电影", filter == "movie") { onFilter("movie") }
                            FilterPill("剧集", filter == "tv") { onFilter("tv") }
                        }
                    }
                    if (visible.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 60.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (query.isNotBlank()) "没有匹配的影片" else "这个分类还没有影片",
                                    fontSize = FontSize.sub,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    } else {
                        gridItems(visible, key = { it.key }) { item ->
                            PosterCard(item = item, onClick = { onDetail(item) })
                        }
                    }
                }
            }
        }

        if (scanning) {
            ScanOverlay(progress = progress, onCancel = onCancelScan)
        }
    }
}

@Composable
internal fun MediaDetailContent(
    item: LibraryItem,
    image: String,
    continuation: PlaybackRecord?,
    recordFor: (String) -> PlaybackRecord?,
    onBack: () -> Unit,
    onPlay: (LibraryFile?) -> Unit,
    onOpenFolder: () -> Unit,
    onRematch: () -> Unit,
) {
    var overviewExpanded by remember(item.key) { mutableStateOf(false) }
    val seasonGroups = remember(item.files) { groupLibraryFilesBySeason(item.files) }
    var openSeason by remember(item.key, seasonGroups.map { it.season }) {
        mutableStateOf(seasonGroups.singleOrNull()?.season)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item {
            // 把横幅、海报和影片信息并成一个片头，海报自然压住背景渐隐处。
            Box(Modifier.fillMaxWidth().height(334.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(236.dp)
                        .background(MiuixTheme.colorScheme.secondaryContainer),
                ) {
                    if (image.isNotBlank()) {
                        AsyncImage(
                            model = image,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.32f),
                                0.55f to Color.Transparent,
                                1f to MiuixTheme.colorScheme.background,
                            ),
                        ),
                    )
                    Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(Space.sm)) {
                        IconButton(onClick = onBack) {
                            Icon(MiuixSymbols.back, "返回", Modifier.size(23.dp))
                        }
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(168.dp)
                        .padding(horizontal = Space.md),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        Modifier.width(110.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(Radius.md))
                            .libraryCover(item.key),
                    ) {
                        if (item.posterPath.isNotBlank()) {
                            AsyncImage(
                                model = TmdbApi.posterUrl(item.posterPath, "w342"),
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(Modifier.width(Space.md))
                    Column(
                        Modifier.weight(1f).fillMaxHeight().padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Text(
                            text = item.title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 26.sp,
                        )
                        if (item.originalTitle.isNotBlank() && item.originalTitle != item.title) {
                            Text(
                                text = item.originalTitle,
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val metadata = buildString {
                            if (item.year.isNotBlank()) append(item.year)
                            if (item.mediaType == "tv" && item.seasonCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${item.seasonCount} 季")
                            }
                            if (item.runtimeMinutes > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${item.runtimeMinutes} 分钟")
                            }
                        }
                        if (metadata.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = metadata,
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.rating > 0 || item.genres.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.rating > 0) {
                                    Text(
                                        text = "★ %.1f".format(item.rating),
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                if (item.rating > 0 && item.genres.isNotBlank()) {
                                    Text("  ·  ", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                                }
                                if (item.genres.isNotBlank()) {
                                    Text(
                                        text = item.genres,
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        TextButton(
                            text = "重新匹配 TMDB",
                            onClick = onRematch,
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            minWidth = 0.dp,
                            minHeight = 30.dp,
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Button(
                        onClick = {
                            onPlay(
                                continuation?.let { record -> item.files.firstOrNull { it.id == record.fileId } }
                                    ?: item.firstFile,
                            )
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(MiuixSymbols.play, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (continuation != null) "继续播放" else "播放",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                    Button(
                        onClick = onOpenFolder,
                        modifier = Modifier.weight(1f).height(46.dp),
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            MiuixSymbols.folderFill,
                            null,
                            modifier = Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("云盘目录", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
                    }
                }
                val location = buildString {
                    if (item.folderName.isNotBlank()) append("目录：${item.folderName}")
                    if (item.collectionName.isNotBlank()) {
                        if (isNotEmpty()) append("  ·  ")
                        append("合集：${item.collectionName}")
                    }
                }
                if (location.isNotBlank()) {
                    Spacer(Modifier.height(Space.xs))
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.md))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = Space.sm, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MiuixSymbols.folderFill,
                            null,
                            modifier = Modifier.size(16.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            text = location,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (item.overview.isNotBlank()) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.xs)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.secondaryContainer)
                        .padding(Space.md),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "剧情简介",
                            fontSize = FontSize.headline,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.weight(1f))
                        if (item.overview.length > 160) {
                            TextButton(
                                text = if (overviewExpanded) "收起" else "展开",
                                onClick = { overviewExpanded = !overviewExpanded },
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.primary,
                                    disabledColor = Color.Transparent,
                                ),
                                insideMargin = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                minWidth = 0.dp,
                                minHeight = 30.dp,
                            )
                        }
                    }
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = item.overview,
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 22.sp,
                        maxLines = if (overviewExpanded) Int.MAX_VALUE else 5,
                        overflow = if (overviewExpanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (item.files.size > 1) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (item.mediaType == "tv") "剧集" else "文件",
                        fontSize = FontSize.headline,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (item.mediaType == "tv" && seasonGroups.size > 1) {
                            "${seasonGroups.size} 季 · ${item.files.size} 集"
                        } else "${item.files.size} 个",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (item.mediaType == "tv") {
                seasonGroups.forEach { group ->
                    item(key = "${item.key}-season-${group.season}") {
                        SeasonGroupHeader(
                            season = group.season,
                            count = group.files.size,
                            expanded = openSeason == group.season,
                            onClick = { openSeason = if (openSeason == group.season) null else group.season },
                        )
                    }
                    if (openSeason == group.season) {
                        itemsIndexed(
                            items = group.files,
                            key = { _, file -> "${item.key}-episode-${file.id}" },
                        ) { _, file ->
                            EpisodeRow(
                                file = file,
                                record = recordFor(file.id),
                                onClick = { onPlay(file) },
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(item.files.sortedWith(compareBy({ it.season }, { it.episode }, { it.name }))) { _, file ->
                    EpisodeRow(
                        file = file,
                        record = recordFor(file.id),
                        onClick = { onPlay(file) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaSettingsContent(
    prefs: OrganizePrefs.Config,
    items: List<LibraryItem>,
    lastScanAt: Long,
    onScan: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onClear: () -> Unit,
    scanning: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val lastScan = if (lastScanAt > 0) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(lastScanAt))
    } else "尚未扫描"
    val scanEnabled = prefs.ready && !scanning
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text("媒体库设置", fontSize = FontSize.title, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Column(
            Modifier.fillMaxWidth().background(colors.onSurface.copy(alpha = 0.055f), RoundedCornerShape(Radius.md))
                .padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Icon(MiuixSymbols.folderFill, null, Modifier.size(Control.iconLg), tint = colors.onSurface)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                    Text(
                        text = prefs.rootLabel,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (prefs.apiKey.isBlank()) "TMDB Key 未填写" else "TMDB Key 已配置",
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.fillMaxWidth().height(Control.hairline).background(colors.dividerLine))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                LibraryMetric("作品数量", "${items.size} 部")
                LibraryMetric("上次扫描", lastScan)
            }
        }
        if (!prefs.ready) {
            Text(librarySetupMessage(prefs), fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
        }
        Button(
            onClick = { onScan(false) },
            enabled = scanEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = Control.inputHeight),
            colors = ButtonDefaults.buttonColors(color = colors.onSurface, disabledColor = colors.onSurface.copy(alpha = 0.1f)),
            insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.sm),
        ) {
            val ink = if (scanEnabled) colors.surface else colors.onSurfaceVariantSummary
            Icon(MiuixSymbols.refresh, null, Modifier.size(Control.iconMd), tint = ink)
            Spacer(Modifier.width(Space.xs))
            Text(if (scanning) "扫描中…" else "增量扫描", fontSize = FontSize.callout, fontWeight = FontWeight.Medium, color = ink)
        }
        if (prefs.ready) {
            Text(
                text = if (scanning) "切换页面后，扫描会在后台继续。" else "增量扫描沿用已有匹配，切换页面后仍会继续。",
                fontSize = FontSize.caption,
                lineHeight = 18.sp,
                color = colors.onSurfaceVariantSummary,
            )
        }
        Column(Modifier.fillMaxWidth()) {
            LibrarySettingAction(
                icon = MiuixSymbols.cycle,
                title = "全量重扫",
                subtitle = "重新读取剧集列表，查找新增集数，耗时较长",
                enabled = scanEnabled,
                onClick = { onScan(true) },
            )
            LibrarySettingAction(
                icon = MiuixSymbols.settings,
                title = "整理设置",
                subtitle = "更改媒体库目录、TMDB Key 和整理规则",
                onClick = onConfigure,
            )
        }
        Spacer(Modifier.fillMaxWidth().height(Control.hairline).background(colors.dividerLine))
        LibrarySettingAction(
            icon = MiuixSymbols.delete,
            title = "清空媒体库",
            subtitle = "只清除本机海报记录，云盘文件会保留",
            destructive = true,
            onClick = onClear,
        )
    }
}

@Composable
private fun LibraryMetric(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
        Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(value, fontSize = FontSize.callout, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun LibrarySettingAction(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val tint = when {
        !enabled -> colors.disabledOnSurface
        destructive -> colors.error
        else -> colors.onSurface
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm))
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = Space.xs, vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(Control.iconMd), tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xxxs)) {
            Text(title, color = tint, fontWeight = FontWeight.Medium, fontSize = FontSize.callout)
            Text(subtitle, color = colors.onSurfaceVariantSummary, fontSize = FontSize.caption, lineHeight = 18.sp)
        }
        if (!destructive) Icon(MiuixSymbols.chevronForward, null, Modifier.size(Control.iconSm), tint = colors.onSurfaceVariantActions)
    }
}

@Composable
internal fun RematchContent(
    item: LibraryItem,
    mediaType: String,
    query: String,
    results: List<TmdbApi.Match>,
    saving: Boolean,
    loading: Boolean,
    error: String,
    onType: (String) -> Unit,
    onQuery: (String) -> Unit,
    pick: (TmdbApi.Match) -> Unit,
) {
    Text("重新匹配 TMDB", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
    Text(
        item.folderName,
        fontSize = FontSize.caption,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(Space.sm))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        FilterPill("电影", mediaType == "movie") { onType("movie") }
        FilterPill("剧集", mediaType == "tv") { onType("tv") }
    }
    Spacer(Modifier.height(Space.sm))
    CloudSearch(query, onQuery, "输入片名搜索")
    Spacer(Modifier.height(Space.sm))
    when {
        saving -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                size = 18.dp,
            )
            Spacer(Modifier.width(Space.xs))
            Text("正在保存匹配…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                size = 18.dp,
            )
            Spacer(Modifier.width(Space.xs))
            Text("搜索中…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        error.isNotBlank() -> Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
        results.isEmpty() -> Text(
            "没有结果，换个片名或切换电影 / 剧集。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    if (!saving) results.take(12).forEach { match ->
        Card(
            modifier = Modifier.fillMaxWidth() ,
            colors = CardDefaults.defaultColors(color = Color.Transparent),
            onClick = { pick(match) },
            showIndication = true,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(60.dp)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.secondaryContainer),
                ) {
                    if (match.posterPath.isNotBlank()) {
                        AsyncImage(
                            TmdbApi.posterUrl(match.posterPath, "w92"),
                            match.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        match.title,
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            if (match.year.isNotBlank()) append(match.year)
                            if (match.originalTitle.isNotBlank() && match.originalTitle != match.title) {
                                if (isNotEmpty()) append(" · ")
                                append(match.originalTitle)
                            }
                        },
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text("选择", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
            }
        }
    }
    Spacer(Modifier.height(Space.sm))
}
