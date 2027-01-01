package com.cloud123.app.ui.resource

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogCollection
import com.cloud123.app.data.ExtCatalogComment
import com.cloud123.app.data.ExtCatalogDetail
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogMagnet
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ExtImageDecoder
import com.cloud123.app.data.ExtImageLoader
import com.cloud123.app.data.ExtSourcePlugin
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.data.ExtTitleTranslator
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceLinkTools
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.data.WhatsLinkPreview
import com.cloud123.app.data.WhatsLinkService
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
    LTX("LTX"),
}

internal enum class ExtMagnetSort(val label: String) {
    DEFAULT("默认序"),
    SIZE("按体积"),
    DATE("按日期"),
}

internal fun filterAndSortExtMagnets(
    magnets: List<ExtCatalogMagnet>,
    filterHd: Boolean,
    filterSub: Boolean,
    sort: ExtMagnetSort,
    filterLtx: Boolean = false,
): List<ExtCatalogMagnet> {
    val filtered = magnets.filter { m ->
        (!filterHd || m.isHd) && (!filterSub || m.hasSub) && (!filterLtx || m.isLtx)
    }
    return when (sort) {
        ExtMagnetSort.DEFAULT -> filtered
        ExtMagnetSort.SIZE -> filtered.sortedByDescending { ResourceLinkTools.parseSizeBytes(it.sizeText) }
        ExtMagnetSort.DATE -> filtered.sortedByDescending {
            it.dateText.replace("-", "").replace("/", "").filter(Char::isDigit).take(8).toLongOrNull() ?: 0L
        }
    }
}

internal fun cleanMagnetRowTitle(title: String, sizeText: String): String {
    val noExt = title.trim().removeSuffix(".torrent").trim()
    val cleaned = if (sizeText.isNotBlank()) {
        noExt.replace(sizeText, "")
            .replace(Regex("\\s*,\\s*\\d+\\s*(?:files?|個文件|个文件)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[-–—,，]?\\s*\\d+(?:\\.\\d+)?\\s*(?:GB|MB|GiB|MiB|TB|TiB)$", RegexOption.IGNORE_CASE), "")
            .trim(' ', '-', '–', '—', ',', '，')
    } else {
        noExt
    }
    return cleaned.ifBlank { noExt.ifBlank { title.trim() } }
}

internal fun resolveMagnetExtraBadges(magnet: ExtCatalogMagnet): List<String> {
    val covered = buildSet {
        if (magnet.isHd) {
            add("高清")
            add("hd")
        }
        if (magnet.hasSub) {
            add("字幕")
            add("中字")
            add("subtitle")
            add("sub")
            add("cnsub")
        }
        if (magnet.isLtx) {
            add("ltx")
        }
    }
    val noise = setOf("下载", "下載", "磁力", "有资源", "有資源", "dl", "复制", "複製")
    return magnet.tags
        .map { it.trim() }
        .filter { t ->
            if (t.isEmpty()) return@filter false
            val low = t.lowercase(Locale.ROOT)
            low !in covered && low !in noise
        }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(2)
}

private enum class ExtSheetTab(val label: String) {
    COMMENTS("评论"),
    MAGNETS("全部磁力"),
}

// 中性深岩灰默认底色，避免进入详情页首帧出现突兀的红棕→冷蓝跳色
private val DEFAULT_DETAIL_TINT = Color(0xFF2F3540)
private val detailTintCache = LruCache<String, Color>(64)
internal val extDetailPageCache = LruCache<String, ExtCatalogDetail>(24)

private fun peekCachedBackdropColor(
    context: android.content.Context,
    url: String,
): Color? {
    if (url.isBlank()) return null
    detailTintCache.get(url)?.let { return it }
    val memCache = ExtImageLoader.get(context).memoryCache ?: return null
    val bmp = memCache[MemoryCache.Key(url)]?.bitmap
        ?: memCache.keys.firstOrNull { it.key == url }?.let { memCache[it]?.bitmap }
        ?: return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
        return null
    }
    return sampleAverageTint(bmp).also { detailTintCache.put(url, it) }
}

/** 计算页内「评论 | 全部磁力」分区标题在详情 LazyColumn 中的索引，确保跳转定位准确。 */
internal fun resolveInlineSectionIndex(
    hasTags: Boolean,
    hasActors: Boolean,
    hasGallery: Boolean,
    hasActorItems: Boolean = false,
    hasRelated: Boolean,
): Int = 3 +
    (if (hasTags) 1 else 0) +
    (if (hasActors) 1 else 0) +
    (if (hasGallery) 1 else 0) +
    (if (hasActorItems) 1 else 0) +
    (if (hasRelated) 1 else 0)

/** 为详情页图片选择稳定的 Referer：列表已展示的图片固定沿用初始来源，避免详情返回时重建请求导致闪烁。 */
internal fun resolveDetailImageReferer(
    url: String,
    initialReferer: String,
    detailReferer: String,
    itemPreviewUrls: Set<String>,
): String = if (url in itemPreviewUrls && initialReferer.isNotBlank()) {
    initialReferer
} else {
    detailReferer.ifBlank { initialReferer }
}

internal data class ResolvedDetailImage(
    val effectiveUrl: String,
    val fallbackUrl: String?,
)

internal fun shouldApplyExtMirror(
    url: String,
    plugin: ExtSourcePlugin? = ExtSourcePluginEngine.activeOrNull(),
): Boolean {
    val rawHost = runCatching { java.net.URI(url).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
    if (rawHost.isBlank()) return false
    val pluginHosts = buildList {
        plugin?.baseUrl?.let { add(it) }
        plugin?.webBaseUrl?.let { add(it) }
        plugin?.fallbackBaseUrls?.let { addAll(it) }
        plugin?.image?.baseUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.mapNotNull { runCatching { java.net.URI(it).host?.lowercase(Locale.ROOT) }.getOrNull() }.toSet()
    val pluginImgHost = plugin?.image?.baseUrl?.let {
        runCatching { java.net.URI(it).host?.lowercase(Locale.ROOT) }.getOrNull()
    }.orEmpty()
    // 站点封面/竖封/剧照/头像原图或站点图床请求走镜像前缀改写；WhatsLink 等第三方预览图直连原图。
    return rawHost == pluginImgHost ||
        rawHost in pluginHosts ||
        "/covers/" in url ||
        "/small_covers/" in url ||
        "/thumbs/" in url ||
        "/small_thumbs/" in url ||
        "/samples/" in url ||
        "/avatars/" in url
}

internal fun resolveDetailImageUrls(
    url: String,
    applyMirror: Boolean = true,
    plugin: ExtSourcePlugin? = ExtSourcePluginEngine.activeOrNull(),
    mirrorPrefixOverride: String? = null,
): ResolvedDetailImage {
    val cleanUrl = url.trim()
    if (cleanUrl.isEmpty()) return ResolvedDetailImage("", null)
    val mirrorPrefix = (mirrorPrefixOverride
        ?: plugin?.image?.mirrorPrefix?.takeIf { it.isNotBlank() }
        ?: ResourceSourcePrefs.loadExtImageMirrorPrefix()).trim()
    val pathReplacements = plugin?.image?.pathReplacements.orEmpty()
    val effectiveUrl = if (applyMirror && mirrorPrefix.isNotEmpty() && shouldApplyExtMirror(cleanUrl, plugin)) {
        ExtImageDecoder.rewriteWithMirrorPrefix(cleanUrl, mirrorPrefix, pathReplacements)
    } else {
        cleanUrl
    }
    // 经过 portraitCoverOf 改写后的 /small_covers/ 在原站静态图床通常不存在，回退时还原为 /thumbs/。
    val fallbackUrl = when {
        effectiveUrl != cleanUrl -> {
            if ("/small_covers/" in cleanUrl) cleanUrl.replace("/small_covers/", "/thumbs/") else cleanUrl
        }
        applyMirror && "/small_covers/" in cleanUrl -> cleanUrl.replace("/small_covers/", "/thumbs/")
        else -> null
    }
    return ResolvedDetailImage(effectiveUrl = effectiveUrl, fallbackUrl = fallbackUrl)
}

internal fun buildDetailImageRequest(
    context: android.content.Context,
    url: String,
    headers: Map<String, String>,
    placeholderKey: String = url,
    applyMirror: Boolean = true,
): ImageRequest {
    val resolved = resolveDetailImageUrls(url = url, applyMirror = applyMirror)
    val effectiveUrl = resolved.effectiveUrl
    return ImageRequest.Builder(context)
        .data(effectiveUrl)
        .apply {
            if (headers.isNotEmpty()) {
                headers.forEach { (k, v) -> addHeader(k, v) }
            }
            val fallback = resolved.fallbackUrl
            if (!fallback.isNullOrBlank() && fallback != effectiveUrl) {
                addHeader(ExtImageDecoder.HEADER_FALLBACK_URL, fallback)
            }
        }
        .memoryCacheKey(effectiveUrl)
        .placeholderMemoryCacheKey(placeholderKey.ifBlank { null })
        .crossfade(false)
        .build()
}

/** 从封面图采样平均色并压暗为适合白字的沉浸底色（无额外依赖）。 */
private suspend fun extractBackdropColor(
    context: android.content.Context,
    rawUrl: String,
    headers: Map<String, String>,
): Color = withContext(Dispatchers.IO) {
    if (rawUrl.isBlank()) return@withContext DEFAULT_DETAIL_TINT
    val plugin = ExtSourcePluginEngine.activeOrNull()
    val mirrorPrefix = plugin?.image?.mirrorPrefix?.takeIf { it.isNotBlank() }
        ?: ResourceSourcePrefs.loadExtImageMirrorPrefix()
    val mirrorUrl = ExtImageDecoder.rewriteWithMirrorPrefix(
        rawUrl,
        mirrorPrefix,
        plugin?.image?.pathReplacements.orEmpty(),
    )
    detailTintCache.get(rawUrl)?.let { return@withContext it }
    val memCache = ExtImageLoader.get(context).memoryCache
    val cachedBmp = memCache?.get(MemoryCache.Key(mirrorUrl))?.bitmap
        ?: memCache?.get(MemoryCache.Key(rawUrl))?.bitmap
    if (cachedBmp != null) {
        val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && cachedBmp.config == Bitmap.Config.HARDWARE) {
            runCatching { cachedBmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        } else {
            cachedBmp
        }
        if (readable != null) {
            val tint = sampleAverageTint(readable)
            if (readable !== cachedBmp) readable.recycle()
            detailTintCache.put(rawUrl, tint)
            return@withContext tint
        }
    }
    val req = ImageRequest.Builder(context)
        .data(mirrorUrl)
        .size(32, 32)
        .allowHardware(false)
        // 禁止写回内存缓存，防止 32x32 采样图覆盖同 URL 的高清封面缓存引发闪屏重解码
        .memoryCachePolicy(CachePolicy.DISABLED)
        .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
        .build()
    val res = runCatching { ExtImageLoader.get(context).execute(req) }.getOrNull()
    val bmp = (res as? SuccessResult)?.drawable?.let { (it as? BitmapDrawable)?.bitmap }
        ?: return@withContext DEFAULT_DETAIL_TINT
    sampleAverageTint(bmp).also { detailTintCache.put(rawUrl, it) }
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
 * - 底部可点击/拖拽展开的评论与全部磁力抽屉，点击磁力按设置播放或转存，更多操作可单独预览、分享。
 */
@Composable
internal fun ExtCatalogDetailScreen(
    siteName: String,
    baseUrl: String,
    visit: ExtOverlayEntry.Detail,
    bottomClearance: Dp = 0.dp,
    reloadSignal: Int = 0,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onManualSave: (ResourceSearchItem) -> Unit,
    onOpenRelated: (ExtCatalogItem) -> Unit = {},
    onOpenActor: (ExtCatalogActor, String) -> Unit = { _, _ -> },
    onOpenCollection: (ExtCatalogCollection) -> Unit = {},
    onSearchKeyword: (String) -> Unit = {},
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val item = visit.item
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f

    val detailCacheKey = remember(baseUrl, item.detailUrl, item.storageKey) {
        "$baseUrl|${item.detailUrl.ifBlank { item.storageKey }}"
    }
    val cachedDetail = remember(detailCacheKey) { extDetailPageCache.get(detailCacheKey) }

    var loading by remember(detailCacheKey) { mutableStateOf(cachedDetail == null) }
    var detail by remember(detailCacheKey) { mutableStateOf(cachedDetail) }
    var errorText by remember(detailCacheKey) { mutableStateOf("") }
    var verifyUrl by remember(detailCacheKey) { mutableStateOf("") }
    var localReload by remember(detailCacheKey) { mutableIntStateOf(0) }
    var handledReloadSignal by remember(detailCacheKey) { mutableIntStateOf(reloadSignal) }
    var handledLocalReload by remember(detailCacheKey) { mutableIntStateOf(0) }
    var filter by remember(item.detailUrl) { mutableStateOf(ExtMagnetFilter.ALL) }
    var magnetSort by remember(item.detailUrl) { mutableStateOf(ExtMagnetSort.DEFAULT) }
    var magnetsExpanded by remember(item.detailUrl) { mutableStateOf(false) }
    var zoomedIndex by remember { mutableStateOf<Int?>(null) }
    var photoBrowserMode by remember { mutableStateOf(ExtPhotoViewMode.GALLERY) }
    var previewMagnet by remember { mutableStateOf<ExtCatalogMagnet?>(null) }
    var actionMagnet by remember { mutableStateOf<ExtCatalogMagnet?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val scrollScope = rememberCoroutineScope()
    var sheetTab by remember(item.detailUrl) { mutableStateOf(ExtSheetTab.COMMENTS) }
    var backdropTarget by remember(item.detailUrl) {
        mutableStateOf(peekCachedBackdropColor(context, item.coverUrl) ?: DEFAULT_DETAIL_TINT)
    }

    val sourceRev = ResourceSourcePrefs.revision
    val currentItem = detail?.item ?: item
    var showShelf by remember(currentItem.storageKey) { mutableStateOf(false) }
    if (showShelf) PluginSaveSheet(currentItem) { showShelf = false }
    val isFav = remember(currentItem.storageKey, sourceRev) { ExtCatalogStore.isFavorite(currentItem) }
    val autoTranslatePref = remember(sourceRev) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
    val titleNeedsTranslation = remember(currentItem.title, currentItem.code) {
        ExtTitleTranslator.needsTranslation(currentItem.title, currentItem.code)
    }
    var showTranslatedTitle by remember(item.detailUrl, autoTranslatePref) { mutableStateOf(autoTranslatePref) }
    var translatingTitle by remember(item.detailUrl) { mutableStateOf(false) }
    var manualTranslateClick by remember(item.detailUrl) { mutableIntStateOf(0) }
    val titleCacheRev = ExtTitleTranslator.cacheRevision
    val displayHeroTitle = remember(currentItem.title, showTranslatedTitle, titleCacheRev) {
        ExtTitleTranslator.displayTitle(currentItem.title, showTranslatedTitle)
    }

    LaunchedEffect(currentItem.title, currentItem.code, showTranslatedTitle, manualTranslateClick) {
        if (!showTranslatedTitle || !titleNeedsTranslation) return@LaunchedEffect
        if (ExtTitleTranslator.getCached(currentItem.title) != null) return@LaunchedEffect
        val isManual = manualTranslateClick > 0
        translatingTitle = true
        try {
            val out = ExtTitleTranslator.translateTitle(currentItem.title, currentItem.code)
            if (isManual && out.isNullOrBlank()) {
                onShowToast("翻译失败，请稍后重试或检查 AI 字幕配置")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (isManual) onShowToast(err.message ?: "翻译失败")
        } finally {
            translatingTitle = false
            manualTranslateClick = 0
        }
    }

    BackHandler {
        when {
            zoomedIndex != null -> zoomedIndex = null
            menuOpen -> menuOpen = false
            else -> onClose()
        }
    }

    LaunchedEffect(item.storageKey) {
        ExtCatalogStore.recordHistory(item)
    }

    LaunchedEffect(detailCacheKey, reloadSignal, localReload) {
        val forceRefresh = reloadSignal != handledReloadSignal || localReload != handledLocalReload
        handledReloadSignal = reloadSignal
        handledLocalReload = localReload
        if (!forceRefresh && detail != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorText = ""
        verifyUrl = ""
        try {
            val fetched = ExtCatalogService.fetchDetail(item, baseUrl, siteName)
            detail = fetched
            extDetailPageCache.put(detailCacheKey, fetched)
            ExtCatalogStore.recordHistory(fetched.item)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (login: com.cloud123.app.data.ExtLoginRequiredException) {
            verifyUrl = login.loginUrl.ifBlank { baseUrl }
            errorText = "请先登录站点账号"
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            errorText = verify.message ?: "该站点需要完成人工验证"
        } catch (err: Exception) {
            errorText = err.message ?: "加载详情失败"
        } finally {
            loading = false
        }
    }

    val initialReferer = remember(item.detailUrl) { item.referer }
    val itemPreviewSet = remember(item.detailUrl, item.coverUrl, item.sampleUrls) {
        item.previewImages.toSet()
    }
    val coverUrl = ExtCatalogService.wideCoverOf(detail?.item?.coverUrl?.ifBlank { item.coverUrl } ?: item.coverUrl.ifBlank { currentItem.coverUrl })
    val coverReferer = resolveDetailImageReferer(
        url = coverUrl,
        initialReferer = initialReferer,
        detailReferer = currentItem.referer,
        itemPreviewUrls = itemPreviewSet,
    )
    val coverHeaders = remember(coverReferer, coverUrl) {
        ExtCatalogService.imageHeadersFor(coverReferer, coverUrl)
    }
    LaunchedEffect(coverUrl) {
        backdropTarget = extractBackdropColor(context, coverUrl, coverHeaders)
    }

    val animatedBackdrop by animateColorAsState(
        targetValue = backdropTarget,
        animationSpec = tween(durationMillis = 480),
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
        (detail?.galleryUrls?.takeIf { it.isNotEmpty() } ?: item.previewImages).distinct()
    }
    val allMagnets = detail?.magnets.orEmpty()
    val hasLtxMagnets = remember(allMagnets) { allMagnets.any { it.isLtx } }
    val shownMagnets = remember(allMagnets, filter, magnetSort) {
        filterAndSortExtMagnets(
            magnets = allMagnets,
            filterHd = filter == ExtMagnetFilter.HD,
            filterSub = filter == ExtMagnetFilter.SUB,
            sort = magnetSort,
            filterLtx = filter == ExtMagnetFilter.LTX,
        )
    }
    val displayRating = (detail?.rating ?: 0f).takeIf { it > 0f } ?: currentItem.rating
    val displayRatingCount = (detail?.ratingCount ?: 0).takeIf { it > 0 } ?: currentItem.ratingCount
    val actors = detail?.actors.orEmpty()
    val inlineActorItems = detail?.actorItems.orEmpty()
    var fallbackActorItems by remember(item.storageKey, baseUrl) { mutableStateOf<List<ExtCatalogItem>>(emptyList()) }
    LaunchedEffect(detail, actors, inlineActorItems, baseUrl, siteName) {
        if (detail == null || inlineActorItems.isNotEmpty() || actors.isEmpty()) {
            fallbackActorItems = emptyList()
            return@LaunchedEffect
        }
        val lead = actors.first()
        val actorKey = "$baseUrl|${lead.storageKey}"
        val cachedActorPage = extActorPageCache.get(actorKey)
        val loaded = try {
            val actorPage = cachedActorPage ?: ExtCatalogService.fetchActorPage(
                actor = lead,
                baseUrl = baseUrl,
                siteName = siteName,
                page = 1,
            ).also { extActorPageCache.put(actorKey, it) }
            actorPage.items.filterNot {
                it.storageKey == currentItem.storageKey ||
                    (it.id.isNotBlank() && it.id == currentItem.id) ||
                    (it.code.isNotBlank() && it.code.equals(currentItem.code, ignoreCase = true))
            }.take(12)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptyList()
        }
        fallbackActorItems = loaded
    }
    val actorItems = inlineActorItems.ifEmpty { fallbackActorItems }
    val relatedItems = detail?.relatedItems.orEmpty()
    val comments = detail?.comments.orEmpty()
    val tags = detail?.tags.orEmpty()
    val metaPairs = detail?.metaPairs.orEmpty()

    val listState = remember(visit) { LazyListState(visit.scroll.first, visit.scroll.second) }
    androidx.compose.runtime.DisposableEffect(visit, listState) {
        onDispose {
            visit.scroll = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }
    val inlineSectionIndex = remember(
        tags.isNotEmpty(),
        actors.isNotEmpty(),
        gallery.isNotEmpty(),
        actorItems.isNotEmpty(),
        relatedItems.isNotEmpty(),
    ) {
        resolveInlineSectionIndex(
            hasTags = tags.isNotEmpty(),
            hasActors = actors.isNotEmpty(),
            hasGallery = gallery.isNotEmpty(),
            hasActorItems = actorItems.isNotEmpty(),
            hasRelated = relatedItems.isNotEmpty(),
        )
    }
    val scrollToInlineMagnets: () -> Unit = {
        sheetTab = ExtSheetTab.MAGNETS
        scrollScope.launch { listState.animateScrollToItem(inlineSectionIndex) }
    }
    val scrollToInlineComments: () -> Unit = {
        sheetTab = ExtSheetTab.COMMENTS
        scrollScope.launch { listState.animateScrollToItem(inlineSectionIndex) }
    }
    val density = LocalDensity.current
    val bottomPeekHidePx = remember(density, bottomClearance) {
        with(density) { (bottomClearance + 28.dp).toPx() }
    }
    val inlineSectionVisible by remember(inlineSectionIndex, bottomPeekHidePx) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val effectiveBottom = layoutInfo.viewportEndOffset - bottomPeekHidePx
            layoutInfo.visibleItemsInfo.any { info ->
                info.index >= inlineSectionIndex && info.offset < effectiveBottom
            }
        }
    }

    val showStickyHeader by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 160
        }
    }

    fun pickMagnet(m: ExtCatalogMagnet, manual: Boolean = false) {
        val hash = ResourceLinkTools.extractInfoHash(m.magnet) ?: m.magnet.hashCode().toString()
        val action = if (manual) onManualSave else onPickItem
        action(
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
    val awaitingDetail = loading && detail == null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(animatedBackdrop, darkerBackdrop))),
    ) {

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
                                buildDetailImageRequest(context, coverUrl, coverHeaders)
                            },
                            imageLoader = remember(context) { ExtImageLoader.get(context) },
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
                            text = displayHeroTitle,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                Box(Modifier.size(38.dp).clip(CircleShape).clickable { showShelf = true }, contentAlignment = Alignment.Center) {
                    Icon(MiuixSymbols.playlist, "存入清单", tint = Color.White, modifier = Modifier.size(21.dp))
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

            Crossfade(targetState = awaitingDetail, animationSpec = tween(230),
                modifier = Modifier.weight(1f).fillMaxWidth(), label = "catalogDetail") { pending ->
                if (pending) {
                    DetailPlaceholder(item.title, coverUrl, coverHeaders)
                    return@Crossfade
                }
            // 保持原来的列表索引，评论和下载跳转不会受占位影响。
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp),
            ) {
                // 大标题 + 全宽 Hero 封面
                item(key = "hero") {
                    Column(
                        modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = displayHeroTitle,
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 27.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (titleNeedsTranslation) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 3.dp)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(
                                            if (showTranslatedTitle) Color.White.copy(alpha = 0.28f)
                                            else Color.White.copy(alpha = 0.16f),
                                        )
                                        .clickable {
                                            if (!showTranslatedTitle) {
                                                manualTranslateClick += 1
                                                showTranslatedTitle = true
                                            } else {
                                                showTranslatedTitle = false
                                            }
                                        }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (translatingTitle) {
                                        CircularProgressIndicator(size = 11.dp, strokeWidth = 1.6.dp)
                                    } else {
                                        Text(
                                            text = if (showTranslatedTitle) "原" else "译",
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.52f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.22f))
                                .clickable {
                                    if (gallery.isNotEmpty()) {
                                        photoBrowserMode = ExtPhotoViewMode.GALLERY
                                        zoomedIndex = 0
                                    }
                                },
                        ) {
                            if (coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = remember(coverUrl, coverHeaders) {
                                        buildDetailImageRequest(context, coverUrl, coverHeaders)
                                    },
                                    imageLoader = remember(context) { ExtImageLoader.get(context) },
                                    contentDescription = currentItem.title,
                                    contentScale = ContentScale.Fit,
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
                                    .clickable(onClick = scrollToInlineMagnets),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(MiuixSymbols.play, contentDescription = "查看下载链接", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // 半透明深色元数据卡 + 右上角金色丝带评分角标
                item(key = "meta_card") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Space.md, end = Space.md, bottom = 14.dp),
                    ) {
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
                            if (currentItem.hasSub || currentItem.is4k || currentItem.isHd || currentItem.isLtx || currentItem.hasMagnet) {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (currentItem.hasSub) ExtOutlinedTag("字幕", Color(0xFFFDBA74))
                                    if (currentItem.is4k) {
                                        ExtOutlinedTag("4K", Color(0xFF7DD3FC))
                                    } else if (currentItem.isHd) {
                                        ExtOutlinedTag("高清", Color(0xFF86EFAC))
                                    }
                                    if (currentItem.isLtx) ExtOutlinedTag("LTX", Color(0xFF7DD3FC))
                                    if (!currentItem.hasSub && !currentItem.is4k && !currentItem.isHd && !currentItem.isLtx && currentItem.hasMagnet) {
                                        ExtOutlinedTag("有资源", Color(0xFF86EFAC))
                                    }
                                }
                            }
                            if (currentItem.date.isNotBlank() && metaPairs.none { it.first.contains("日期") || it.first == "发行日期" }) {
                                ExtMetaRow(label = "发行日期", value = currentItem.date)
                            }
                            val shownMetaPairs = metaPairs.filterNot { (k, _) ->
                                k in setOf("评分", "标签") ||
                                    (currentItem.code.isNotBlank() && (
                                        k.contains("番號") || k.contains("番号") || k.contains("編號") || k.contains("编号") ||
                                            k.equals("ID", true)
                                        ))
                            }
                            shownMetaPairs.forEach { (k, v) ->
                                val isMulti = v.contains(',') || v.contains('，') || v.contains('、')
                                val isActorMeta = k.contains("演员") || k.contains("演員")
                                val isLinkable = !isMulti && (
                                    k.contains("导演") || k.contains("導演") ||
                                        k.contains("制作") || k.contains("製作") ||
                                        k.contains("系列") || k.contains("片商") ||
                                        k.contains("类别") || k.contains("類別") ||
                                        k.contains("发行") || k.contains("發行") ||
                                        isActorMeta
                                    )
                                ExtMetaRow(
                                    label = k,
                                    value = v,
                                    clickable = isLinkable,
                                    onClick = {
                                        if (isActorMeta) {
                                            val matched = actors.firstOrNull { it.name.equals(v.trim(), ignoreCase = true) }
                                            if (matched != null) {
                                                onOpenActor(matched, currentItem.referer)
                                            } else {
                                                onSearchKeyword(v)
                                            }
                                        } else {
                                            val kindLabel = when {
                                                k.contains("导演") || k.contains("導演") -> "导演"
                                                k.contains("制作") || k.contains("製作") || k.contains("片商") -> "制作商"
                                                k.contains("系列") -> "系列"
                                                k.contains("发行") || k.contains("發行") -> "发行商"
                                                k.contains("类别") || k.contains("類別") -> "类别"
                                                else -> k
                                            }
                                            val rawLabel = when (k) {
                                                "片商" -> listOf("Maker", "片商").firstOrNull { detail?.metaLinks?.containsKey("$it|$v") == true }
                                                "导演" -> listOf("Director", "导演").firstOrNull { detail?.metaLinks?.containsKey("$it|$v") == true }
                                                else -> null
                                            } ?: k
                                            val href = detail?.metaLinks?.get("$rawLabel|$v").orEmpty()
                                            onOpenCollection(
                                                ExtCatalogCollection(
                                                    kindLabel = kindLabel,
                                                    name = v.trim(),
                                                    url = href,
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                            if (displayRatingCount > 0 && metaPairs.none { it.first == "评分" || it.first.contains("評分") || it.first.contains("评分") }) {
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
                                .padding(start = Space.md, end = Space.md, bottom = 14.dp)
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
                                        .clickable {
                                            onOpenCollection(
                                                ExtCatalogCollection(
                                                    kindLabel = "类别",
                                                    name = tag,
                                                    url = detail?.tagLinks?.get(tag).orEmpty(),
                                                ),
                                            )
                                        }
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
                        Column(
                            modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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
                                        onClick = { onOpenActor(actor, currentItem.referer) },
                                    )
                                }
                            }
                        }
                    }
                }

                // 剧照横滑画廊
                if (gallery.isNotEmpty()) {
                    item(key = "stills_row") {
                        Column(
                            modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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
                                        .clickable {
                                            photoBrowserMode = ExtPhotoViewMode.GRID
                                            zoomedIndex = 0
                                        }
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
                                itemsIndexed(gallery, key = { _, url -> url }) { idx, url ->
                                    val urlReferer = resolveDetailImageReferer(
                                        url = url,
                                        initialReferer = initialReferer,
                                        detailReferer = currentItem.referer,
                                        itemPreviewUrls = itemPreviewSet,
                                    )
                                    val headers = remember(urlReferer, url) {
                                        ExtCatalogService.imageHeadersFor(urlReferer, url)
                                    }
                                    AsyncImage(
                                        model = remember(url, headers) {
                                            buildDetailImageRequest(context, url, headers)
                                        },
                                        imageLoader = remember(context) { ExtImageLoader.get(context) },
                                        contentDescription = "剧照 ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 216.dp, height = 132.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.22f))
                                            .clickable {
                                                photoBrowserMode = ExtPhotoViewMode.GALLERY
                                                zoomedIndex = idx
                                            },
                                    )
                                }
                            }
                        }
                    }
                }

                // 下载链接半透明预览卡
                item(key = "downloads_card") {
                    val visibleLimit = if (magnetsExpanded) 8 else 4
                    val previewRows = allMagnets.take(visibleLimit)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Space.md, end = Space.md, bottom = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.24f))
                            .animateContentSize()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "下载链接",
                                    color = Color.White,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (allMagnets.isNotEmpty()) {
                                    Text(
                                        text = "${allMagnets.size}",
                                        color = Color.White.copy(alpha = 0.68f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            if (allMagnets.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (magnetsExpanded) Color.White.copy(alpha = 0.18f)
                                            else Color.Transparent,
                                        )
                                        .clickable { magnetsExpanded = !magnetsExpanded },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        MiuixSymbols.expandDiagonal,
                                        contentDescription = if (magnetsExpanded) "收起文件名" else "展开完整文件名",
                                        tint = Color.White.copy(alpha = if (magnetsExpanded) 1f else 0.85f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.xs))
                                        .clickable(onClick = scrollToInlineMagnets)
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "全部",
                                        color = Color.White.copy(alpha = 0.84f),
                                        fontSize = 12.sp,
                                    )
                                    Icon(
                                        MiuixSymbols.chevronForward,
                                        contentDescription = "查看全部下载链接",
                                        tint = Color.White.copy(alpha = 0.78f),
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }

                        when {
                            loading && detail == null -> Row(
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
                                            text = if (com.cloud123.app.data.ExtSourcePluginEngine.isLoginRedirectUrl(verifyUrl)) "网页登录" else "去网页验证",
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
                            else -> {
                                previewRows.forEachIndexed { idx, m ->
                                    if (idx > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(0.5.dp)
                                                .background(Color.White.copy(alpha = 0.10f)),
                                        )
                                    }
                                    ExtInlineMagnetRow(
                                        magnet = m,
                                        expanded = magnetsExpanded,
                                        onClick = { pickMagnet(m) },
                                        onMore = { actionMagnet = m },
                                        onPreview = { previewMagnet = m },
                                    )
                                }
                                if (allMagnets.size > visibleLimit) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.5.dp)
                                            .background(Color.White.copy(alpha = 0.10f)),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(onClick = scrollToInlineMagnets)
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "查看全部 ${allMagnets.size} 条下载链接与筛选",
                                            color = Color.White.copy(alpha = 0.80f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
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
                }

                // 她们还出演过竖版海报行（优先用详情内嵌 actorItems，缺失时按首位演员回退拉取）
                if (actorItems.isNotEmpty()) {
                    item(key = "actor_items_row") {
                        Column(
                            modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "她们还出演过",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(actorItems, key = { "act_${it.storageKey}" }) { rel ->
                                    ExtRelatedPosterCard(
                                        item = rel,
                                        onClick = { onOpenRelated(rel) },
                                    )
                                }
                            }
                        }
                    }
                }

                // 相关推荐竖版海报行（「你可能喜欢」）
                if (relatedItems.isNotEmpty()) {
                    item(key = "related_row") {
                        Column(
                            modifier = Modifier.padding(start = Space.md, end = Space.md, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "你可能喜欢",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(relatedItems, key = { "rel_${it.storageKey}" }) { rel ->
                                    ExtRelatedPosterCard(
                                        item = rel,
                                        onClick = { onOpenRelated(rel) },
                                    )
                                }
                            }
                        }
                    }
                }

                // 页内评论与全部磁力分区（随主页面自然下滑出现，绝不浮动遮挡上方信息）
                item(key = "inline_section_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                            .background(sheetSurface)
                            .padding(start = Space.md, end = Space.md, top = 14.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExtSheetTab.entries.forEach { t ->
                            val selected = sheetTab == t
                            val tabLabel = when (t) {
                                ExtSheetTab.COMMENTS -> if (comments.isNotEmpty()) "${t.label} (${comments.size})" else t.label
                                ExtSheetTab.MAGNETS -> if (allMagnets.isNotEmpty()) "${t.label} (${allMagnets.size})" else t.label
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { sheetTab = t }
                                    .padding(vertical = 2.dp),
                            ) {
                                Text(
                                    text = tabLabel,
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
                    }
                }

                when (sheetTab) {
                    ExtSheetTab.COMMENTS -> {
                        if (comments.isEmpty()) {
                            item(key = "inline_comments_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(sheetSurface)
                                        .padding(start = Space.md, end = Space.md, bottom = 12.dp),
                                ) {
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
                            }
                        } else {
                            itemsIndexed(
                                comments,
                                key = { idx, c -> "c_${idx}_${c.author}_${c.date}" },
                            ) { _, c ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(sheetSurface)
                                        .padding(start = Space.md, end = Space.md, bottom = 10.dp),
                                ) {
                                    ExtCommentCard(
                                        comment = c,
                                        ink = sheetInk,
                                        muted = sheetMuted,
                                        onLongCopy = {
                                            clipboard.setText(AnnotatedString(c.content))
                                            onShowToast("已复制")
                                        },
                                    )
                                }
                            }
                        }
                    }
                    ExtSheetTab.MAGNETS -> {
                        item(key = "inline_magnets_filters") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(sheetSurface)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = Space.md, end = Space.md, bottom = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ExtMagnetFilter.entries
                                    .filter { it != ExtMagnetFilter.LTX || hasLtxMagnets }
                                    .forEach { f ->
                                        ToolbarPill(f.label, enabled = true, selected = filter == f) { filter = f }
                                    }
                                ExtMagnetSort.entries.forEach { s ->
                                    ToolbarPill(s.label, enabled = true, selected = magnetSort == s) {
                                        magnetSort = s
                                    }
                                }
                            }
                        }
                        if (shownMagnets.isEmpty()) {
                            item(key = "inline_magnets_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(sheetSurface)
                                        .padding(start = Space.md, end = Space.md, bottom = 12.dp),
                                ) {
                                    Text(
                                        text = "暂无符合条件的磁力链接",
                                        color = sheetMuted,
                                        fontSize = 12.5.sp,
                                        modifier = Modifier.padding(vertical = Space.sm),
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(
                                shownMagnets,
                                key = { idx, m -> "m_${idx}_${m.magnet.hashCode()}" },
                            ) { _, m ->
                                val copyPillBg = if (isDark) colors.primary.copy(alpha = 0.20f) else colors.primary.copy(alpha = 0.12f)
                                val hdColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
                                val subColor = if (isDark) Color(0xFFF6A241) else Color(0xFFD97706)
                                val ltxColor = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
                                val cleanTitle = remember(m.title, m.sizeText) { cleanMagnetRowTitle(m.title, m.sizeText) }
                                val extraBadges = remember(m.tags, m.isHd, m.hasSub, m.isLtx) { resolveMagnetExtraBadges(m) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(sheetSurface)
                                        .padding(start = Space.md, end = Space.md, bottom = 9.dp),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(sheetInk.copy(alpha = 0.045f))
                                            .clickable { pickMagnet(m) }
                                            .padding(horizontal = 13.dp, vertical = 11.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = cleanTitle,
                                            color = sheetInk,
                                            fontSize = 13.5.sp,
                                            lineHeight = 19.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            @OptIn(ExperimentalLayoutApi::class)
                                            FlowRow(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                if (m.isHd) ExtOutlinedTag("高清", hdColor)
                                                if (m.hasSub) ExtOutlinedTag("字幕", subColor)
                                                if (m.isLtx) ExtOutlinedTag("LTX", ltxColor)
                                                extraBadges.forEach { tag ->
                                                    ExtOutlinedTag(tag, sheetMuted)
                                                }
                                                if (m.sizeText.isNotBlank()) {
                                                    Text(m.sizeText, color = sheetMuted, fontSize = 11.5.sp, maxLines = 1)
                                                }
                                                if (m.dateText.isNotBlank()) {
                                                    Text(
                                                        text = m.dateText,
                                                        color = sheetMuted,
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(Radius.pill))
                                                        .background(sheetInk.copy(alpha = 0.08f))
                                                        .clickable { previewMagnet = m }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "预览",
                                                        color = sheetInk,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(Radius.pill))
                                                        .background(copyPillBg)
                                                        .clickable { actionMagnet = m }
                                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "更多",
                                                        color = colors.primary,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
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

                // 底部留白延展同色底，避免短评论列表下方露色且避开悬浮底栏
                item(key = "inline_section_footer") {
                    val isSparse = (sheetTab == ExtSheetTab.COMMENTS && comments.size <= 1) ||
                        (sheetTab == ExtSheetTab.MAGNETS && shownMagnets.size <= 1)
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(sheetSurface)
                            .height(bottomClearance + if (isSparse) 96.dp else Space.xl),
                    )
                }
            }
            }
        }

        // 底部轻巧白条快捷入口：评论区尚未滚入视野时显示，轻点平滑跳至页内评论区，滚到后自动隐去不遮挡内容
        AnimatedVisibility(
            visible = !awaitingDetail && !inlineSectionVisible,
            enter = slideInVertically(tween(200)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bottomClearance + 28.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(sheetSurface)
                    .clickable(onClick = scrollToInlineComments),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(sheetInk.copy(alpha = 0.25f)),
                )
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
                    onShowToast("已复制")
                }
            }
        }
    }

    // 剧照全屏网格墙与可缩放浏览器（含底部缩略图条、保存相册、复制与分享）
    val startIdx = zoomedIndex
    if (startIdx != null && gallery.isNotEmpty()) {
        ExtPhotoBrowserOverlay(
            images = gallery,
            initialIndex = startIdx,
            initialMode = photoBrowserMode,
            refererResolver = { url ->
                resolveDetailImageReferer(
                    url = url,
                    initialReferer = initialReferer,
                    detailReferer = currentItem.referer,
                    itemPreviewUrls = itemPreviewSet,
                )
            },
            bottomClearance = bottomClearance,
            titlePrefix = "剧照",
            onDismiss = { zoomedIndex = null },
            onShowToast = onShowToast,
        )
    }

    // 磁力操作面板：转存 / 预览截图 / 复制 / 分享（无广告，无重复标题）
    val activeActionMagnet = actionMagnet
    if (activeActionMagnet != null) {
        ExtMagnetActionSheet(
            magnet = activeActionMagnet,
            onDismiss = { actionMagnet = null },
            onPreviewScreenshots = {
                actionMagnet = null
                previewMagnet = activeActionMagnet
            },
            onSaveToCloud = {
                actionMagnet = null
                pickMagnet(activeActionMagnet, manual = true)
            },
            onCopyMagnet = {
                clipboard.setText(AnnotatedString(activeActionMagnet.magnet))
                onShowToast("已复制磁力链接")
            },
            onShareMagnet = {
                runCatching {
                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, activeActionMagnet.title)
                        putExtra(android.content.Intent.EXTRA_TEXT, activeActionMagnet.magnet)
                    }
                    context.startActivity(android.content.Intent.createChooser(shareIntent, "分享磁力"))
                }.onFailure { onShowToast("未找到可用的分享应用") }
            },
        )
    }

    // 磁力截图预览：直接使用网格预览墙展示全部截图，点击任意张进入全屏大图滑动查看
    val activePreviewMagnet = previewMagnet
    if (activePreviewMagnet != null) {
        ExtMagnetScreenshotViewer(
            magnet = activePreviewMagnet,
            bottomClearance = bottomClearance,
            onDismiss = { previewMagnet = null },
            onShowToast = onShowToast,
        )
    }
}

@Composable
private fun ExtMagnetActionSheet(
    magnet: ExtCatalogMagnet,
    onDismiss: () -> Unit,
    onPreviewScreenshots: () -> Unit,
    onSaveToCloud: () -> Unit,
    onCopyMagnet: () -> Unit,
    onShareMagnet: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    val colors = MiuixTheme.colorScheme
    val cleanTitle = remember(magnet.title, magnet.sizeText) {
        cleanMagnetRowTitle(magnet.title, magnet.sizeText)
    }
    val extraBadges = remember(magnet.tags, magnet.isHd, magnet.hasSub, magnet.isLtx) {
        resolveMagnetExtraBadges(magnet)
    }

    OverlayDialog(
        show = true,
        title = "磁力链接",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = cleanTitle,
                    color = colors.onSurface,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (magnet.isHd || magnet.hasSub || magnet.isLtx || extraBadges.isNotEmpty()) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (magnet.isHd) ExtOutlinedTag("高清", Color(0xFF059669))
                        if (magnet.hasSub) ExtOutlinedTag("字幕", Color(0xFFD97706))
                        if (magnet.isLtx) ExtOutlinedTag("LTX", Color(0xFF0284C7))
                        extraBadges.forEach { tag ->
                            ExtOutlinedTag(tag, colors.onSurfaceVariantSummary)
                        }
                    }
                }
                val meta = listOf(magnet.sizeText, magnet.dateText).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, color = colors.onSurfaceVariantSummary, fontSize = 12.5.sp)
                }
                Text(
                    text = magnet.magnet,
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("预览内容截图", MiuixSymbols.movie, onPreviewScreenshots),
                    Triple("转存到网盘", MiuixSymbols.folder, onSaveToCloud),
                    Triple("复制磁力链接", MiuixSymbols.copy, onCopyMagnet),
                    Triple("分享磁力", MiuixSymbols.share, onShareMagnet),
                ).forEach { (label, icon, action) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.onSurface.copy(alpha = 0.05f))
                            .clickable(onClick = action)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                        Text(label, color = colors.onSurface, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtMagnetScreenshotViewer(
    magnet: ExtCatalogMagnet,
    bottomClearance: Dp = 0.dp,
    onDismiss: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var loading by remember(magnet.magnet) { mutableStateOf(true) }
    var screenshotUrls by remember(magnet.magnet) { mutableStateOf<List<String>>(emptyList()) }
    var errorText by remember(magnet.magnet) { mutableStateOf("") }
    var reloadTick by remember { mutableStateOf(0) }
    var initialViewMode by remember(magnet.magnet) { mutableStateOf(ExtPhotoViewMode.GRID) }

    LaunchedEffect(magnet.magnet, reloadTick) {
        loading = true
        errorText = ""
        try {
            val p = WhatsLinkService.fetchPreview(magnet.magnet, forceRefresh = reloadTick > 0)
            screenshotUrls = p.screenshots.map { it.url }.distinct()
            if (screenshotUrls.isEmpty()) errorText = "暂未收录该磁力的视频截图，可换另一条磁力或稍后重试"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            errorText = err.message ?: "预览加载失败"
        } finally {
            loading = false
        }
    }

    if (screenshotUrls.isEmpty()) {
        androidx.activity.compose.BackHandler(onBack = onDismiss)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        if (screenshotUrls.isNotEmpty()) {
            ExtPhotoBrowserOverlay(
                images = screenshotUrls,
                initialIndex = 0,
                initialMode = initialViewMode,
                refererResolver = { "" },
                bottomClearance = bottomClearance,
                titlePrefix = "磁力预览",
                magnetMosaic = true,
                useDirectLoader = true,
                onDismiss = onDismiss,
                onShowToast = onShowToast,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF141418))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            Column(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "‹ 返回",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                    Text(
                        text = if (loading) "正在获取截图…" else "磁力内容预览",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 160.dp, start = 28.dp, end = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (loading) {
                        CircularProgressIndicator(size = 28.dp, strokeWidth = 2.5.dp)
                        Text("正在解析视频截图，请稍候…", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    } else {
                        Text(
                            text = "预览不可用\n$errorText",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = "重试",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = { reloadTick += 1 },
                            )
                            TextButton(
                                text = "复制磁力",
                                colors = ButtonDefaults.textButtonColors(),
                                onClick = {
                                    clipboard.setText(AnnotatedString(magnet.magnet))
                                    onShowToast("已复制磁力链接")
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailPlaceholder(title: String, cover: String, headers: Map<String, String>) {
    val context = LocalContext.current
    val pulse = rememberInfiniteTransition(label = "detailPulse")
    val opacity by pulse.animateFloat(0.45f, 0.92f,
        infiniteRepeatable(tween(820), RepeatMode.Reverse), label = "detailAlpha")
    Column(Modifier.fillMaxSize().padding(horizontal = Space.md).padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().aspectRatio(1.52f).clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.22f))) {
            if (cover.isNotBlank()) {
                AsyncImage(model = remember(cover, headers) { buildDetailImageRequest(context, cover, headers) },
                    imageLoader = remember(context) { ExtImageLoader.get(context) },
                    contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = opacity }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val tint = Color.White.copy(alpha = 0.25f)
            val shape = RoundedCornerShape(8.dp)
            Spacer(Modifier.fillMaxWidth(0.55f).height(15.dp).background(tint, shape))
            Spacer(Modifier.fillMaxWidth(0.87f).height(12.dp).background(tint, shape))
            Spacer(Modifier.fillMaxWidth(0.68f).height(12.dp).background(tint, shape))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) { Spacer(Modifier.width(60.dp).height(25.dp).background(tint, CircleShape)) }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Spacer(Modifier.weight(1f).aspectRatio(0.82f).background(tint, RoundedCornerShape(12.dp))) }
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
                        buildDetailImageRequest(context, activeUrl, headers)
                    },
                    imageLoader = remember(context) { ExtImageLoader.get(context) },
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
    expanded: Boolean = false,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onPreview: () -> Unit = {},
) {
    val cleanRowTitle = remember(magnet.title, magnet.sizeText) {
        cleanMagnetRowTitle(magnet.title, magnet.sizeText)
    }
    val extraBadges = remember(magnet.tags, magnet.isHd, magnet.hasSub, magnet.isLtx) {
        resolveMagnetExtraBadges(magnet)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = MiuixSymbols.play,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.88f),
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(13.dp),
            )
            Text(
                text = cleanRowTitle,
                color = Color.White,
                fontSize = 13.5.sp,
                lineHeight = 18.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (magnet.isHd) ExtOutlinedTag("高清", Color(0xFF86EFAC))
                if (magnet.hasSub) ExtOutlinedTag("字幕", Color(0xFFFDBA74))
                if (magnet.isLtx) ExtOutlinedTag("LTX", Color(0xFF7DD3FC))
                extraBadges.forEach { tag ->
                    ExtOutlinedTag(tag, Color.White.copy(alpha = 0.80f))
                }
                if (magnet.sizeText.isNotBlank()) {
                    Text(
                        text = magnet.sizeText,
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                    )
                }
                if (magnet.dateText.isNotBlank()) {
                    Text(
                        text = magnet.dateText,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "截图",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(onClick = onPreview)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
                Icon(
                    MiuixSymbols.more,
                    contentDescription = "更多磁力操作",
                    tint = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onMore)
                        .padding(4.dp),
                )
            }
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
    val sourceRev = ResourceSourcePrefs.revision
    val wideFallbackUrl = remember(item.coverUrl) { ExtCatalogService.wideCoverOf(item.coverUrl) }
    var useWideFallback by remember(item.coverUrl, sourceRev) { mutableStateOf(false) }
    val activeUrl = if (useWideFallback && wideFallbackUrl.isNotBlank()) wideFallbackUrl else item.coverUrl
    val headers = remember(item.referer, activeUrl, sourceRev) {
        ExtCatalogService.imageHeadersFor(item.referer, activeUrl)
    }
    Column(
        modifier = Modifier
            .width(102.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.69f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
        ) {
            AsyncImage(
                model = remember(activeUrl, headers, sourceRev) {
                    buildDetailImageRequest(context, activeUrl, headers)
                },
                imageLoader = remember(context) { ExtImageLoader.get(context) },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (!useWideFallback && wideFallbackUrl.isNotBlank() && wideFallbackUrl != item.coverUrl) {
                        useWideFallback = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (item.isLtx) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xE62B91AF))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "LTX",
                        color = Color.White,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.code.isNotBlank() || item.hasSub) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (item.code.isNotBlank()) {
                    Text(
                        text = item.code,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (item.hasSub) {
                    Text(
                        text = "字幕",
                        color = Color(0xFFFDBA74),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExtCommentCard(
    comment: ExtCatalogComment,
    ink: Color,
    muted: Color,
    onLongCopy: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ink.copy(alpha = 0.045f))
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongCopy()
                },
            )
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
