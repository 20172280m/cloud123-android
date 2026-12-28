package com.cloud123.app.ui.resource

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogComment
import com.cloud123.app.data.ExtCatalogDetail
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogMagnet
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

private enum class ExtMagnetFilter(val label: String) {
    ALL("全部"),
    HD("高清"),
    SUB("含字幕"),
}

private enum class ExtSheetTab(val label: String) {
    COMMENTS("评论"),
    MAGNETS("全部磁力"),
}

private val DEFAULT_DETAIL_TINT = Color(0xFF6B4E52)

/** 从封面图采样平均色并压暗为适合白字的沉浸底色（无额外依赖）。 */
private suspend fun extractBackdropColor(
    context: android.content.Context,
    url: String,
    headers: Map<String, String>,
): Color = withContext(Dispatchers.IO) {
    if (url.isBlank()) return@withContext DEFAULT_DETAIL_TINT
    val req = ImageRequest.Builder(context)
        .data(url)
        .size(32, 32)
        .allowHardware(false)
        .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
        .build()
    val res = runCatching { Coil.imageLoader(context).execute(req) }.getOrNull()
    val bmp = (res as? SuccessResult)?.drawable?.let { (it as? BitmapDrawable)?.bitmap }
        ?: return@withContext DEFAULT_DETAIL_TINT
    sampleAverageTint(bmp)
}

private fun sampleAverageTint(bitmap: Bitmap): Color {
    val w = bitmap.width.coerceAtLeast(1)
    val h = bitmap.height.coerceAtLeast(1)
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L
    val stepX = (w / 16).coerceAtLeast(1)
    val stepY = (h / 16).coerceAtLeast(1)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val px = bitmap.getPixel(x, y)
            val a = (px ushr 24) and 0xFF
            if (a > 128) {
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
                count++
            }
            x += stepX
        }
        y += stepY
    }
    if (count == 0L) return DEFAULT_DETAIL_TINT
    var r = (rSum / count) / 255f
    var g = (gSum / count) / 255f
    var b = (bSum / count) / 255f
    // 柔化饱和度并限制明度，保证白字始终高对比度且氛围温润
    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
    val satMix = 0.72f
    r = lum + (r - lum) * satMix
    g = lum + (g - lum) * satMix
    b = lum + (b - lum) * satMix
    val targetLum = lum.coerceIn(0.24f, 0.38f)
    val scale = if (lum > 0.01f) targetLum / lum else 1f
    val fr = (r * scale * 0.85f + 0.06f).coerceIn(0.14f, 0.56f)
    val fg = (g * scale * 0.85f + 0.05f).coerceIn(0.14f, 0.52f)
    val fb = (b * scale * 0.85f + 0.06f).coerceIn(0.14f, 0.56f)
    return Color(red = fr, green = fg, blue = fb, alpha = 1f)
}

/**
 * 沉浸式扩展片库详情页（对齐官方移动端视觉结构）：
 * - 封面提取主色渐变背景 + 滚动吸顶迷你封面顶栏；
 * - 全宽大标题与 Hero 封面 + 半透明元数据卡与右上角燕尾金色评分角标；
 * - 相关分类横滑胶囊、主创/演员卡片、剧照横滑画廊、下载链接预览卡与相关推荐海报；
 * - 底部可点击/拖拽展开的评论与全部磁力抽屉，点击磁力直接拉起 SaveMagnetSheet（含 WhatsLink 预览）。
 */
@Composable
internal fun ExtCatalogDetailScreen(
    siteName: String,
    baseUrl: String,
    item: ExtCatalogItem,
    bottomClearance: Dp = 0.dp,
    reloadSignal: Int = 0,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onOpenRelated: (ExtCatalogItem) -> Unit = {},
    onSearchKeyword: (String) -> Unit = {},
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f

    var loading by remember(item.detailUrl) { mutableStateOf(true) }
    var detail by remember(item.detailUrl) { mutableStateOf<ExtCatalogDetail?>(null) }
    var errorText by remember(item.detailUrl) { mutableStateOf("") }
    var verifyUrl by remember(item.detailUrl) { mutableStateOf("") }
    var localReload by remember { mutableIntStateOf(0) }
    var filter by remember(item.detailUrl) { mutableStateOf(ExtMagnetFilter.ALL) }
    var sortBySize by remember(item.detailUrl) { mutableStateOf(false) }
    var zoomedIndex by remember { mutableStateOf<Int?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var sheetExpanded by remember(item.detailUrl) { mutableStateOf(false) }
    var sheetTab by remember(item.detailUrl) { mutableStateOf(ExtSheetTab.COMMENTS) }
    var backdropTarget by remember(item.detailUrl) { mutableStateOf(DEFAULT_DETAIL_TINT) }

    val sourceRev = ResourceSourcePrefs.revision
    val currentItem = detail?.item ?: item
    val isFav = remember(currentItem.storageKey, sourceRev) { ExtCatalogStore.isFavorite(currentItem) }

    BackHandler {
        when {
            zoomedIndex != null -> zoomedIndex = null
            menuOpen -> menuOpen = false
            sheetExpanded -> sheetExpanded = false
            else -> onClose()
        }
    }

    LaunchedEffect(item.storageKey) {
        ExtCatalogStore.recordHistory(item)
    }

    LaunchedEffect(item.detailUrl, reloadSignal, localReload) {
        loading = true
        errorText = ""
        verifyUrl = ""
        try {
            val fetched = ExtCatalogService.fetchDetail(item, baseUrl, siteName)
            detail = fetched
            ExtCatalogStore.recordHistory(fetched.item)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            errorText = verify.message ?: "该站点需要完成人工验证"
        } catch (err: Exception) {
            errorText = err.message ?: "加载详情失败"
        } finally {
            loading = false
        }
    }

    val coverUrl = currentItem.coverUrl.ifBlank { item.coverUrl }
    val coverHeaders = remember(currentItem.referer, coverUrl) {
        ExtCatalogService.imageHeadersFor(currentItem.referer, coverUrl)
    }
    LaunchedEffect(coverUrl) {
        backdropTarget = extractBackdropColor(context, coverUrl, coverHeaders)
    }

    val animatedBackdrop by animateColorAsState(
        targetValue = backdropTarget,
        animationSpec = tween(durationMillis = 420),
        label = "detailBackdrop",
    )
    val darkerBackdrop = remember(animatedBackdrop) {
        Color(
            red = (animatedBackdrop.red * 0.72f).coerceIn(0f, 1f),
            green = (animatedBackdrop.green * 0.72f).coerceIn(0f, 1f),
            blue = (animatedBackdrop.blue * 0.72f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

    val gallery = remember(detail, item) {
        (detail?.galleryUrls?.takeIf { it.isNotEmpty() } ?: item.previewImages)
    }
    val allMagnets = detail?.magnets.orEmpty()
    val shownMagnets = remember(allMagnets, filter, sortBySize) {
        val filtered = when (filter) {
            ExtMagnetFilter.ALL -> allMagnets
            ExtMagnetFilter.HD -> allMagnets.filter { it.isHd }
            ExtMagnetFilter.SUB -> allMagnets.filter { it.hasSub }
        }
        if (sortBySize) {
            filtered.sortedByDescending { ResourceSearchService.parseSizeBytes(it.sizeText) }
        } else {
            filtered
        }
    }
    val displayRating = (detail?.rating ?: 0f).takeIf { it > 0f } ?: currentItem.rating
    val displayRatingCount = (detail?.ratingCount ?: 0).takeIf { it > 0 } ?: currentItem.ratingCount
    val actors = detail?.actors.orEmpty()
    val relatedItems = detail?.relatedItems.orEmpty()
    val comments = detail?.comments.orEmpty()
    val tags = detail?.tags.orEmpty()
    val metaPairs = detail?.metaPairs.orEmpty()

    val listState = rememberLazyListState()
    val showStickyHeader by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 160
        }
    }

    fun pickMagnet(m: ExtCatalogMagnet) {
        val hash = ResourceSearchService.extractInfoHash(m.magnet) ?: m.magnet.hashCode().toString()
        onPickItem(
            ResourceSearchItem(
                id = "ext_$hash",
                sourceId = "ext_catalog",
                sourceName = siteName,
                title = m.title,
                magnet = m.magnet,
                sizeText = m.sizeText,
                dateText = m.dateText,
                detailUrl = currentItem.detailUrl,
            ),
        )
    }

    val sheetSurface = if (isDark) Color(0xFF1A1A1F) else Color(0xFFFAFAFC)
    val sheetInk = if (isDark) Color.White else Color(0xFF1C1C21)
    val sheetMuted = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF6B7280)
    val accentPink = if (isDark) Color(0xFFEC6F8C) else Color(0xFFBA3C5B)
    val sheetPeek = bottomClearance + 30.dp

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(animatedBackdrop, darkerBackdrop))),
    ) {
        val expandedSheetHeight = (maxHeight * 0.64f).coerceAtLeast(360.dp)
        val sheetHeight by animateDpAsState(
            targetValue = if (sheetExpanded) expandedSheetHeight else sheetPeek,
            animationSpec = tween(durationMillis = 280),
            label = "detailSheetHeight",
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // 沉浸式顶栏（滚动时淡入缩略封面 + 番号标题）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (showStickyHeader) animatedBackdrop.copy(alpha = 0.94f) else Color.Transparent)
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.back, contentDescription = "返回", tint = Color.White, modifier = Modifier.size(22.dp))
                }

                if (showStickyHeader) {
                    if (coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = remember(coverUrl, coverHeaders) {
                                ImageRequest.Builder(context)
                                    .data(coverUrl)
                                    .apply { coverHeaders.forEach { (k, v) -> addHeader(k, v) } }
                                    .crossfade(true)
                                    .build()
                            },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(width = 28.dp, height = 38.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.2f)),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentItem.code.ifBlank { siteName },
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentItem.title,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (currentItem.code.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { onSearchKeyword(currentItem.code) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.search, contentDescription = "搜索同编号", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable {
                            val nowFav = ExtCatalogStore.toggleFavorite(currentItem)
                            onShowToast(if (nowFav) "已加入我的关注" else "已取消关注")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFav) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                        contentDescription = if (isFav) "取消关注" else "加入关注",
                        tint = if (isFav) Color(0xFFFFB4C6) else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = !menuOpen },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.more, contentDescription = "更多", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            // 可滚动详情主体
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = Space.md,
                    end = Space.md,
                    top = 4.dp,
                    bottom = sheetPeek + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 大标题 + 全宽 Hero 封面
                item(key = "hero") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = currentItem.title,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 27.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.48f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.25f))
                                .clickable { if (gallery.isNotEmpty()) zoomedIndex = 0 },
                        ) {
                            if (coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = remember(coverUrl, coverHeaders) {
                                        ImageRequest.Builder(context)
                                            .data(coverUrl)
                                            .apply { coverHeaders.forEach { (k, v) -> addHeader(k, v) } }
                                            .crossfade(true)
                                            .build()
                                    },
                                    contentDescription = currentItem.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    MiuixSymbols.image,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.4f),
                                    modifier = Modifier.size(36.dp).align(Alignment.Center),
                                )
                            }
                            // 右下角快捷播放/链接图标（点击展开全部磁力抽屉）
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.56f))
                                    .clickable {
                                        sheetTab = ExtSheetTab.MAGNETS
                                        sheetExpanded = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(MiuixSymbols.play, contentDescription = "查看下载链接", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // 半透明深色元数据卡 + 右上角金色丝带评分角标
                item(key = "meta_card") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.24f))
                                .padding(
                                    start = 14.dp,
                                    top = 14.dp,
                                    bottom = 14.dp,
                                    end = if (displayRating > 0f) 76.dp else 14.dp,
                                ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (currentItem.code.isNotBlank()) {
                                ExtMetaRow(
                                    label = "编号",
                                    value = currentItem.code,
                                    clickable = true,
                                    onClick = { onSearchKeyword(currentItem.code) },
                                )
                            }
                            if (currentItem.date.isNotBlank() && metaPairs.none { it.first.contains("日期") }) {
                                ExtMetaRow(label = "发行日期", value = currentItem.date)
                            }
                            val shownMetaPairs = metaPairs.filterNot { (k, _) ->
                                currentItem.code.isNotBlank() &&
                                    (k.contains("番號") || k.contains("番号") || k.contains("編號") || k.contains("编号"))
                            }
                            shownMetaPairs.forEach { (k, v) ->
                                val isMulti = v.contains(',') || v.contains('，') || v.contains('、')
                                val isLinkable = !isMulti && (
                                    k.contains("导演") || k.contains("導演") ||
                                        k.contains("制作") || k.contains("製作") ||
                                        k.contains("系列") || k.contains("片商") ||
                                        k.contains("类别") || k.contains("類別") ||
                                        k.contains("发行") || k.contains("發行") ||
                                        k.contains("演员") || k.contains("演員")
                                    )
                                ExtMetaRow(
                                    label = k,
                                    value = v,
                                    clickable = isLinkable,
                                    onClick = { onSearchKeyword(v) },
                                )
                            }
                            if (displayRatingCount > 0 && shownMetaPairs.none { it.first.contains("評分") || it.first.contains("评分") }) {
                                ExtMetaRow(label = "评分", value = "共 ${displayRatingCount} 人评分")
                            }
                            if (metaPairs.isEmpty() && currentItem.code.isBlank() && detail?.description.orEmpty().isNotBlank()) {
                                Text(
                                    text = detail?.description.orEmpty(),
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (displayRating > 0f) {
                            ExtScoreRibbonBadge(
                                label = siteName.take(4).ifBlank { "评分" },
                                score = String.format(Locale.US, "%.1f", displayRating),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 14.dp),
                            )
                        }
                    }
                }

                // 相关分类横滑胶囊
                if (tags.isNotEmpty()) {
                    item(key = "tags_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "相关分类",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                            tags.forEach { tag ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(Color.Black.copy(alpha = 0.24f))
                                        .clickable { onSearchKeyword(tag) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(text = tag, color = Color.White, fontSize = 12.5.sp)
                                    Icon(
                                        MiuixSymbols.chevronForward,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 演员/主创横滑白卡
                if (actors.isNotEmpty()) {
                    item(key = "actors_row") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "演员",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(actors, key = { it.name }) { actor ->
                                    ExtActorCard(
                                        actor = actor,
                                        referer = currentItem.referer,
                                        onClick = { onSearchKeyword(actor.name) },
                                    )
                                }
                            }
                        }
                    }
                }

                // 剧照横滑画廊
                if (gallery.isNotEmpty()) {
                    item(key = "stills_row") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "剧照",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.xs))
                                        .clickable { zoomedIndex = 0 }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "全部 ${gallery.size}",
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 12.5.sp,
                                    )
                                    Icon(
                                        MiuixSymbols.chevronForward,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.78f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(gallery) { idx, url ->
                                    val headers = remember(currentItem.referer, url) {
                                        ExtCatalogService.imageHeadersFor(currentItem.referer, url)
                                    }
                                    AsyncImage(
                                        model = remember(url, headers) {
                                            ImageRequest.Builder(context)
                                                .data(url)
                                                .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                                                .crossfade(true)
                                                .build()
                                        },
                                        contentDescription = "剧照 ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 216.dp, height = 132.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.22f))
                                            .clickable { zoomedIndex = idx },
                                    )
                                }
                            }
                        }
                    }
                }

                // 下载链接半透明预览卡
                item(key = "downloads_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.24f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "下载链接",
                                color = Color.White,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        sheetTab = ExtSheetTab.MAGNETS
                                        sheetExpanded = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    MiuixSymbols.expandDiagonal,
                                    contentDescription = "展开全部链接",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        when {
                            loading -> Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("正在解析下载链接…", color = Color.White.copy(alpha = 0.82f), fontSize = 12.5.sp)
                            }
                            errorText.isNotBlank() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(errorText, color = Color.White.copy(alpha = 0.85f), fontSize = 12.5.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (verifyUrl.isNotBlank()) {
                                        TextButton(
                                            text = "去网页验证",
                                            colors = ButtonDefaults.textButtonColorsPrimary(),
                                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                                            onClick = { onVerifySite(verifyUrl) },
                                        )
                                    }
                                    TextButton(
                                        text = "重试",
                                        colors = ButtonDefaults.textButtonColors(),
                                        insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                                        onClick = { localReload += 1 },
                                    )
                                }
                            }
                            allMagnets.isEmpty() -> Text(
                                text = "当前详情页未解析到磁力链接",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.5.sp,
                            )
                            else -> allMagnets.take(4).forEach { m ->
                                ExtInlineMagnetRow(
                                    magnet = m,
                                    onClick = { pickMagnet(m) },
                                )
                            }
                        }
                    }
                }

                // 相关推荐竖版海报行
                if (relatedItems.isNotEmpty()) {
                    item(key = "related_row") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "你可能也喜欢",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(relatedItems, key = { it.storageKey }) { rel ->
                                    ExtRelatedPosterCard(
                                        item = rel,
                                        onClick = { onOpenRelated(rel) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 右上角轻量溢出菜单
        if (menuOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { menuOpen = false },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 52.dp, end = 12.dp)
                    .width(136.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(sheetSurface)
                    .border(0.6.dp, sheetInk.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
            ) {
                ExtMenuActionRow("刷新详情", sheetInk) {
                    menuOpen = false
                    localReload += 1
                }
                ExtMenuActionRow("网页打开", sheetInk) {
                    menuOpen = false
                    onVerifySite(verifyUrl.ifBlank { currentItem.detailUrl })
                }
                ExtMenuActionRow("复制详情链接", sheetInk) {
                    menuOpen = false
                    clipboard.setText(AnnotatedString(currentItem.detailUrl))
                    onShowToast("已复制详情页链接")
                }
            }
        }

        // 底部可拖拽/点击展开的抽屉面板（评论 | 全部磁力）
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(sheetSurface),
        ) {
            // 把手（轻点切换展开/收起，上下拖动控制）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(sheetExpanded) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (dragAmount < -18f && !sheetExpanded) sheetExpanded = true
                            else if (dragAmount > 18f && sheetExpanded) sheetExpanded = false
                        }
                    }
                    .clickable { sheetExpanded = !sheetExpanded },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(sheetInk.copy(alpha = 0.25f)),
                )
            }

            if (sheetExpanded) {
                // 抽屉 Tab 行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExtSheetTab.entries.forEach { t ->
                        val selected = sheetTab == t
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable { sheetTab = t }
                                .padding(vertical = 4.dp),
                        ) {
                            Text(
                                text = if (t == ExtSheetTab.MAGNETS && allMagnets.isNotEmpty()) {
                                    "${t.label} (${allMagnets.size})"
                                } else {
                                    t.label
                                },
                                color = if (selected) accentPink else sheetMuted,
                                fontSize = 14.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (selected) accentPink else Color.Transparent),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "收起",
                        color = sheetMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.xs))
                            .clickable { sheetExpanded = false }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                when (sheetTab) {
                    ExtSheetTab.COMMENTS -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = Space.md,
                                end = Space.md,
                                top = 8.dp,
                                bottom = bottomClearance + Space.lg,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (comments.isEmpty()) {
                                item {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(sheetInk.copy(alpha = 0.045f))
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (detail?.description.orEmpty().isNotBlank()) "影片简介" else "暂无评论",
                                            color = sheetInk,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = detail?.description.orEmpty()
                                                .ifBlank { "当前站点页面未解析到评论内容，可切到「全部磁力」浏览或转存资源。" },
                                            color = sheetMuted,
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                        )
                                    }
                                }
                            } else {
                                items(comments) { c ->
                                    ExtCommentCard(c, sheetInk, sheetMuted)
                                }
                            }
                        }
                    }
                    ExtSheetTab.MAGNETS -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = Space.md, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ExtMagnetFilter.entries.forEach { f ->
                                ToolbarPill(f.label, enabled = true, selected = filter == f) { filter = f }
                            }
                            ToolbarPill(if (sortBySize) "按体积" else "默认序", enabled = true, selected = sortBySize) {
                                sortBySize = !sortBySize
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = Space.md,
                                end = Space.md,
                                top = 4.dp,
                                bottom = bottomClearance + Space.lg,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (shownMagnets.isEmpty()) {
                                item {
                                    Text(
                                        text = "暂无符合条件的磁力链接",
                                        color = sheetMuted,
                                        fontSize = 12.5.sp,
                                        modifier = Modifier.padding(vertical = Space.sm),
                                    )
                                }
                            } else {
                                itemsIndexed(shownMagnets, key = { idx, m -> "${idx}_${m.magnet.hashCode()}" }) { _, m ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(sheetInk.copy(alpha = 0.045f))
                                            .clickable { pickMagnet(m) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = m.title,
                                            color = sheetInk,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (m.isHd) ExtOutlinedTag("高清", Color(0xFF059669))
                                            if (m.hasSub) ExtOutlinedTag("字幕", Color(0xFFD97706))
                                            if (m.sizeText.isNotBlank()) {
                                                Text(m.sizeText, color = sheetMuted, fontSize = 11.5.sp)
                                            }
                                            if (m.dateText.isNotBlank()) {
                                                Text(m.dateText, color = sheetMuted, fontSize = 11.sp)
                                            }
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                text = "复制",
                                                color = accentPink,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(Radius.pill))
                                                    .clickable {
                                                        clipboard.setText(AnnotatedString(m.magnet))
                                                        onShowToast("已复制磁力链接")
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 剧照全屏轮播弹窗
    val startIdx = zoomedIndex
    if (startIdx != null && gallery.isNotEmpty()) {
        val safeStart = startIdx.coerceIn(0, gallery.lastIndex)
        val pagerState = rememberPagerState(initialPage = safeStart, pageCount = { gallery.size })
        OverlayDialog(
            show = true,
            title = "剧照 ${pagerState.currentPage + 1} / ${gallery.size}",
            onDismissRequest = { zoomedIndex = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 420.dp)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(Color.Black.copy(alpha = 0.90f)),
                ) { i ->
                    val url = gallery[i]
                    val headers = remember(currentItem.referer, url) {
                        ExtCatalogService.imageHeadersFor(currentItem.referer, url)
                    }
                    AsyncImage(
                        model = remember(url, headers) {
                            ImageRequest.Builder(context)
                                .data(url)
                                .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                                .crossfade(true)
                                .build()
                        },
                        contentDescription = "剧照 ${i + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                TextButton(
                    text = "关闭",
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(),
                    onClick = { zoomedIndex = null },
                )
            }
        }
    }
}

@Composable
private fun ExtMetaRow(
    label: String,
    value: String,
    clickable: Boolean = false,
    onClick: () -> Unit = {},
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "$label：",
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 13.5.sp,
            textDecoration = if (clickable) TextDecoration.Underline else TextDecoration.None,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = if (clickable) Modifier.clickable(onClick = onClick) else Modifier,
        )
    }
}

/** 燕尾金色评分丝带角标（对齐官方详情页右上角标）。 */
@Composable
private fun ExtScoreRibbonBadge(
    label: String,
    score: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(width = 50.dp, height = 62.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val notch = 11.dp.toPx()
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, h)
                lineTo(w / 2f, h - notch)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = path,
                brush = Brush.verticalGradient(listOf(Color(0xFFF0C258), Color(0xFFD59B2C))),
            )
        }
        Column(
            modifier = Modifier.padding(top = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Text(
                text = score,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 22.sp,
            )
        }
    }
}

@Composable
private fun ExtActorCard(
    actor: ExtCatalogActor,
    referer: String,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var triedAlternate by remember(actor.avatarUrl) { mutableStateOf(false) }
    var loadFailed by remember(actor.avatarUrl) { mutableStateOf(false) }
    val alternateUrl = remember(actor.avatarUrl) { ExtCatalogService.alternateAvatarUrl(actor.avatarUrl) }
    val activeUrl = if (!triedAlternate) actor.avatarUrl else alternateUrl
    val headers = remember(referer, activeUrl) {
        ExtCatalogService.imageHeadersFor(referer, activeUrl)
    }
    Column(
        modifier = Modifier
            .width(102.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.96f))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(Color(0xFFE5E7EB)),
            contentAlignment = Alignment.Center,
        ) {
            if (activeUrl.isNotBlank() && !loadFailed) {
                AsyncImage(
                    model = remember(activeUrl, headers) {
                        ImageRequest.Builder(context)
                            .data(activeUrl)
                            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = actor.name,
                    contentScale = ContentScale.Crop,
                    onError = {
                        if (!triedAlternate && alternateUrl.isNotBlank()) {
                            triedAlternate = true
                        } else {
                            loadFailed = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = actor.name.take(1),
                    color = Color(0xFF4B5563),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = actor.name,
            color = Color(0xFF1F2937),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ExtInlineMagnetRow(
    magnet: ExtCatalogMagnet,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = magnet.title,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (magnet.isHd) ExtOutlinedTag("高清", Color(0xFF86EFAC))
        if (magnet.hasSub) ExtOutlinedTag("字幕", Color(0xFFFDBA74))
        if (magnet.sizeText.isNotBlank()) {
            Text(
                text = magnet.sizeText,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        if (magnet.dateText.isNotBlank()) {
            Text(
                text = magnet.dateText,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.5.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ExtOutlinedTag(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(0.8.dp, color.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ExtRelatedPosterCard(
    item: ExtCatalogItem,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val headers = remember(item.referer, item.coverUrl) {
        ExtCatalogService.imageHeadersFor(item.referer, item.coverUrl)
    }
    Column(
        modifier = Modifier
            .width(102.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AsyncImage(
            model = remember(item.coverUrl, headers) {
                ImageRequest.Builder(context)
                    .data(item.coverUrl)
                    .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                    .crossfade(true)
                    .build()
            },
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.69f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
        )
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.code.isNotBlank()) {
            Text(
                text = item.code,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ExtCommentCard(
    comment: ExtCatalogComment,
    ink: Color,
    muted: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ink.copy(alpha = 0.045f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = comment.author,
            color = Color(0xFFB45309),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = comment.content,
            color = ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (comment.rating > 0f) {
                val filled = (comment.rating / 2f).roundToInt().coerceIn(0, 5)
                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(5) { i ->
                        Icon(
                            imageVector = MiuixSymbols.starFill,
                            contentDescription = null,
                            tint = if (i < filled) Color(0xFFD97706) else ink.copy(alpha = 0.16f),
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            if (comment.date.isNotBlank()) {
                Text(text = comment.date, color = muted, fontSize = 11.sp)
            }
            if (comment.likes > 0) {
                Text(text = "赞 ${comment.likes}", color = muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ExtMenuActionRow(
    text: String,
    ink: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text = text, color = ink, fontSize = 13.sp)
    }
}
