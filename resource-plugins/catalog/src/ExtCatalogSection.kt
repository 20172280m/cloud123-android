package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import com.cloud123.app.R
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogPage
import com.cloud123.app.data.ExtCatalogPeriod
import com.cloud123.app.data.ExtCatalogSectionLink
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtCatalogSort
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ExtCatalogTab
import com.cloud123.app.data.ExtImageDecoder
import com.cloud123.app.data.ExtImageLoader
import com.cloud123.app.data.ExtLoginRequiredException
import com.cloud123.app.data.ExtSearchScope
import com.cloud123.app.data.catalogScopes
import com.cloud123.app.data.isDirectory
import com.cloud123.app.data.ExtPluginMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.cloud123.app.data.ExtCatalogCollection
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.data.ExtTitleTranslator
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

internal data class ExtAccentPalette(
    val pink: Color,
    val pinkSoft: Color,
    val amber: Color,
    val blue: Color,
    val green: Color,
    val cardBg: Color,
    val surfaceSoft: Color,
    val starDim: Color,
)

@Composable
internal fun rememberExtAccentPalette(): ExtAccentPalette {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    return remember(isDark, colors) {
        if (isDark) {
            ExtAccentPalette(
                pink = colors.primary,
                pinkSoft = colors.primary.copy(alpha = 0.18f),
                amber = Color(0xFFF6A241),
                blue = Color(0xFF4CC2E0),
                green = Color(0xFF34D399),
                cardBg = Color(0xFF1C1C21),
                surfaceSoft = Color.White.copy(alpha = 0.07f),
                starDim = Color.White.copy(alpha = 0.18f),
            )
        } else {
            ExtAccentPalette(
                pink = colors.primary,
                pinkSoft = colors.primary.copy(.10f),
                amber = Color(0xFFC97008),
                blue = Color(0xFF2B91AF),
                green = Color(0xFF059669),
                cardBg = Color(0xFFF4F5F7),
                surfaceSoft = colors.onSurface.copy(alpha = 0.055f),
                starDim = colors.onSurface.copy(alpha = 0.15f),
            )
        }
    }
}

private val DEFAULT_LATEST_FILTERS = listOf("全部", "高清", "中字", "4K", "热门")
private val BUILTIN_CATEGORY_FILTERS = setOf("高清", "中字", "4K", "热门")

/** 独立片库的主导航、推荐、足迹及排行榜。 */
@Composable
internal fun ExtCatalogSection(
    siteName: String,
    baseUrl: String,
    bottomClearance: Dp,
    reloadSignal: Int,
    externalSearchQuery: String = "",
    onConsumeExternalSearch: () -> Unit = {},
    onExit: () -> Unit,
    onOpenCollection: (com.cloud123.app.data.ExtCatalogCollection) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenImportPlugin: () -> Unit = onOpenSettings,
    onOpenDetail: (ExtCatalogItem) -> Unit,
    onOpenActor: (ExtCatalogActor, String) -> Unit = { _, _ -> },
    onOpenGlobalMagnetSearch: (String) -> Unit = {},
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val sourceRev = ResourceSourcePrefs.revision
    val activePlugin = remember(sourceRev) { ExtSourcePluginEngine.activeOrNull() }
    // 所有站点地址、图床、解码与接口参数均由插件包圆：未导入或未启用插件时不使用手填域名裸连。
    val effectiveBaseUrl = activePlugin?.baseUrl?.trim()?.takeIf { it.isNotBlank() }.orEmpty()
    val configured = activePlugin != null && effectiveBaseUrl.isNotBlank()
    val colors = MiuixTheme.colorScheme
    val accent = rememberExtAccentPalette()
    val sourceKey = remember(effectiveBaseUrl, activePlugin?.id, activePlugin?.rawJson) {
        ExtCatalogSessionCache.buildSourceKey(
            effectiveBaseUrl = effectiveBaseUrl,
            pluginId = activePlugin?.id.orEmpty(),
            pluginRawJson = activePlugin?.rawJson.orEmpty(),
        )
    }
    val restored = remember(sourceKey) { ExtCatalogSessionCache.restore(sourceKey) }

    val defaultLatestFilter = remember(sourceKey, activePlugin?.id) {
        if (activePlugin != null) {
            activePlugin.sections.firstOrNull()?.label ?: "全部"
        } else {
            "全部"
        }
    }
    var activeTab by remember(sourceKey) { mutableStateOf(restored?.activeTab ?: ExtCatalogTab.RECOMMEND) }
    var browseMode by remember(sourceKey) { mutableStateOf(restored?.browseMode ?: ExtBrowseMode.TAB) }
    var searchOpen by remember(sourceKey) { mutableStateOf(restored?.searchOpen ?: false) }
    var sort by remember(sourceKey) { mutableStateOf(restored?.sort ?: ExtCatalogSort.DEFAULT) }
    var period by remember(sourceKey) { mutableStateOf(restored?.period ?: ExtCatalogPeriod.DAY) }
    var latestFilter by remember(sourceKey) {
        mutableStateOf(
            restored?.latestFilter?.takeUnless { activePlugin != null && it == "全部" && defaultLatestFilter != "全部" }
                ?: defaultLatestFilter,
        )
    }
    var followFilter by remember(sourceKey) { mutableStateOf(restored?.followFilter ?: ExtFollowFilter.ALL) }
    var browseCategory by remember(sourceKey) { mutableStateOf(restored?.browseCategory ?: "全部") }
    var rankingSection by remember(sourceKey) { mutableStateOf(restored?.rankingSection ?: "") }
    var filters by remember(sourceKey) { mutableStateOf(restored?.filters ?: CatalogFilters()) }
    var listSort by remember(sourceKey) { mutableStateOf(restored?.listSort ?: ExtListSort.NEWEST) }
    var topFilter by remember(sourceKey) { mutableStateOf(restored?.topFilter.orEmpty()) }
    var showFilters by remember(sourceKey, browseMode, browseCategory) { mutableStateOf(false) }
    var displayStyle by remember(sourceKey) { mutableStateOf(restored?.displayStyle ?: PluginDisplay.MIXED) }
    var listSortMenuOpen by remember(sourceKey) { mutableStateOf(false) }
    var queryInput by remember(sourceKey) { mutableStateOf(restored?.queryInput ?: "") }
    var submittedQuery by remember(sourceKey) { mutableStateOf(restored?.submittedQuery ?: "") }
    var searchScope by remember(sourceKey) { mutableStateOf(restored?.searchScope ?: ExtSearchScope.MOVIES) }
    var directoryResults by remember(sourceKey) { mutableStateOf(emptyList<ExtCatalogCollection>()) }
    var actorSearchResults by remember(sourceKey) { mutableStateOf(restored?.actorSearchResults.orEmpty()) }
    var actorSearchKey by remember(sourceKey) { mutableStateOf(restored?.actorSearchKey ?: "") }
    var actorSearchLoading by remember(sourceKey) { mutableStateOf(false) }
    var actorsBrowseTab by remember(sourceKey) { mutableStateOf(restored?.actorsBrowseTab ?: ExtActorsBrowseTab.RECOMMEND) }
    var actorsBrowsePage by remember(sourceKey) { mutableIntStateOf(restored?.actorsBrowsePage ?: 1) }
    var page by remember(sourceKey) { mutableIntStateOf(restored?.page ?: 1) }
    var loadedThrough by remember(sourceKey) { mutableIntStateOf(restored?.loadedThrough ?: 1) }
    var hasNext by remember(sourceKey) { mutableStateOf(restored?.hasNext ?: false) }
    var cursor by remember(sourceKey) { mutableStateOf(restored?.cursor) }
    var items by remember(sourceKey) { mutableStateOf(restored?.items.orEmpty()) }
    var itemsContextKey by remember(sourceKey) { mutableStateOf(restored?.itemsContextKey ?: "") }
    var latestItems by remember(sourceKey) { mutableStateOf(restored?.latestItems.orEmpty()) }
    var filterLinks by remember(sourceKey) { mutableStateOf(restored?.filterLinks.orEmpty()) }
    var sectionLinks by remember(sourceKey) {
        mutableStateOf(
            restored?.sectionLinks?.takeIf { it.isNotEmpty() }
                ?: activePlugin?.let { ExtSourcePluginEngine.buildSectionLinks(it) }.orEmpty(),
        )
    }
    var sortLinks by remember(sourceKey) { mutableStateOf(restored?.sortLinks.orEmpty()) }
    var latestRemoteResult by remember(sourceKey) { mutableStateOf(restored?.latestRemoteResult) }
    var latestFilterLoading by remember(sourceKey) { mutableStateOf(false) }
    var loading by remember(sourceKey) { mutableStateOf(false) }
    var errorText by remember(sourceKey) { mutableStateOf("") }
    var verifyUrl by remember(sourceKey) { mutableStateOf("") }
    var loginRequiredUrl by remember(sourceKey) { mutableStateOf("") }
    var isActorRanking by remember(sourceKey) { mutableStateOf(restored?.isActorRanking ?: false) }
    var rankingCategory by remember(sourceKey) { mutableStateOf(restored?.rankingCategory ?: "censored") }
    var actorRankingItems by remember(sourceKey) { mutableStateOf(restored?.actorRankingItems.orEmpty()) }
    var actorRankingKey by remember(sourceKey) { mutableStateOf(restored?.actorRankingKey ?: "") }
    var actorRankingLoading by remember(sourceKey) { mutableStateOf(false) }
    var localReload by remember(sourceKey) { mutableIntStateOf(0) }
    var handledReloadSignal by remember(sourceKey) { mutableIntStateOf(restored?.handledReloadSignal ?: reloadSignal) }
    var handledLocalReload by remember(sourceKey) { mutableIntStateOf(0) }
    var handledActorRankReload by remember(sourceKey) { mutableIntStateOf(restored?.handledReloadSignal ?: reloadSignal) }
    var handledActorRankLocalReload by remember(sourceKey) { mutableIntStateOf(0) }
    var handledActorSearchReload by remember(sourceKey) { mutableIntStateOf(restored?.handledReloadSignal ?: reloadSignal) }
    var handledActorSearchLocalReload by remember(sourceKey) { mutableIntStateOf(0) }
    // 插件模式：推荐首页「近期更新」胶囊对应的选中分区值（"" 表示默认分区）
    var latestPluginSection by remember(sourceKey) { mutableStateOf(restored?.latestPluginSection ?: "") }

    val recommendListState = remember(sourceKey) {
        val (idx, off) = ExtCatalogSessionCache.getScroll(sourceKey, "recommend")
        LazyListState(idx, off)
    }
    val twoTierListState = remember(sourceKey) {
        val (idx, off) = ExtCatalogSessionCache.getScroll(sourceKey, "twoTier")
        LazyListState(idx, off)
    }
    val rankingListState = remember(sourceKey) {
        val (idx, off) = ExtCatalogSessionCache.getScroll(sourceKey, "ranking")
        LazyListState(idx, off)
    }
    val otherListState = remember(sourceKey) {
        val (idx, off) = ExtCatalogSessionCache.getScroll(sourceKey, "other")
        LazyListState(idx, off)
    }

    SideEffect {
        if (configured) {
            ExtCatalogSessionCache.save(
                ExtCatalogSessionSnapshot(
                    sourceKey = sourceKey,
                    activeTab = activeTab,
                    browseMode = browseMode,
                    searchOpen = searchOpen,
                    sort = sort,
                    period = period,
                    latestFilter = latestFilter,
                    latestPluginSection = latestPluginSection,
                    followFilter = followFilter,
                    browseCategory = browseCategory,
                    rankingSection = rankingSection,
                    rankingCategory = rankingCategory,
                    isActorRanking = isActorRanking,
                    filters = filters,
                    listSort = listSort,
                    topFilter = topFilter,
                    displayStyle = displayStyle,
                    queryInput = queryInput,
                    submittedQuery = submittedQuery,
                    searchScope = searchScope,
                    page = page,
                    hasNext = hasNext,
                    loadedThrough = loadedThrough,
                    cursor = cursor,
                    items = items,
                    itemsContextKey = itemsContextKey,
                    latestItems = latestItems,
                    filterLinks = filterLinks,
                    sectionLinks = sectionLinks,
                    sortLinks = sortLinks,
                    latestRemoteResult = latestRemoteResult,
                    actorRankingItems = actorRankingItems,
                    actorRankingKey = actorRankingKey,
                    actorSearchResults = actorSearchResults,
                    actorSearchKey = actorSearchKey,
                    actorsBrowseTab = actorsBrowseTab,
                    actorsBrowsePage = actorsBrowsePage,
                    handledReloadSignal = handledReloadSignal,
                ),
            )
        }
    }

    DisposableEffect(sourceKey, recommendListState, twoTierListState, rankingListState, otherListState) {
        onDispose {
            if (configured) {
                ExtCatalogSessionCache.saveScroll(sourceKey, "recommend", recommendListState.firstVisibleItemIndex, recommendListState.firstVisibleItemScrollOffset)
                ExtCatalogSessionCache.saveScroll(sourceKey, "twoTier", twoTierListState.firstVisibleItemIndex, twoTierListState.firstVisibleItemScrollOffset)
                ExtCatalogSessionCache.saveScroll(sourceKey, "ranking", rankingListState.firstVisibleItemIndex, rankingListState.firstVisibleItemScrollOffset)
                ExtCatalogSessionCache.saveScroll(sourceKey, "other", otherListState.firstVisibleItemIndex, otherListState.firstVisibleItemScrollOffset)
            }
        }
    }

    val historyItems = remember(sourceRev) { ExtCatalogStore.loadHistory() }
    val searchHistory = remember(sourceRev) { ExtCatalogStore.loadSearchHistory() }
    val favoriteItems = remember(sourceRev) { ExtCatalogStore.loadFavorites() }
    val favoriteKeys = remember(favoriteItems) { favoriteItems.map { it.storageKey }.toSet() }
    val autoTranslatePref = remember(sourceRev) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
    var showTranslated by remember(autoTranslatePref) { mutableStateOf(autoTranslatePref) }
    var translatingTitles by remember { mutableStateOf(false) }
    var manualTranslateSignal by remember { mutableIntStateOf(0) }
    val titleCacheRev = ExtTitleTranslator.cacheRevision

    LaunchedEffect(externalSearchQuery) {
        val clean = externalSearchQuery.trim()
        if (clean.isNotEmpty()) {
            queryInput = clean
            submittedQuery = clean
            searchScope = ExtSearchScope.MOVIES
            browseMode = ExtBrowseMode.SEARCH
            searchOpen = true
            page = 1
            ExtCatalogStore.addSearchHistory(clean)
            onConsumeExternalSearch()
        }
    }

    fun fetchTabFor(tab: ExtCatalogTab) = when (browseMode) {
        ExtBrowseMode.SEARCH -> ExtCatalogTab.SEARCH
        ExtBrowseMode.ALL, ExtBrowseMode.CATEGORY, ExtBrowseMode.MAGNET -> ExtCatalogTab.DISCOVER
        ExtBrowseMode.ACTORS, ExtBrowseMode.FAVORITES -> null
        ExtBrowseMode.TAB -> when (tab) {
            ExtCatalogTab.HISTORY, ExtCatalogTab.FOLLOWING -> null
            ExtCatalogTab.RANKING -> ExtCatalogTab.RANKING
            else -> ExtCatalogTab.DISCOVER
        }
    }
    val effectiveFetchTab = fetchTabFor(activeTab)
    val effectiveSort = when (browseMode) {
        ExtBrowseMode.MAGNET -> ExtCatalogSort.MAGNET
        else -> sort
    }
    val sectionUrlMap = remember(sectionLinks) { sectionLinks.associate { it.label to it.url } }
    val isTwoTierListMode = browseMode == ExtBrowseMode.ALL || browseMode == ExtBrowseMode.CATEGORY || browseMode == ExtBrowseMode.MAGNET
    val selectedSectionUrl = if (isTwoTierListMode && browseCategory != "全部") {
        sectionUrlMap[browseCategory]
    } else {
        null
    }
    val selectedFilterUrl = if (activePlugin == null && isTwoTierListMode && filters.basic != ExtListFilter.ALL) {
        filterLinks[filters.basic.filterKey]
    } else {
        null
    }
    val selectedSortUrl = if (isTwoTierListMode) {
        sortLinks[listSort.label]
    } else {
        null
    }
    val categoryFilterUrl = when {
        browseMode == ExtBrowseMode.CATEGORY && browseCategory != "全部" ->
            selectedSectionUrl ?: filterLinks[browseCategory]
        isTwoTierListMode && !selectedSectionUrl.isNullOrBlank() -> selectedSectionUrl
        isTwoTierListMode && !selectedFilterUrl.isNullOrBlank() -> selectedFilterUrl
        isTwoTierListMode && !selectedSortUrl.isNullOrBlank() && listSort != ExtListSort.NEWEST -> selectedSortUrl
        else -> null
    }
    val isLocalBuiltinCategory = browseMode == ExtBrowseMode.CATEGORY &&
        browseCategory in BUILTIN_CATEGORY_FILTERS &&
        categoryFilterUrl.isNullOrBlank()
    fun categoryFor(tab: ExtCatalogTab) = when {
        activePlugin != null && browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.RANKING ->
            rankingSection
        activePlugin != null && browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.RECOMMEND ->
            latestPluginSection
        activePlugin != null && isTwoTierListMode && browseCategory != "全部" ->
            sectionUrlMap[browseCategory]?.let { url ->
                if (ExtSourcePluginEngine.isPluginSectionUrl(url)) ExtSourcePluginEngine.extractSectionValue(url) else browseCategory
            } ?: browseCategory
        browseMode == ExtBrowseMode.CATEGORY && browseCategory != "全部" &&
            categoryFilterUrl.isNullOrBlank() && !isLocalBuiltinCategory -> browseCategory
        else -> ""
    }
    val effectiveCategory = categoryFor(activeTab)
    val listEndpoint = activePlugin?.endpoints?.run { latest ?: rankings }
    val native = if (isTwoTierListMode) activePlugin?.filterSource(effectiveCategory) else null
    val directoryLock = remember(sourceKey, native, reloadSignal, localReload) { Mutex() }
    var directory by remember(directoryLock) { mutableStateOf<SourceDirectory?>(null) }
    var directoryIssue by remember(directoryLock) { mutableStateOf<Exception?>(null) }
    var directoryRetry by remember(directoryLock) { mutableIntStateOf(0) }
    suspend fun loadDirectory(): SourceDirectory = directoryLock.withLock {
        directory ?: requireNotNull(native).directory(requireNotNull(activePlugin)).also { directory = it }
    }
    LaunchedEffect(showFilters, directoryLock, directoryRetry) {
        if (showFilters && native != null && directory == null) {
            directoryIssue = null
            try { loadDirectory() }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { directoryIssue = e }
        }
    }
    val filterPlan = remember(isTwoTierListMode, filters, listEndpoint, selectedFilterUrl, categoryFilterUrl) {
        when {
            !isTwoTierListMode -> CatalogFilters().plan(null)
            selectedFilterUrl != null && categoryFilterUrl == selectedFilterUrl -> filters.copy(basic = ExtListFilter.ALL).plan(null)
            else -> filters.plan(listEndpoint)
        }
    }
    fun applyFilters(next: CatalogFilters) {
        showFilters = false
        if (filters == next) return
        filters = next
        if (browseMode == ExtBrowseMode.MAGNET && next.basic != ExtListFilter.DOWNLOAD) browseMode = ExtBrowseMode.ALL
        page = 1
        twoTierListState.requestScrollToItem(0)
    }
    val activePluginSortKey = when {
        activePlugin != null && isTwoTierListMode -> when (listSort) {
            ExtListSort.NEWEST -> "new"
            ExtListSort.MAGNET -> "magnet"
            ExtListSort.RATING -> "hot"
        }
        activePlugin != null && browseMode == ExtBrowseMode.MAGNET -> "magnet"
        else -> ""
    }
    val effectiveSortForRequest = when {
        browseMode == ExtBrowseMode.MAGNET ||
            (browseMode == ExtBrowseMode.SEARCH && searchScope == ExtSearchScope.MAGNETS) ||
            (isTwoTierListMode && listSort == ExtListSort.MAGNET) -> ExtCatalogSort.MAGNET
        isTwoTierListMode && activePlugin != null -> when (listSort) {
            ExtListSort.NEWEST -> ExtCatalogSort.NEWEST
            ExtListSort.RATING -> ExtCatalogSort.HOT
            ExtListSort.MAGNET -> ExtCatalogSort.MAGNET
        }
        isTwoTierListMode && listSort == ExtListSort.RATING -> ExtCatalogSort.HOT
        isTwoTierListMode && listSort == ExtListSort.NEWEST -> sort.takeIf { it != ExtCatalogSort.DEFAULT } ?: ExtCatalogSort.NEWEST
        else -> sort
    }

    // 内容上下文键（不含刷新计数）：用于在切换网盘/切换资源库子板块返回或切换 Tab 时匹配进程内缓存，
    // 防止旧列表误当作排行榜编名次，同时避免切盘返回后无意义重载主页。
    fun requestKeyFor(tab: ExtCatalogTab) = listOf(
        sourceKey,
        configured.toString(),
        browseMode.name,
        fetchTabFor(tab)?.name.orEmpty(),
        effectiveSortForRequest.name,
        period.name,
        categoryFor(tab),
        filterPlan.filterKey, filterPlan.year, filterPlan.month, filterPlan.tags, filterPlan.duration,
        filterPlan.local.toString(),
        if (native != null) filters.toString() else "",
        activePluginSortKey,
        categoryFilterUrl.orEmpty(),
        isLocalBuiltinCategory.toString(),
        isActorRanking.toString(),
        rankingCategory,
        if (rankingCategory == "top") topFilter else "",
        if (browseMode == ExtBrowseMode.SEARCH) searchScope.name else "",
        if (browseMode == ExtBrowseMode.SEARCH) submittedQuery else "",
        page.toString(),
    ).joinToString("|")
    val listRequestContextKey = requestKeyFor(activeTab)

    suspend fun fetchPage(targetTab: ExtCatalogTab, requestedPage: Int): com.cloud123.app.data.ExtCatalogPage {
        return if (activePlugin != null && targetTab == ExtCatalogTab.RANKING && rankingCategory == "top" && activePlugin.endpoints.topRanking != null) {
            ExtSourcePluginEngine.fetchTopRanking(activePlugin, topFilter, requestedPage)
        } else if (activePlugin != null && targetTab == ExtCatalogTab.SEARCH) {
            ExtSourcePluginEngine.fetchList(activePlugin, targetTab, effectiveSortForRequest, period, submittedQuery,
                requestedPage, searchScope = searchScope)
        } else if (activePlugin == null && !categoryFilterUrl.isNullOrBlank()) {
            ExtCatalogService.fetchListByUrl(
                url = categoryFilterUrl,
                siteName = siteName,
                referer = effectiveBaseUrl,
                page = requestedPage,
            )
        } else {
            ExtCatalogService.fetchList(
                baseUrl = effectiveBaseUrl,
                siteName = activePlugin?.name ?: siteName,
                tab = targetTab,
                sort = effectiveSortForRequest,
                period = period,
                query = if (targetTab == ExtCatalogTab.SEARCH) submittedQuery else "",
                page = requestedPage,
                category = effectiveCategory,
                filterKey = filterPlan.filterKey,
                filterYear = filterPlan.year,
                filterMonth = filterPlan.month,
                filterTags = filterPlan.tags,
                filterDuration = filterPlan.duration,
                sortKey = activePluginSortKey,
            )
        }
    }

    val metadata = remember(sourceKey, reloadSignal, localReload) { CatalogFilterCache() }
    suspend fun requestBatch(tab: ExtCatalogTab, n: Int, resume: CatalogCursor?): Pair<ExtCatalogPage, CatalogCursor?> {
        if (activePlugin != null && native != null && !filters.isEmpty) {
            val request = loadDirectory().request(filters)
            suspend fun filtered(number: Int) = request.fetch(activePlugin, number, activePluginSortKey)
            if (request.local.isEmpty) return filtered(n) to null
            val batch = searchCatalog(request.local, resume, effectiveCategory, metadata, list = ::filtered,
                detail = if (activePlugin.endpoints.detail == null) null else { item -> ExtCatalogService.fetchFilterDetail(activePlugin, item) })
            return batch.page to batch.cursor
        }
        if (activePlugin == null || filterPlan.local.isEmpty) return fetchPage(tab, n) to null
        // 远端已经接受的年份、基本条件或非默认排序不能被另一个标签页覆盖。
        val useLinks = activePlugin.mode == ExtPluginMode.HTML && filterPlan.local == filters && listSort == ExtListSort.NEWEST
        val batch = searchCatalog(filterPlan.local, resume, effectiveCategory, metadata,
            list = { fetchPage(tab, it) },
            tagPage = if (!useLinks) null else { url, number -> ExtSourcePluginEngine.fetchTopicPage(activePlugin, url, number) },
            detail = if (activePlugin.endpoints.detail == null) null else { item -> ExtCatalogService.fetchFilterDetail(activePlugin, item) },
        )
        return batch.page to batch.cursor
    }

    // 将新页追加在原列表末尾。切换筛选、刷新或退出时，旧请求不可覆盖新上下文。
    var appendRequested by remember(listRequestContextKey, reloadSignal, localReload) { mutableStateOf(false) }
    var appendError by remember(listRequestContextKey, reloadSignal, localReload) { mutableStateOf("") }
    var appendLogin by remember(listRequestContextKey, reloadSignal, localReload) { mutableStateOf("") }
    LaunchedEffect(listRequestContextKey, appendRequested, reloadSignal, localReload) {
        if (!appendRequested) return@LaunchedEffect
        try {
            val tab = effectiveFetchTab ?: return@LaunchedEffect
            if (loading || !hasNext || itemsContextKey != listRequestContextKey) return@LaunchedEffect
            val next = loadedThrough + 1
            val (more, nextCursor) = requestBatch(tab, next, cursor)
            coroutineContext.ensureActive()
            if (itemsContextKey != listRequestContextKey) return@LaunchedEffect
            if (tab == ExtCatalogTab.SEARCH && searchScope.isDirectory) {
                val merged = (directoryResults + more.collections).distinctBy { it.storageKey }
                hasNext = more.hasNext && merged.size > directoryResults.size
                directoryResults = merged
                loadedThrough = next
                return@LaunchedEffect
            }
            val merged = mergeFilms(items, more.items)
            hasNext = more.hasNext && (nextCursor != null || merged.size > items.size)
            cursor = nextCursor
            items = merged
            loadedThrough = next
            ExtCatalogSessionCache.putPage(sourceKey, listRequestContextKey, ExtCatalogCachedPage(
                items = merged, hasNext = hasNext, loadedThrough = next, latestItems = latestItems, cursor = cursor,
                filterLinks = filterLinks, sectionLinks = sectionLinks, sortLinks = sortLinks,
            ))
        } catch (cancel: CancellationException) { throw cancel }
        catch (login: ExtLoginRequiredException) { appendLogin = login.loginUrl.ifBlank { effectiveBaseUrl }; appendError = "网页登录后继续" }
        catch (verify: ResourceVerificationRequiredException) { appendLogin = verify.verifyUrl; appendError = "网页验证后继续" }
        catch (_: Exception) { appendError = "加载下一页失败，点击重试" }
        finally { if (coroutineContext.isActive) appendRequested = false }
    }
    val nextPageFooter: @Composable () -> Unit = {
        PluginPageFooter(listRequestContextKey, loadedThrough, hasNext, appendRequested || loading, appendError,
            auto = filterPlan.local.isEmpty || (native != null && cursor == null)) {
            if (appendLogin.isNotBlank()) onVerifySite(appendLogin) else {
                appendError = ""
                appendRequested = true
            }
        }
    }

    LaunchedEffect(
        listRequestContextKey,
        reloadSignal,
        localReload,
    ) {
        val targetTab = effectiveFetchTab
        val requestContextKey = listRequestContextKey
        val forceRefresh = reloadSignal != handledReloadSignal || localReload != handledLocalReload
        handledReloadSignal = reloadSignal
        handledLocalReload = localReload
        if (!configured || targetTab == null || (targetTab == ExtCatalogTab.RANKING && isActorRanking && activePlugin != null)) {
            loading = false
            return@LaunchedEffect
        }
        if (activePlugin == null && isLocalBuiltinCategory && items.isNotEmpty()) {
            itemsContextKey = requestContextKey
            loading = false
            return@LaunchedEffect
        }
        directoryResults = emptyList()
        if (targetTab == ExtCatalogTab.SEARCH && searchScope == ExtSearchScope.ACTORS) {
            items = emptyList()
            itemsContextKey = requestContextKey
            loading = false
            return@LaunchedEffect
        }
        if (targetTab == ExtCatalogTab.SEARCH && submittedQuery.isBlank()) {
            items = emptyList()
            itemsContextKey = requestContextKey
            hasNext = false
            errorText = ""
            verifyUrl = ""
            loading = false
            return@LaunchedEffect
        }
        if (!forceRefresh) {
            if (itemsContextKey == requestContextKey && items.isNotEmpty()) {
                loading = false
                return@LaunchedEffect
            }
            val cachedPage = ExtCatalogSessionCache.getPage(sourceKey, requestContextKey)
            if (cachedPage != null && cachedPage.items.isNotEmpty()) {
                itemsContextKey = requestContextKey
                loadedThrough = cachedPage.loadedThrough
                cursor = cachedPage.cursor
                items = cachedPage.items
                hasNext = cachedPage.hasNext
                if (cachedPage.sectionLinks.isNotEmpty()) sectionLinks = cachedPage.sectionLinks
                if (targetTab == ExtCatalogTab.DISCOVER && browseMode == ExtBrowseMode.TAB && page == 1) {
                    if (cachedPage.latestItems.isNotEmpty()) latestItems = cachedPage.latestItems
                    latestRemoteResult = null
                    if (cachedPage.filterLinks.isNotEmpty()) filterLinks = cachedPage.filterLinks
                    if (cachedPage.sortLinks.isNotEmpty()) sortLinks = cachedPage.sortLinks
                }
                errorText = ""
                verifyUrl = ""
                loginRequiredUrl = ""
                loading = false
                return@LaunchedEffect
            }
        }
        loading = true
        errorText = ""
        verifyUrl = ""
        loginRequiredUrl = ""
        try {
            val (res, firstCursor) = requestBatch(targetTab, page, null)
            coroutineContext.ensureActive()
            cursor = firstCursor
            itemsContextKey = requestContextKey
            loadedThrough = page
            directoryResults = res.collections
            items = res.items.distinctBy { it.storageKey }
            if (activePlugin != null && res.sectionLinks.isNotEmpty()) {
                sectionLinks = res.sectionLinks
            }
            val resolvedLatest = if (targetTab == ExtCatalogTab.DISCOVER && browseMode == ExtBrowseMode.TAB && page == 1) {
                res.items.take(18).also {
                    latestItems = it
                    latestRemoteResult = null
                    if (res.filterLinks.isNotEmpty()) filterLinks = res.filterLinks
                    if (res.sectionLinks.isNotEmpty()) sectionLinks = res.sectionLinks
                    if (res.sortLinks.isNotEmpty()) sortLinks = res.sortLinks
                }
            } else {
                emptyList()
            }
            hasNext = res.hasNext
            if (res.items.isNotEmpty()) {
                ExtCatalogSessionCache.putPage(
                    sourceKey = sourceKey,
                    contentKey = requestContextKey,
                    page = ExtCatalogCachedPage(
                        items = items,
                        loadedThrough = page,
                        cursor = cursor,
                        hasNext = res.hasNext,
                        latestItems = resolvedLatest,
                        filterLinks = res.filterLinks,
                        sectionLinks = res.sectionLinks,
                        sortLinks = res.sortLinks,
                    ),
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (login: ExtLoginRequiredException) {
            if (coroutineContext.isActive) {
                itemsContextKey = requestContextKey
                items = emptyList()
                hasNext = false
                loginRequiredUrl = login.loginUrl.ifBlank { activePlugin?.webBaseUrl?.ifBlank { effectiveBaseUrl } ?: effectiveBaseUrl }
                errorText = "请先登录"
            }
        } catch (verify: ResourceVerificationRequiredException) {
            if (coroutineContext.isActive) {
                itemsContextKey = requestContextKey
                items = emptyList()
                hasNext = false
                verifyUrl = verify.verifyUrl
                errorText = verify.message ?: "该站点需要完成人工验证"
            }
        } catch (err: Exception) {
            if (coroutineContext.isActive) {
                itemsContextKey = requestContextKey
                items = emptyList()
                hasNext = false
                errorText = err.message ?: "加载失败"
            }
        } finally {
            if (coroutineContext.isActive) loading = false
        }
    }

    // 插件模式：首页「近期更新」胶囊使用插件分区参数驱动主列表请求（latestPluginSection）
    LaunchedEffect(activePlugin?.id, activePlugin != null) {
        if (activePlugin != null) {
            // 插件模式下分区胶囊直接驱动上方主列表（browseMode=TAB, activeTab=RECOMMEND），无需额外重复请求
            latestRemoteResult = null
            latestFilterLoading = false
        }
    }

    // 站点提供了真实分区链接（有码/无码/欧美/动漫/FC2 等）或筛选链接时，切换首页「近期更新」胶囊自动拉取真实列表
    LaunchedEffect(baseUrl, latestFilter, sectionUrlMap, filterLinks, reloadSignal, localReload, activePlugin) {
        if (activePlugin != null) return@LaunchedEffect
        val requestedFilter = latestFilter
        val targetUrl = sectionUrlMap[requestedFilter] ?: filterLinks[requestedFilter]
        if (!configured || requestedFilter == "全部" || targetUrl.isNullOrBlank()) {
            latestRemoteResult = null
            latestFilterLoading = false
            return@LaunchedEffect
        }
        latestFilterLoading = true
        try {
            val res = ExtCatalogService.fetchListByUrl(
                url = targetUrl,
                siteName = siteName,
                referer = baseUrl,
                page = 1,
            )
            latestRemoteResult = requestedFilter to res.latestItems.ifEmpty { res.items }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            latestRemoteResult = null
        } finally {
            latestFilterLoading = false
        }
    }

    // 演员月榜加载（排行榜左侧「演员」分类）
    LaunchedEffect(isActorRanking, activeTab, browseMode, rankingSection, sourceKey, reloadSignal, localReload, period) {
        val forceRefresh = reloadSignal != handledActorRankReload || localReload != handledActorRankLocalReload
        handledActorRankReload = reloadSignal
        handledActorRankLocalReload = localReload
        if (!isActorRanking || activeTab != ExtCatalogTab.RANKING || browseMode != ExtBrowseMode.TAB || activePlugin == null) {
            actorRankingLoading = false
            return@LaunchedEffect
        }
        val rankKey = "$sourceKey|$rankingSection|${period.name}"
        if (!forceRefresh && actorRankingKey == rankKey && actorRankingItems.isNotEmpty()) {
            actorRankingLoading = false
            return@LaunchedEffect
        }
        actorRankingLoading = true
        loginRequiredUrl = ""
        try {
            val list = ExtSourcePluginEngine.fetchActorRanking(activePlugin, rankingSection)
            coroutineContext.ensureActive()
            actorRankingItems = list
            actorRankingKey = rankKey
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (login: ExtLoginRequiredException) {
            if (coroutineContext.isActive) {
                actorRankingItems = emptyList()
                actorRankingKey = ""
                loginRequiredUrl = login.loginUrl.ifBlank { activePlugin.webBaseUrl.ifBlank { effectiveBaseUrl } }
            }
        } catch (_: Exception) {
            if (coroutineContext.isActive) {
                actorRankingItems = emptyList()
                actorRankingKey = ""
            }
        } finally {
            if (coroutineContext.isActive) actorRankingLoading = false
        }
    }

    LaunchedEffect(
        sourceKey,
        configured,
        browseMode,
        searchScope,
        submittedQuery,
        reloadSignal,
        localReload,
    ) {
        val forceRefresh = reloadSignal != handledActorSearchReload || localReload != handledActorSearchLocalReload
        handledActorSearchReload = reloadSignal
        handledActorSearchLocalReload = localReload
        if (!configured || browseMode != ExtBrowseMode.SEARCH || searchScope != ExtSearchScope.ACTORS || submittedQuery.isBlank()) {
            actorSearchLoading = false
            return@LaunchedEffect
        }
        val searchKey = "$sourceKey|$submittedQuery"
        if (!forceRefresh && actorSearchKey == searchKey && actorSearchResults.isNotEmpty()) {
            actorSearchLoading = false
            return@LaunchedEffect
        }
        actorSearchLoading = true
        errorText = ""
        loginRequiredUrl = ""
        verifyUrl = ""
        try {
            val results = ExtCatalogService.searchActors(
                baseUrl = effectiveBaseUrl,
                siteName = activePlugin?.name ?: siteName,
                query = submittedQuery,
            )
            coroutineContext.ensureActive()
            actorSearchResults = results
            actorSearchKey = searchKey
            errorText = ""
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (login: ExtLoginRequiredException) {
            actorSearchResults = emptyList()
            actorSearchKey = ""
            loginRequiredUrl = login.loginUrl.ifBlank { effectiveBaseUrl }
            errorText = "请先登录"
        } catch (verify: ResourceVerificationRequiredException) {
            if (coroutineContext.isActive) {
                actorSearchResults = emptyList()
                actorSearchKey = ""
                verifyUrl = verify.verifyUrl
                errorText = verify.message ?: "该站点需要完成人工验证"
            }
        } catch (err: Exception) {
            if (coroutineContext.isActive) {
                actorSearchResults = emptyList()
                actorSearchKey = ""
                errorText = err.message ?: "演员搜索失败"
            }
        } finally {
            if (coroutineContext.isActive) actorSearchLoading = false
        }
    }

    fun submitSearch(overrideQuery: String? = null) {
        keyboard?.hide()
        val clean = (overrideQuery ?: queryInput).trim()
        if (clean.isEmpty()) {
            onShowToast("请输入搜索关键词或编号")
            return
        }
        queryInput = clean
        ExtCatalogStore.addSearchHistory(clean)
        browseMode = ExtBrowseMode.SEARCH
        submittedQuery = clean
        page = 1
    }

    fun returnToRecommend() {
        browseMode = ExtBrowseMode.TAB
        activeTab = ExtCatalogTab.RECOMMEND
        sort = ExtCatalogSort.DEFAULT
        browseCategory = "全部"
        filters = CatalogFilters()
        listSort = ExtListSort.NEWEST
        listSortMenuOpen = false
        searchOpen = false
        page = 1
    }

    fun toggleFavorite(item: ExtCatalogItem) {
        val added = ExtCatalogStore.toggleFavorite(item)
        onShowToast(if (added) "已加入我的关注" else "已取消关注")
    }

    val latestFilterOptions = remember(latestItems, sectionLinks, activePlugin) {
        if (activePlugin != null && sectionLinks.isNotEmpty()) {
            sectionLinks.map { it.label }.distinct().sortedBy(::sectionOrder)
        } else if (sectionLinks.isNotEmpty()) {
            (listOf("全部") + sectionLinks.map { it.label }).distinct()
        } else {
            val dynamic = latestItems.map { it.category.trim() }.filter { it.isNotEmpty() }.distinct()
            if (dynamic.size >= 2) {
                (listOf("全部") + dynamic.take(6)).distinct()
            } else {
                DEFAULT_LATEST_FILTERS
            }
        }
    }
    @Composable
    fun latestFor(currentItems: List<ExtCatalogItem>) = remember(currentItems, latestItems, latestFilter, latestRemoteResult, activePlugin, sectionLinks) {
        if (activePlugin != null) {
            // 已配置分区由站源筛选；缺少分区时才使用本地画质、字幕等筛选。
            if (sectionLinks.isNotEmpty() || latestFilter == "全部") currentItems.take(12)
            else ExtCatalogService.filterLatestItems(emptyList(), currentItems, latestFilter).take(12)
        } else if (latestFilter == "全部") {
            latestItems.ifEmpty { currentItems.take(8) }
        } else {
            val remote = latestRemoteResult?.takeIf { it.first == latestFilter }?.second
            remote ?: ExtCatalogService.filterLatestItems(latestItems, currentItems, latestFilter)
        }
    }
    @Composable
    fun displayedFor(currentItems: List<ExtCatalogItem>) = remember(currentItems, filterPlan.local, browseMode, searchScope, sort, isTwoTierListMode, isLocalBuiltinCategory, browseCategory, listSort, selectedSortUrl) {
        var list = when {
            isLocalBuiltinCategory -> ExtCatalogService.filterLatestItems(emptyList(), currentItems, browseCategory)
            else -> currentItems
        }
        if (browseMode == ExtBrowseMode.SEARCH) {
            list = when (searchScope) {
                ExtSearchScope.DOWNLOAD, ExtSearchScope.MAGNETS -> list.filter { ExtCatalogService.matchesItemFilter(it, "可下载") }
                ExtSearchScope.SUBTITLED -> list.filter { it.hasSub }
                else -> list
            }
        }
        if (browseMode == ExtBrowseMode.SEARCH && sort == ExtCatalogSort.NEWEST) list = list.sortedByDescending { it.date }
        if (isTwoTierListMode && selectedSortUrl.isNullOrBlank() && activePlugin == null) {
            list = when (listSort) {
                ExtListSort.NEWEST -> list.sortedByDescending { it.date }
                ExtListSort.MAGNET -> list.sortedWith(compareByDescending<ExtCatalogItem> { it.hasMagnet }.thenByDescending { it.date })
                ExtListSort.RATING -> list.sortedByDescending { it.rating * 100f + it.ratingCount.coerceAtMost(999) / 10f }
            }
        }
        // 已按标签链接、列表和详情核对过，不能拿只有徽标的卡片再筛一次。
        if (activePlugin != null || filterPlan.local.isEmpty) list else list.filter(filterPlan.local::matches)
    }

    val shownFollowItems = remember(favoriteItems, followFilter) {
        when (followFilter) {
            ExtFollowFilter.ALL -> favoriteItems
            ExtFollowFilter.SUB -> favoriteItems.filter { it.hasSub }
            ExtFollowFilter.LATEST -> favoriteItems.sortedByDescending { it.date }
        }
    }

    val categoryOptions = remember(items, latestItems) {
        val fromData = (latestItems + items).map { it.category.trim() }.filter { it.isNotEmpty() }.distinct()
        listOf("全部") + (fromData.ifEmpty { listOf("高清", "中字", "4K", "热门") }).take(8)
    }

    val visibleForTranslation = remember(activeTab, browseMode, items, latestItems, favoriteItems, historyItems) {
        when {
            browseMode == ExtBrowseMode.TAB && activeTab == ExtCatalogTab.HISTORY -> historyItems
            browseMode == ExtBrowseMode.FAVORITES -> favoriteItems
            browseMode == ExtBrowseMode.TAB && activeTab == ExtCatalogTab.RECOMMEND -> latestItems + favoriteItems.take(3) + items
            else -> items
        }.distinctBy { it.title }.map { it.title to it.code }
    }
    LaunchedEffect(showTranslated, visibleForTranslation, manualTranslateSignal) {
        if (!showTranslated || visibleForTranslation.isEmpty()) return@LaunchedEffect
        val isManual = manualTranslateSignal > 0
        val needCount = visibleForTranslation.count { (t, c) ->
            ExtTitleTranslator.getCached(t) == null && ExtTitleTranslator.needsTranslation(t, c)
        }
        if (needCount == 0) return@LaunchedEffect
        translatingTitles = true
        try {
            val done = ExtTitleTranslator.translateItems(visibleForTranslation)
            if (isManual && done.isEmpty()) {
                onShowToast("翻译失败，请稍后重试或检查 AI 字幕配置")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (isManual) onShowToast(err.message ?: "翻译失败")
        } finally {
            translatingTitles = false
            manualTranslateSignal = 0
        }
    }


    // 扩展片库内部返回优先级：先消费本板块内的搜索/子模式/非推荐 Tab 返回，避免直接落到 AppRoot 跳去网盘文件页。
    BackHandler(
        enabled = searchOpen || browseMode != ExtBrowseMode.TAB || activeTab != ExtCatalogTab.RECOMMEND,
    ) {
        keyboard?.hide()
        when {
            showFilters -> showFilters = false
            searchOpen || browseMode == ExtBrowseMode.SEARCH -> {
                returnToRecommend()
                searchOpen = false
                queryInput = ""
            }
            browseMode != ExtBrowseMode.TAB -> returnToRecommend()
            activeTab != ExtCatalogTab.RECOMMEND -> {
                activeTab = ExtCatalogTab.RECOMMEND
                page = 1
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {

        if (!configured) {
            PluginBar(ResourceSourcePrefs.DEFAULT_EXT_CATALOG_NAME, onExit) {
                PluginAction(MiuixSymbols.settings, "插件设置", click = onOpenSettings)
            }
            ExtPluginRequiredState(
                onOpenImportPlugin = onOpenImportPlugin,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }

        // 第 1 层：紧凑顶栏（站点名 + 搜索 / 刷新 / 网页验证；搜索态合并为单行搜索栏，减少顶部留白）
        val isSearchBarMode = searchOpen || browseMode == ExtBrowseMode.SEARCH
        val translateToggle: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .height(if (isSearchBarMode) 26.dp else 28.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(if (showTranslated) accent.pinkSoft else accent.surfaceSoft)
                    .clickable {
                        if (!showTranslated) {
                            manualTranslateSignal += 1
                            showTranslated = true
                        } else {
                            showTranslated = false
                        }
                    }
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (translatingTitles) {
                    CircularProgressIndicator(size = 12.dp, strokeWidth = 1.6.dp)
                } else {
                    Text(
                        text = if (showTranslated) "原" else "译",
                        color = if (showTranslated) accent.pink else colors.onSurface,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (isSearchBarMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.xs, end = Space.md, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (browseMode == ExtBrowseMode.SEARCH) {
                                returnToRecommend()
                            }
                            searchOpen = false
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MiuixSymbols.chevronBackward,
                        contentDescription = "返回推荐",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(accent.surfaceSoft)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        MiuixSymbols.search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariantSummary,
                        modifier = Modifier.size(15.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (queryInput.isEmpty()) {
                            Text(
                                text = "搜索标题、编号或关键词",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = queryInput,
                            onValueChange = { queryInput = it },
                            singleLine = true,
                            textStyle = TextStyle(color = colors.onSurface, fontSize = 13.sp),
                            cursorBrush = SolidColor(accent.pink),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (queryInput.isNotEmpty()) {
                        Icon(
                            MiuixSymbols.close1,
                            contentDescription = "清空",
                            tint = colors.onSurfaceVariantSummary,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable {
                                    queryInput = ""
                                    if (browseMode == ExtBrowseMode.SEARCH) {
                                        submittedQuery = ""
                                        page = 1
                                    }
                                },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(accent.pink)
                        .clickable { submitSearch() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "搜索",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                translateToggle()
                ExtHeaderIconBtn(
                    icon = MiuixSymbols.refresh,
                    contentDescription = "刷新",
                    tint = colors.onSurface,
                    enabled = !loading,
                    onClick = { localReload += 1 },
                    boxSize = 32.dp,
                    iconSize = 18.dp,
                )
            }
        }

        // 搜索类型分 Tab 与历史（搜索框已合并进第一行顶栏）
        if (isSearchBarMode) {
            val scopes = catalogScopes(activePlugin?.mode == ExtPluginMode.HTML)
            PluginTabs(scopes.map { it.label }, searchScope.label) { label ->
                val next = scopes.first { it.label == label }
                if (next != searchScope) {
                    searchScope = next
                    sort = ExtCatalogSort.DEFAULT
                    page = 1
                    browseMode = ExtBrowseMode.SEARCH
                }
            }
            if (searchScope == ExtSearchScope.MAGNETS && submittedQuery.isNotBlank()) {
                Text("在全网磁力中搜索 ›", color = accent.pink, fontSize = 13.sp,
                    modifier = Modifier.clickable { onOpenGlobalMagnetSearch(submittedQuery) }.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            // 搜索历史记录（未提交或输入为空时展开，一键重搜 / 单条移除 / 清空）
            if (searchHistory.isNotEmpty() && (browseMode != ExtBrowseMode.SEARCH || submittedQuery.isBlank() || queryInput.isBlank())) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "搜索历史",
                        color = colors.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "清空",
                        color = colors.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .clickable { ExtCatalogStore.clearSearchHistory() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = Space.md, end = Space.md, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    searchHistory.forEach { kw ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(accent.surfaceSoft)
                                .clickable { submitSearch(kw) }
                                .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = kw,
                                color = colors.onSurface,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                MiuixSymbols.close1,
                                contentDescription = "删除 $kw",
                                tint = colors.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { ExtCatalogStore.removeSearchHistory(kw) },
                            )
                        }
                    }
                }
            }
        }

        val isHome = browseMode == ExtBrowseMode.TAB && !isSearchBarMode
        if (!isHome && !isSearchBarMode) {
            val modeTitle = when (browseMode) {
                ExtBrowseMode.ALL -> "全部"
                ExtBrowseMode.ACTORS -> "女优"
                ExtBrowseMode.CATEGORY -> "分类"
                ExtBrowseMode.MAGNET -> "磁力"
                ExtBrowseMode.FAVORITES -> "收藏"
                else -> "搜索"
            }
            PluginBar(modeTitle, ::returnToRecommend) {
                if (browseMode == ExtBrowseMode.ACTORS) {
                    ExtHeaderIconBtn(MiuixSymbols.search, "搜女优", colors.onSurface, onClick = {
                        searchScope = ExtSearchScope.ACTORS
                        queryInput = ""; submittedQuery = ""; searchOpen = true; browseMode = ExtBrowseMode.SEARCH
                    }, boxSize = 48.dp)
                }
                if (isTwoTierListMode) {
                    ExtHeaderIconBtn(MiuixSymbols.filter, "影片筛选", if (filters.isEmpty) colors.onSurface else accent.pink,
                        onClick = { showFilters = true }, boxSize = 44.dp)
                    ExtHeaderIconBtn(displayStyle.icon(), "切换显示模式", colors.onSurface, onClick = {
                        displayStyle = displayStyle.next()
                        onShowToast(displayStyle.label)
                    }, boxSize = 44.dp)
                }
                ExtHeaderIconBtn(MiuixSymbols.refresh, "刷新", colors.onSurface, enabled = !loading, onClick = { localReload++ }, boxSize = 44.dp)
            }
        }
        if (showFilters && isTwoTierListMode) CatalogFilterSheet(
            items = if (itemsContextKey == listRequestContextKey) items else emptyList(),
            endpoint = listEndpoint, selected = filters, close = { showFilters = false }, apply = ::applyFilters,
            sourceGroups = if (native == null) null else directory?.groups.orEmpty(),
            directoryIssue = directoryIssue, retry = {
                val url = when (val issue = directoryIssue) {
                    is ExtLoginRequiredException -> issue.loginUrl.ifBlank { effectiveBaseUrl }
                    is ResourceVerificationRequiredException -> issue.verifyUrl
                    else -> ""
                }
                if (url.isBlank()) directoryRetry++ else { showFilters = false; onVerifySite(url) }
            },
        )
        val followingListState = rememberLazyListState()
        val historyListState = rememberLazyListState()
        val contents: @Composable androidx.compose.foundation.layout.ColumnScope.(ExtCatalogTab) -> Unit = { tab ->
        // 滑动时两页可以同时在屏幕上。邻页使用自己的缓存，不启动主列表请求。
        val pageKey = if (tab == activeTab) listRequestContextKey else requestKeyFor(tab)
        val pageItems = when {
            !isHome -> items.takeIf { itemsContextKey == pageKey }
            tab == ExtCatalogTab.FOLLOWING || tab == ExtCatalogTab.HISTORY -> emptyList()
            else -> ExtCatalogSessionCache.itemsForDisplay(sourceKey, pageKey, itemsContextKey, items)
        }
        val currentItems = pageItems.orEmpty()
        val listTransitioning = pageItems == null && !(browseMode == ExtBrowseMode.SEARCH && submittedQuery.isBlank())
        val ownsResult = tab == activeTab && (itemsContextKey == pageKey || !isHome || (tab == ExtCatalogTab.RANKING && isActorRanking))
        val pageError = if (ownsResult) errorText else ""
        val pageLogin = if (ownsResult) loginRequiredUrl else ""
        val pageVerify = if (ownsResult) verifyUrl else ""
        // 内容区分发
        when {
            browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.FOLLOWING -> {
                ExtSimpleItemFeed(
                    state = followingListState,
                    items = favoriteItems, emptyTitle = "暂无关注", emptyHint = "收藏的作品会显示在这里",
                    favoriteKeys = favoriteKeys, accent = accent, bottomClearance = bottomClearance,
                    showTranslated = showTranslated, titleCacheRev = titleCacheRev,
                    onOpenDetail = onOpenDetail, onToggleFavorite = ::toggleFavorite,
                )
            }
            // 足迹 Tab
            browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.HISTORY -> {
                ExtSimpleItemFeed(
                    state = historyListState,
                    items = historyItems,
                    emptyTitle = "暂无浏览足迹",
                    emptyHint = "在推荐或排行榜打开任意条目后会自动记录在这里",
                    favoriteKeys = favoriteKeys,
                    accent = accent,
                    bottomClearance = bottomClearance,
                    showTranslated = showTranslated,
                    titleCacheRev = titleCacheRev,
                    onOpenDetail = onOpenDetail,
                    onToggleFavorite = ::toggleFavorite,
                )
            }

            browseMode == ExtBrowseMode.FAVORITES -> PluginFavorites(
                bottomClearance, onOpenDetail, onOpenActor, onOpenCollection, { submitSearch(it); searchOpen = true }, onShowToast,
            )

            // 女优浏览子视图（推荐 / 有码 / 无码 / 欧美）
            browseMode == ExtBrowseMode.ACTORS && activePlugin != null -> {
                ExtCatalogActorsBrowse(
                    plugin = activePlugin,
                    sourceKey = sourceKey,
                    effectiveBaseUrl = effectiveBaseUrl,
                    activeTab = actorsBrowseTab,
                    page = actorsBrowsePage,
                    reloadSignal = reloadSignal,
                    localReload = localReload,
                    accent = accent,
                    bottomClearance = bottomClearance,
                    onSelectTab = { nextTab ->
                        actorsBrowseTab = nextTab
                        actorsBrowsePage = 1
                    },
                    onChangePage = { nextPage ->
                        actorsBrowsePage = nextPage.coerceAtLeast(1)
                    },
                    onOpenActor = onOpenActor,
                    onOpenActorRanking = if (activePlugin.endpoints.actorRanking != null) {
                        {
                            browseMode = ExtBrowseMode.TAB
                            activeTab = ExtCatalogTab.RANKING
                            isActorRanking = true
                            rankingCategory = "__actors__"
                            rankingSection = "censored"
                            page = 1
                        }
                    } else null,
                    onVerifySite = onVerifySite,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            // 首次加载骨架屏（仅非推荐/非排行视图直接全屏骨架，推荐与排行榜页保留页内骨架和导航栏）
            (loading || listTransitioning) && currentItems.isEmpty() &&
                !(browseMode == ExtBrowseMode.TAB &&
                    (tab == ExtCatalogTab.RECOMMEND || tab == ExtCatalogTab.RANKING)) &&
                !isTwoTierListMode -> {
                ExtSkeletonFeed(
                    isRecommend = false,
                    accent = accent,
                    bottomClearance = bottomClearance,
                )
            }

            // 非推荐/非排行的其它视图报错（保留骨架提示在列表区）
            errorText.isNotBlank() && currentItems.isEmpty() && !listTransitioning &&
                !(browseMode == ExtBrowseMode.TAB &&
                    (tab == ExtCatalogTab.RECOMMEND || tab == ExtCatalogTab.RANKING)) &&
                !isTwoTierListMode && !isActorRanking -> {
                ExtErrorState(
                    message = if (loginRequiredUrl.isNotBlank()) "请先登录" else errorText,
                    verifyUrl = verifyUrl.ifBlank { loginRequiredUrl },
                    onVerify = { onVerifySite(verifyUrl.ifBlank { loginRequiredUrl }) },
                    onRetry = { localReload += 1 },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            // 推荐首页（完整 5 层复刻，无广告条；失败/未登录时保留快捷入口与分区胶囊骨架）
            browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.RECOMMEND -> {
                val shownLatestItems = latestFor(currentItems)
                LazyColumn(
                    state = recommendListState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(
                        top = 16.dp,
                        bottom = bottomClearance + Space.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Space.md),
                ) {
                    val featured = (shownLatestItems + currentItems).distinctBy { it.storageKey }
                        .filter { it.coverUrl.isNotBlank() }.take(4)
                    // 保持首项的 key 不变，异步到达的精选不会被列表锚定到屏幕外。
                    item(key = "quick_entries") {
                        if (featured.isNotEmpty() && pageLogin.isBlank() && pageError.isBlank()) {
                            FeaturedCatalog(featured, onOpenDetail)
                            Spacer(Modifier.height(16.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md),
                            horizontalArrangement = Arrangement.spacedBy(15.dp),
                        ) {
                            ExtQuickEntryCard(
                                icon = MiuixSymbols.gridView,
                                label = "全部作品",
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    browseMode = ExtBrowseMode.ALL
                                    browseCategory = latestFilterOptions.firstOrNull() ?: "全部"
                                    filters = CatalogFilters()
                                    twoTierListState.requestScrollToItem(0)
                                    listSort = ExtListSort.NEWEST
                                    sort = ExtCatalogSort.DEFAULT
                                    page = 1
                                },
                            )
                            ExtQuickEntryCard(
                                icon = MiuixSymbols.profileOutline,
                                label = "演员",
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    browseMode = ExtBrowseMode.ACTORS
                                    actorsBrowseTab = ExtActorsBrowseTab.RECOMMEND
                                    actorsBrowsePage = 1
                                },
                            )
                            ExtQuickEntryCard(
                                icon = MiuixSymbols.link,
                                label = "磁力",
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    queryInput = ""
                                    submittedQuery = ""
                                    searchScope = ExtSearchScope.MAGNETS
                                    sort = ExtCatalogSort.DEFAULT
                                    searchOpen = true
                                    browseMode = ExtBrowseMode.SEARCH
                                    page = 1
                                },
                            )
                            ExtQuickEntryCard(
                                icon = MiuixSymbols.favorites,
                                label = "收藏",
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = { browseMode = ExtBrowseMode.FAVORITES },
                            )
                        }
                    }

                    // 近期更新（横滑竖版海报 + 分类胶囊 + 分页指示点）
                    if (activePlugin != null || latestItems.isNotEmpty() || currentItems.isNotEmpty() || latestFilter != "全部") {
                        item(key = "latest_section") {
                            val pluginLoginOnLatest = activePlugin != null && pageLogin.isNotBlank()
                            val pluginErrorOnLatest = activePlugin != null && !pluginLoginOnLatest && pageError.isNotBlank() && currentItems.isEmpty()
                            val latestLoadingState = if (activePlugin != null) {
                                (loading || listTransitioning) && currentItems.isEmpty() && !pluginLoginOnLatest && !pluginErrorOnLatest
                            } else {
                                latestFilterLoading
                            }
                            ExtLatestPosterSection(
                                items = if (pluginLoginOnLatest || pluginErrorOnLatest || (activePlugin != null && latestLoadingState)) emptyList() else shownLatestItems,
                                filters = latestFilterOptions,
                                activeFilter = latestFilter,
                                defaultFilter = defaultLatestFilter,
                                isLoading = latestLoadingState,
                                accent = accent,
                                showTranslated = showTranslated,
                                titleCacheRev = titleCacheRev,
                                loginMessage = when {
                                    pluginLoginOnLatest -> "请先登录站点账号后查看该分区"
                                    pluginErrorOnLatest -> pageError
                                    else -> ""
                                },
                                loginActionLabel = when {
                                    pluginLoginOnLatest -> "网页登录"
                                    pageVerify.isNotBlank() -> "网页验证"
                                    pluginErrorOnLatest -> "重试"
                                    else -> ""
                                },
                                onLoginAction = when {
                                    pluginLoginOnLatest -> ({ onVerifySite(pageLogin) })
                                    pageVerify.isNotBlank() -> ({ onVerifySite(pageVerify) })
                                    pluginErrorOnLatest -> ({ localReload += 1 })
                                    else -> null
                                },
                                onSelectFilter = { label ->
                                    latestFilter = label
                                    if (activePlugin != null) {
                                        val targetSec = sectionLinks.firstOrNull { it.label == label }?.let {
                                            ExtSourcePluginEngine.extractSectionValue(it.url)
                                        }.orEmpty()
                                        latestPluginSection = if (label == defaultLatestFilter) "" else targetSec
                                    }
                                },
                                onClearFilter = {
                                    latestFilter = defaultLatestFilter
                                    latestPluginSection = ""
                                },
                                onSearchFilter = {
                                    queryInput = latestFilter
                                    submittedQuery = latestFilter
                                    browseMode = ExtBrowseMode.SEARCH
                                    searchOpen = true
                                    page = 1
                                },
                                onSeeAll = {
                                    browseMode = ExtBrowseMode.ALL
                                    browseCategory = if (latestFilter in sectionUrlMap) latestFilter else "全部"
                                    filters = CatalogFilters(when (latestFilter) {
                                        "中字" -> ExtListFilter.SUB
                                        "高清" -> ExtListFilter.DOWNLOAD
                                        else -> ExtListFilter.ALL
                                    })
                                    twoTierListState.requestScrollToItem(0)
                                    listSort = if (latestFilter == "热门") ExtListSort.RATING else ExtListSort.NEWEST
                                    sort = ExtCatalogSort.NEWEST
                                    page = 1
                                },
                                onOpenDetail = onOpenDetail,
                            )
                        }
                    }

                    // 我的关注（含字幕 / 最新筛选）
                    item(key = "follow_section") {
                        ExtFollowSection(
                            items = shownFollowItems,
                            activeFilter = followFilter,
                            accent = accent,
                            showTranslated = showTranslated,
                            titleCacheRev = titleCacheRev,
                            onSelectFilter = { followFilter = it },
                            onManage = { browseMode = ExtBrowseMode.FAVORITES },
                            onOpenDetail = onOpenDetail,
                            onToggleFavorite = ::toggleFavorite,
                        )
                    }

                    // 近期更新与关注区下方继续展示本分区的完整推荐流。
                    if (currentItems.isNotEmpty()) {
                        item(key = "feed_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "精选推荐",
                                    color = colors.onSurface,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (currentItems.isNotEmpty()) "${currentItems.size} 部" else "",
                                    color = colors.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        items(currentItems, key = { "rec_${it.storageKey}" }) { item ->
                            ExtDualPreviewCard(
                                item = item,
                                isFavorite = item.storageKey in favoriteKeys,
                                accent = accent,
                                rankNumber = null,
                                modifier = Modifier.padding(horizontal = Space.md),
                                translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                                    ExtTitleTranslator.displayTitle(item.title, showTranslated)
                                },
                                onClick = { onOpenDetail(item) },
                                onToggleFavorite = { toggleFavorite(item) },
                            )
                        }

                        item(key = "rec_pager") {
                            if (ownsResult) nextPageFooter()
                        }
                    }
                }
            }

            // 排行榜 / 全部 / 分类 / 磁力 / 搜索 列表视图
            else -> {
                val displayedListItems = displayedFor(currentItems)
                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (isTwoTierListMode) {
                        val tabOptions = if (sectionLinks.isNotEmpty()) {
                            sectionLinks.map { it.label }.distinct().sortedBy(::sectionOrder)
                        } else if (browseMode == ExtBrowseMode.CATEGORY) {
                            categoryOptions
                        } else {
                            emptyList()
                        }
                        if (tabOptions.size > 1) {
                            PluginTabs(tabOptions, browseCategory) { sec ->
                                if (browseCategory != sec) {
                                    browseCategory = sec
                                    filters = filters.copy(topics = emptySet())
                                    twoTierListState.requestScrollToItem(0)
                                    page = 1
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                Row(Modifier.clip(CircleShape).background(accent.pinkSoft)
                                    .clickable(onClickLabel = "修改筛选条件") { showFilters = true }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(filters.toolbarLabel, color = accent.pink, fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    Icon(MiuixSymbols.chevronDown, null, tint = accent.pink, modifier = Modifier.size(13.dp))
                                }
                            }
                            if (!filters.isEmpty) {
                                Text("清空", color = colors.onSurfaceVariantSummary, fontSize = 13.sp,
                                    modifier = Modifier.clickable { applyFilters(CatalogFilters()) }.padding(8.dp))
                            }
                            Box {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(accent.pinkSoft)
                                        .clickable { listSortMenuOpen = true }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = listSort.label,
                                        color = accent.pink,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        imageVector = MiuixSymbols.chevronDown,
                                        contentDescription = "选择排序方式",
                                        tint = accent.pink,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                AnchoredActionMenu(
                                    expanded = listSortMenuOpen,
                                    onDismissRequest = { listSortMenuOpen = false },
                                    title = "排序方式",
                                    width = 192.dp,
                                ) {
                                    listOf(ExtListSort.NEWEST, ExtListSort.MAGNET).forEach { mode ->
                                        AnchoredActionMenuItem(
                                            text = mode.label,
                                            icon = MiuixSymbols.sort1,
                                            selected = listSort == mode,
                                            onClick = {
                                                listSort = mode
                                                twoTierListState.requestScrollToItem(0)
                                                listSortMenuOpen = false
                                                page = 1
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (loginRequiredUrl.isNotBlank() || (errorText.isNotBlank() && currentItems.isEmpty()) || ((loading || listTransitioning) && currentItems.isEmpty())) {
                            ExtInlineStatusBlock(
                                loading = (loading || listTransitioning) && errorText.isBlank() && loginRequiredUrl.isBlank(),
                                message = if (loginRequiredUrl.isNotBlank()) "请先登录"
                                else if (errorText.isNotBlank()) errorText else "加载中…",
                                actionText = if (loginRequiredUrl.isNotBlank()) "网页登录"
                                else if (verifyUrl.isNotBlank()) "网页验证" else "重试",
                                onAction = {
                                    if (loginRequiredUrl.isNotBlank()) onVerifySite(loginRequiredUrl)
                                    else if (verifyUrl.isNotBlank()) onVerifySite(verifyUrl)
                                    else localReload += 1
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else if (displayedListItems.isEmpty()) {
                            Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomClearance + 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.weight(.7f))
                                val scan = cursor
                                val missing = (scan?.unknown ?: 0) > 0
                                Icon(MiuixSymbols.search, null, tint = colors.onSurfaceVariantSummary.copy(alpha = .5f),
                                    modifier = Modifier.size(34.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(when {
                                    filters.isEmpty -> "暂无影片"
                                    missing && scan?.unknown == scan?.inspected -> "来源未提供影片标签"
                                    hasNext || missing -> "暂未找到匹配影片"
                                    else -> "没有符合条件的影片"
                                }, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (!filters.isEmpty) Text(when {
                                    missing -> "有 "+ scan?.unknown + " 部影片缺少标签，无法核对"
                                    hasNext -> "已查到第 " + (scan?.page ?: loadedThrough) + " 页，还有更多影片"
                                    else -> "轻点上方条件，试试其他组合"
                                }, color = colors.onSurfaceVariantSummary, fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 6.dp))
                                Spacer(Modifier.weight(1.3f))
                                if (hasNext) nextPageFooter()
                            }
                        } else {
                            LazyColumn(
                                state = twoTierListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = Space.md, end = Space.md,
                                    top = Space.xs, bottom = bottomClearance + Space.xl,
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                pluginFilmRows(displayedListItems, displayStyle, favoriteKeys, accent, showTranslated,
                                    titleCacheRev, onOpenDetail, ::toggleFavorite)
                                item(key = "list_pager") {
                                    nextPageFooter()
                                }
                            }
                        }
                    } else {
                        // 非两层筛选模式（排行榜 / 搜索）
                        val isRankingView = browseMode == ExtBrowseMode.TAB && tab == ExtCatalogTab.RANKING
                        val hasRankSections = activePlugin != null && sectionLinks.isNotEmpty()

                        val showSortRow = !isRankingView && (
                            browseMode != ExtBrowseMode.SEARCH ||
                                (!searchScope.isDirectory && searchScope != ExtSearchScope.ACTORS && searchScope != ExtSearchScope.MAGNETS && submittedQuery.isNotBlank())
                            )
                        if (showSortRow) {
                            val compactSort = browseMode == ExtBrowseMode.SEARCH
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = Space.md, vertical = if (compactSort) 1.dp else 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(ExtCatalogSort.DEFAULT, ExtCatalogSort.NEWEST).forEach { s ->
                                    ExtFilterPill(
                                        text = if (s == ExtCatalogSort.DEFAULT) "内容相关" else "发布日期",
                                        selected = effectiveSort == s,
                                        accent = accent,
                                        compact = compactSort,
                                        onClick = {
                                            if (sort != s) {
                                                sort = s
                                                page = 1
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (browseMode == ExtBrowseMode.SEARCH && searchScope.isDirectory && directoryResults.isNotEmpty() && !listTransitioning) {
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomClearance + 12.dp)) {
                                items(directoryResults, key = { it.storageKey }) { row -> ShelfRow(row.name) { onOpenCollection(row) } }
                                item { nextPageFooter() }
                            }
                        } else if (browseMode == ExtBrowseMode.SEARCH && searchScope == ExtSearchScope.ACTORS) {
                            when {
                                actorSearchLoading -> Box(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(size = 22.dp, strokeWidth = 2.dp)
                                }
                                errorText.isNotBlank() && submittedQuery.isNotBlank() -> ExtInlineStatusBlock(
                                    loading = false, message = errorText,
                                    actionText = if (loginRequiredUrl.isNotBlank()) "网页登录" else if (verifyUrl.isNotBlank()) "网页验证" else "重试",
                                    onAction = {
                                        val url = loginRequiredUrl.ifBlank { verifyUrl }
                                        if (url.isNotBlank()) onVerifySite(url) else localReload++
                                    }, modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                                actorSearchResults.isEmpty() -> Box(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (submittedQuery.isBlank()) "输入演员姓名后点击搜索" else "未找到相关演员",
                                        color = colors.onSurfaceVariantSummary,
                                        fontSize = 13.sp,
                                    )
                                }
                                else -> {
                                    val actorCtx = LocalContext.current
                                    val actorImgLoader = remember(actorCtx) { ExtImageLoader.get(actorCtx) }
                                    LazyColumn(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        contentPadding = PaddingValues(
                                            start = Space.md, end = Space.md,
                                            top = Space.xs, bottom = bottomClearance + Space.xl,
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        itemsIndexed(actorSearchResults, key = { idx, a -> "sa_${idx}_${a.storageKey}" }) { _, actor ->
                                            val headers = remember(effectiveBaseUrl, actor.avatarUrl) {
                                                ExtCatalogService.imageHeadersFor(effectiveBaseUrl, actor.avatarUrl)
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(accent.surfaceSoft)
                                                    .clickable { onOpenActor(actor, effectiveBaseUrl) }
                                                    .padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.secondaryContainer),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (actor.avatarUrl.isNotBlank()) {
                                                        var triedAltAvatar by remember(actor.avatarUrl) { mutableStateOf(false) }
                                                        val avatarReqUrl = if (triedAltAvatar) ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).ifBlank { actor.avatarUrl } else actor.avatarUrl
                                                        AsyncImage(
                                                            model = remember(avatarReqUrl, headers) {
                                                                buildDetailImageRequest(actorCtx, avatarReqUrl, headers)
                                                            },
                                                            imageLoader = actorImgLoader,
                                                            contentDescription = actor.name,
                                                            contentScale = ContentScale.Crop,
                                                            onError = {
                                                                if (!triedAltAvatar && ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).isNotBlank()) {
                                                                    triedAltAvatar = true
                                                                }
                                                            },
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                    } else {
                                                        Text(actor.name.take(1), color = accent.pink, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(actor.name, color = colors.onSurface, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                                    Text("点击查看演员主页与作品", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                                                }
                                                Icon(
                                                    MiuixSymbols.chevronForward,
                                                    contentDescription = null,
                                                    tint = colors.onSurfaceVariantSummary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (isRankingView && hasRankSections) {
                            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                LazyColumn(
                                    modifier = Modifier
                                        .width(94.dp)
                                        .fillMaxHeight()
                                        .background(colors.background),
                                    contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val rankCategories = buildList {
                                        add(Triple("top", "Top250", "top"))
                                        sectionLinks.filterNot { it.label == "动漫" || ExtSourcePluginEngine.extractSectionValue(it.url) == "anime" }
                                            .sortedBy { sectionOrder(it.label) }.forEach { sec ->
                                            val v = ExtSourcePluginEngine.extractSectionValue(sec.url).ifBlank { sec.label }
                                            add(Triple(v, sec.label, "movie"))
                                        }
                                        if (activePlugin?.endpoints?.actorRanking != null) {
                                            add(Triple("__actors__", "演员", "actors"))
                                        }
                                    }
                                    itemsIndexed(rankCategories, key = { idx, c -> "rk_cat_${c.first}_$idx" }) { _, cat ->
                                        val catKind = cat.third
                                        val selected = when (catKind) {
                                            "actors" -> isActorRanking
                                            "top" -> !isActorRanking && rankingCategory == "top"
                                            else -> !isActorRanking && rankingCategory != "top" &&
                                                (rankingSection == cat.first ||
                                                    (rankingSection.isBlank() && cat.first == "censored" && rankingCategory != "top"))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(Radius.sm))
                                                .background(if (selected) accent.pinkSoft else Color.Transparent)
                                                .clickable {
                                                    page = 1
                                                    loginRequiredUrl = ""
                                                    errorText = ""
                                                    when (catKind) {
                                                        "actors" -> {
                                                            isActorRanking = true
                                                            rankingCategory = "__actors__"
                                                        }
                                                        "top" -> {
                                                            isActorRanking = false
                                                            rankingCategory = "top"
                                                        }
                                                        else -> {
                                                            isActorRanking = false
                                                            rankingCategory = cat.first
                                                            rankingSection = cat.first
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            Text(
                                                text = cat.second,
                                                color = if (selected) accent.pink else colors.onSurfaceVariantSummary,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = Space.sm, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (isActorRanking) {
                                            listOf("censored" to "有码", "uncensored" to "无码", "western" to "欧美").forEach { (secVal, label) ->
                                                ExtFilterPill(
                                                    text = label,
                                                    selected = rankingSection == secVal || (rankingSection.isBlank() && secVal == "censored"),
                                                    accent = accent,
                                                    onClick = {
                                                        if (rankingSection != secVal) rankingSection = secVal
                                                    },
                                                )
                                            }
                                        } else if (rankingCategory == "top" && activePlugin?.endpoints?.topRanking != null) {
                                            PluginTopFilter(activePlugin, topFilter) { topFilter = it; page = 1 }
                                        } else if (rankingCategory != "top") {
                                            ExtCatalogPeriod.entries.forEach { p ->
                                                val label = activePlugin?.let { ExtSourcePluginEngine.resolvePeriodLabel(it, p) } ?: p.label
                                                ExtFilterPill(
                                                    text = label,
                                                    selected = period == p,
                                                    accent = accent,
                                                    onClick = {
                                                        if (period != p) {
                                                            period = p
                                                            page = 1
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }

                                    when {
                                        isActorRanking -> {
                                            when {
                                                actorRankingLoading || (tab != activeTab && actorRankingItems.isEmpty()) ->
                                                    ExtSkeletonFeed(false, accent, bottomClearance)
                                                actorRankingItems.isEmpty() -> ExtInlineStatusBlock(
                                                    loading = false,
                                                    message = if (loginRequiredUrl.isNotBlank()) "请先登录" else "暂无演员榜数据",
                                                    actionText = if (loginRequiredUrl.isNotBlank()) "网页登录" else "重试",
                                                    onAction = {
                                                        if (loginRequiredUrl.isNotBlank()) onVerifySite(loginRequiredUrl) else localReload++
                                                    },
                                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                                )
                                                else -> {
                                                    val actCtx = LocalContext.current
                                                    val actLoader = remember(actCtx) { ExtImageLoader.get(actCtx) }
                                                    LazyColumn(
                                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                                        contentPadding = PaddingValues(
                                                            start = Space.sm, end = Space.sm,
                                                            top = Space.xs, bottom = bottomClearance + Space.xl,
                                                        ),
                                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        itemsIndexed(actorRankingItems.chunked(3)) { _, row ->
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            ) {
                                                                row.forEach { actor ->
                                                                    val headers = remember(effectiveBaseUrl, actor.avatarUrl) {
                                                                        ExtCatalogService.imageHeadersFor(effectiveBaseUrl, actor.avatarUrl)
                                                                    }
                                                                    var triedAltAvatar by remember(actor.avatarUrl) { mutableStateOf(false) }
                                                                    val avatarReqUrl = if (triedAltAvatar) ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).ifBlank { actor.avatarUrl } else actor.avatarUrl
                                                                    Column(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .clip(RoundedCornerShape(10.dp))
                                                                            .background(accent.surfaceSoft)
                                                                            .clickable { onOpenActor(actor, effectiveBaseUrl) }
                                                                            .padding(bottom = 8.dp),
                                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                                    ) {
                                                                        AsyncImage(
                                                                            model = remember(avatarReqUrl, headers) {
                                                                                buildDetailImageRequest(actCtx, avatarReqUrl, headers)
                                                                            },
                                                                            imageLoader = actLoader,
                                                                            contentDescription = actor.name,
                                                                            onError = {
                                                                                if (!triedAltAvatar && ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).isNotBlank()) {
                                                                                    triedAltAvatar = true
                                                                                }
                                                                            },
                                                                            contentScale = ContentScale.Crop,
                                                                            modifier = Modifier
                                                                                .fillMaxWidth()
                                                                                .aspectRatio(1f)
                                                                                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                                                                                .background(colors.secondaryContainer),
                                                                        )
                                                                        Spacer(Modifier.height(6.dp))
                                                                        Text(
                                                                            text = actor.name,
                                                                            color = colors.onSurface,
                                                                            fontSize = 12.sp,
                                                                            fontWeight = FontWeight.Medium,
                                                                            maxLines = 1,
                                                                            overflow = TextOverflow.Ellipsis,
                                                                            modifier = Modifier.padding(horizontal = 4.dp),
                                                                        )
                                                                    }
                                                                }
                                                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        (pageLogin.isNotBlank() || pageError.isNotBlank()) && displayedListItems.isEmpty() && !loading -> {
                                            ExtInlineStatusBlock(
                                                loading = false,
                                                message = if (pageLogin.isNotBlank()) "请先登录" else pageError,
                                                actionText = when {
                                                    pageLogin.isNotBlank() -> "网页登录"
                                                    pageVerify.isNotBlank() -> "网页验证"
                                                    else -> "重试"
                                                },
                                                onAction = {
                                                    when {
                                                        pageLogin.isNotBlank() -> onVerifySite(pageLogin)
                                                        pageVerify.isNotBlank() -> onVerifySite(pageVerify)
                                                        else -> localReload += 1
                                                    }
                                                },
                                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                            )
                                        }

                                        (loading || listTransitioning) && displayedListItems.isEmpty() ->
                                            ExtSkeletonFeed(false, accent, bottomClearance)

                                        displayedListItems.isEmpty() -> Box(
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (rankingCategory == "top" && activePlugin?.endpoints?.topRanking == null) {
                                                    "TOP250 榜单需配置插件端点后查看"
                                                } else "当前筛选下暂无条目",
                                                color = colors.onSurfaceVariantSummary,
                                                fontSize = 13.sp,
                                            )
                                        }

                                        else -> {
                                            LazyColumn(
                                                state = rankingListState,
                                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                                contentPadding = PaddingValues(
                                                    start = Space.sm, end = Space.sm,
                                                    top = Space.xs, bottom = bottomClearance + Space.xl,
                                                ),
                                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                itemsIndexed(
                                                    items = displayedListItems,
                                                    key = { idx, item -> "rk_${rankingCategory}_${period}_${idx}_${item.storageKey}" },
                                                ) { idx, item ->
                                                    val rankNum = (page - 1) * 50 + idx + 1
                                                    ExtRankPreviewCard(
                                                        item = item,
                                                        isFavorite = item.storageKey in favoriteKeys,
                                                        accent = accent,
                                                        rankNumber = rankNum,
                                                        translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                                                            ExtTitleTranslator.displayTitle(item.title, showTranslated)
                                                        },
                                                        onClick = { onOpenDetail(item) },
                                                        onToggleFavorite = { toggleFavorite(item) },
                                                    )
                                                }
                                                item(key = "rank_pager") {
                                                    if (ownsResult) nextPageFooter()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (isRankingView && (listTransitioning || loading) && currentItems.isEmpty()) {
                            ExtSkeletonFeed(false, accent, bottomClearance)
                        } else if (pageLogin.isNotBlank() || (pageError.isNotBlank() && currentItems.isEmpty()) || ((loading || listTransitioning) && currentItems.isEmpty())) {
                            ExtInlineStatusBlock(
                                loading = (loading || listTransitioning) && pageError.isBlank() && pageLogin.isBlank(),
                                message = if (pageLogin.isNotBlank()) "请先登录"
                                else if (pageError.isNotBlank()) pageError else "加载中…",
                                actionText = if (pageLogin.isNotBlank()) "网页登录"
                                else if (pageVerify.isNotBlank()) "网页验证" else "重试",
                                onAction = {
                                    if (pageLogin.isNotBlank()) onVerifySite(pageLogin)
                                    else if (pageVerify.isNotBlank()) onVerifySite(pageVerify)
                                    else localReload += 1
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else if (displayedListItems.isEmpty()) {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (browseMode == ExtBrowseMode.SEARCH && submittedQuery.isBlank()) {
                                        "输入关键词或编号后点击搜索"
                                    } else "当前筛选下暂无条目",
                                    color = colors.onSurfaceVariantSummary,
                                    fontSize = 13.sp,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = if (isRankingView) rankingListState else otherListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = Space.md, end = Space.md,
                                    top = Space.xs, bottom = bottomClearance + Space.xl,
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(
                                    items = displayedListItems,
                                    key = { idx, item -> "${browseMode.name}_${tab.name}_${idx}_${item.storageKey}" },
                                ) { _, item ->
                                    ExtDualPreviewCard(
                                        item = item,
                                        isFavorite = item.storageKey in favoriteKeys,
                                        accent = accent,
                                        rankNumber = null,
                                        translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                                            ExtTitleTranslator.displayTitle(item.title, showTranslated)
                                        },
                                        onClick = { onOpenDetail(item) },
                                        onToggleFavorite = { toggleFavorite(item) },
                                    )
                                }
                                item(key = "list_pager") {
                                    if (ownsResult) nextPageFooter()
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        if (isHome) {
            PluginHomePager(activeTab, { next ->
                if (activeTab != next) { activeTab = next; page = 1 }
            }, when (activeTab) {
                ExtCatalogTab.RECOMMEND -> recommendListState
                ExtCatalogTab.RANKING -> rankingListState
                ExtCatalogTab.FOLLOWING -> followingListState
                ExtCatalogTab.HISTORY -> historyListState
                else -> null
            }, loading, { localReload++ }, header = {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExtHeaderIconBtn(MiuixSymbols.chevronBackward, "返回资源库", colors.onSurface, onClick = onExit, boxSize = 40.dp)
                    Text(ResourceSourcePrefs.DEFAULT_EXT_CATALOG_NAME, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        color = colors.onSurface, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (activeTab == ExtCatalogTab.HISTORY && historyItems.isNotEmpty()) {
                        ExtHeaderIconBtn(MiuixSymbols.delete, "清空足迹", colors.onSurface,
                            onClick = { ExtCatalogStore.clearHistory(); onShowToast("已清空浏览足迹") }, boxSize = 42.dp)
                    }
                    ExtHeaderIconBtn(MiuixSymbols.search, "搜索", colors.onSurface, onClick = {
                        queryInput = ""; submittedQuery = ""; searchScope = ExtSearchScope.MOVIES
                        sort = ExtCatalogSort.DEFAULT; searchOpen = true; browseMode = ExtBrowseMode.SEARCH; page = 1
                    }, boxSize = 44.dp, iconSize = 23.dp)
                    ExtHeaderIconBtn(MiuixSymbols.settings, "插件设置", colors.onSurface,
                        onClick = onOpenSettings, boxSize = 44.dp, iconSize = 23.dp)
                }
            }, content = contents)
        } else {
            PluginSubpage(browseMode) { contents(activeTab) }
        }
    }
}

@Composable
internal fun ExtHeaderIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    boxSize: androidx.compose.ui.unit.Dp = 36.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
) {
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun FeaturedCatalog(items: List<ExtCatalogItem>, onOpen: (ExtCatalogItem) -> Unit) {
    val state = rememberPagerState(pageCount = { items.size })
    val context = LocalContext.current
    val loader = remember(context) { ExtImageLoader.get(context) }
    val revision = ResourceSourcePrefs.revision
    Box(Modifier.fillMaxWidth().padding(horizontal = 17.dp).aspectRatio(2.44f).clip(RoundedCornerShape(19.dp))
        .background(MiuixTheme.colorScheme.primary.copy(.35f))) {
        HorizontalPager(state, modifier = Modifier.fillMaxSize()) { index ->
            val item = items[index]
            val url = item.stillUrls.firstOrNull() ?: item.coverUrl
            val request = remember(url, item.referer, revision) {
                val address = ExtImageDecoder.rewriteWithMirrorPrefix(url, ResourceSourcePrefs.loadExtImageMirrorPrefix())
                ImageRequest.Builder(context).data(address).apply {
                    ExtCatalogService.imageHeadersFor(item.referer, address).forEach { (k, v) -> addHeader(k, v) }
                    if (address != url) addHeader(ExtImageDecoder.HEADER_FALLBACK_URL, url)
                }.build()
            }
            Box(Modifier.fillMaxSize().clickable { onOpen(item) }) {
                AsyncImage(request, null, imageLoader = loader, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(.66f), Color.Transparent))))
                Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 72.dp, bottom = 17.dp)) {
                    Text("精选推荐", color = Color.White.copy(.9f), fontSize = 12.sp)
                    Text(item.title.ifBlank { item.code }, color = Color.White, fontSize = 21.sp, lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        if (items.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(15.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.indices.forEach { n ->
                val selected = n == state.currentPage
                Box(Modifier.size(if (selected) 15.dp else 5.dp, 5.dp).background(Color.White.copy(if (selected) 1f else .5f), CircleShape))
            }
        }
    }
}

@Composable
private fun ExtQuickEntryCard(
    icon: ImageVector,
    label: String,
    accent: ExtAccentPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = when (icon) {
        MiuixSymbols.gridView -> MiuixTheme.colorScheme.primary
        MiuixSymbols.profileOutline -> Color(0xffa573ee)
        MiuixSymbols.link -> accent.green
        else -> Color(0xffffa123)
    }
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(41.dp).background(tint.copy(.115f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
        }
        Text(label, color = MiuixTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun ExtFilterPill(
    text: String,
    selected: Boolean,
    accent: ExtAccentPalette,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val pillBg by animateColorAsState(
        targetValue = if (selected) accent.pinkSoft else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "extPillBg",
    )
    val pillText by animateColorAsState(
        targetValue = if (selected) accent.pink else colors.onSurfaceVariantSummary,
        animationSpec = tween(durationMillis = 180),
        label = "extPillText",
    )
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(pillBg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 11.dp else 15.dp, vertical = if (compact) 6.dp else 8.dp),
    ) {
        Text(
            text = text,
            color = pillText,
            fontSize = if (compact) 11.5.sp else 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 每页三张封面，左右滑动切换。 */
@Composable
private fun ExtLatestPosterSection(
    items: List<ExtCatalogItem>,
    filters: List<String>,
    activeFilter: String,
    defaultFilter: String = "全部",
    isLoading: Boolean = false,
    accent: ExtAccentPalette,
    showTranslated: Boolean,
    titleCacheRev: Int,
    loginMessage: String = "",
    loginActionLabel: String = "网页登录",
    onLoginAction: (() -> Unit)? = null,
    onSelectFilter: (String) -> Unit,
    onClearFilter: () -> Unit = {},
    onSearchFilter: () -> Unit = {},
    onSeeAll: () -> Unit,
    onOpenDetail: (ExtCatalogItem) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val pages = remember(items) { items.chunked(3) }
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    LaunchedEffect(activeFilter) {
        if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
    }

    Column(
        modifier = Modifier.animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Space.md, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("近期更新", color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (isLoading) CircularProgressIndicator(size = 13.dp, strokeWidth = 1.6.dp, modifier = Modifier.padding(start = 5.dp))
            Row(Modifier.weight(1f).padding(start = 10.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.End) {
                filters.forEach { f ->
                    ExtFilterPill(f, activeFilter == f, accent, { onSelectFilter(f) }, compact = true)
                }
            }
            PluginAction(MiuixSymbols.filter, "全部作品与筛选", click = onSeeAll)
        }

        AnimatedContent(
            targetState = Triple(activeFilter, isLoading, pages.isNotEmpty()),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(110)) },
            label = "extLatestSectionContent",
        ) { (_, loadingNow, hasPages) ->
            if (hasPages) {
                HorizontalPager(
                    state = pagerState,
                    pageSpacing = 12.dp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                ) { pageIdx ->
                    val pageItems = pages.getOrNull(pageIdx).orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        pageItems.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                rowItems.forEach { item ->
                                    ExtPosterCard(
                                        item = item,
                                        accent = accent,
                                        modifier = Modifier.weight(1f),
                                        highlightFilter = activeFilter,
                                        home = true,
                                        translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                                            ExtTitleTranslator.displayTitle(item.title, showTranslated)
                                        },
                                        onClick = { onOpenDetail(item) },
                                    )
                                }
                                repeat((3 - rowItems.size).coerceAtLeast(0)) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            } else if (loadingNow) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md)
                        .height(104.dp)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(accent.surfaceSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                }
            } else if (loginMessage.isNotBlank() || activeFilter != "全部") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(accent.surfaceSoft)
                        .padding(horizontal = Space.md, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = loginMessage.ifBlank { "当前页暂无「$activeFilter」条目" },
                        color = colors.onSurfaceVariantSummary,
                        fontSize = 12.5.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (activeFilter != defaultFilter) {
                            ExtFilterPill(
                                text = if (defaultFilter == "全部") "查看全部" else "返回$defaultFilter",
                                selected = false,
                                accent = accent,
                                onClick = onClearFilter,
                            )
                        }
                        if (onLoginAction != null) {
                            ExtFilterPill(
                                text = loginActionLabel.ifBlank { "网页登录" },
                                selected = true,
                                accent = accent,
                                onClick = onLoginAction,
                            )
                        } else {
                            ExtFilterPill(
                                text = "搜「$activeFilter」",
                                selected = true,
                                accent = accent,
                                onClick = onSearchFilter,
                            )
                        }
                    }
                }
            }
        }

        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 1.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(accent.surfaceSoft)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pages.size.coerceAtMost(5)) { i ->
                        val active = i == pagerState.currentPage.coerceAtMost(4)
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 14.dp else 5.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "extLatestDotWidth",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (active) accent.pink else colors.onSurfaceVariantSummary.copy(alpha = 0.35f),
                            animationSpec = tween(durationMillis = 180),
                            label = "extLatestDotColor",
                        )
                        Box(
                            modifier = Modifier
                                .width(dotWidth)
                                .height(5.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(dotColor),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExtPosterCard(
    item: ExtCatalogItem,
    accent: ExtAccentPalette,
    modifier: Modifier = Modifier,
    highlightFilter: String = "",
    translatedTitle: String? = null,
    home: Boolean = false,
    unfollow: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val sourceRev = ResourceSourcePrefs.revision
    val mirrorPrefix = remember(sourceRev) { ResourceSourcePrefs.loadExtImageMirrorPrefix() }
    val mirroredCover = remember(item.coverUrl, mirrorPrefix) {
        ExtImageDecoder.rewriteWithMirrorPrefix(item.coverUrl, mirrorPrefix)
    }
    var fallbackOrigin by remember(item.coverUrl, mirrorPrefix) { mutableStateOf(false) }
    val activeCoverUrl = if (fallbackOrigin) item.coverUrl else mirroredCover
    val headers = remember(item.referer, activeCoverUrl, sourceRev) {
        ExtCatalogService.imageHeadersFor(item.referer, activeCoverUrl)
    }
    val extImageLoader = remember(context) { ExtImageLoader.get(context) }
    Column(
        modifier = modifier.clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(.756f)
                .clip(RoundedCornerShape(13.dp))
                .background(accent.surfaceSoft),
        ) {
            if (activeCoverUrl.isNotBlank()) {
                AsyncImage(
                    model = remember(activeCoverUrl, headers, item.coverUrl) {
                        ImageRequest.Builder(context)
                            .data(activeCoverUrl)
                            .apply {
                                headers.forEach { (k, v) -> addHeader(k, v) }
                                if (activeCoverUrl != item.coverUrl) {
                                    addHeader(ExtImageDecoder.HEADER_FALLBACK_URL, item.coverUrl)
                                }
                            }
                            .memoryCacheKey(activeCoverUrl)
                            .crossfade(false)
                            .build()
                    },
                    imageLoader = extImageLoader,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    onError = {
                        if (!fallbackOrigin && mirroredCover != item.coverUrl) {
                            fallbackOrigin = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    MiuixSymbols.image,
                    contentDescription = null,
                    tint = colors.onSurfaceVariantSummary.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp).align(Alignment.Center),
                )
            }
            if (item.isLtx) {
                ExtLtxCornerBadge(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                )
            }
            if (unfollow != null) {
                Box(Modifier.align(Alignment.TopEnd).size(42.dp).clickable(onClick = unfollow), contentAlignment = Alignment.Center) {
                    Icon(MiuixSymbols.favoritesFill, "取消关注", Modifier.size(27.dp).background(Color.Black.copy(.4f), CircleShape).padding(6.dp), tint = Color.White)
                }
            } else if (home) {
                val tag = when {
                    item.is4k -> "4K"
                    item.hasSub -> "中字"
                    item.isHd -> "高清"
                    else -> ""
                }
                if (tag.isNotEmpty()) Text(tag, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.Black.copy(.62f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp))
            } else if (item.rating > 0f) {
                Text(String.format(Locale.US, "%.1f", item.rating), color = accent.amber, fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
            }
        }
        if (home) {
            Text(translatedTitle?.takeIf { it.isNotBlank() } ?: item.title, color = colors.onSurface, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            if (unfollow == null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(item.code.ifBlank { item.date }, color = colors.onSurfaceVariantSummary, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (item.rating > 0f) {
                    Text("★ ", fontSize = 11.sp, color = accent.amber)
                    Text(String.format(Locale.US, "%.1f", item.rating), fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                }
            }
            return@Column
        }
        Spacer(Modifier.height(1.dp))
        Text(
            text = translatedTitle?.takeIf { it.isNotBlank() } ?: item.title,
            color = colors.onSurface,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.code.isNotBlank()) {
                Text(
                    text = item.code,
                    color = accent.pink,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            when {
                highlightFilter == "4K" && item.is4k -> Text(
                    text = "4K",
                    color = accent.pink,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                highlightFilter == "高清" && item.isHd -> Text(
                    text = if (item.is4k) "4K" else "高清",
                    color = accent.blue,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                item.hasSub -> Text(
                    text = "字幕",
                    color = accent.amber,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                item.is4k -> Text(
                    text = "4K",
                    color = accent.blue,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                item.isHd -> Text(
                    text = "高清",
                    color = accent.blue,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                item.hasMagnet -> Text(
                    text = "有资源",
                    color = accent.green,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                item.isLtx -> Text(
                    text = "LTX",
                    color = accent.blue,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                item.badge.isNotBlank() -> Text(
                    text = when {
                        item.badge.equals("HD", true) -> "高清"
                        item.badge.equals("磁力", true) -> "有资源"
                        else -> item.badge
                    },
                    color = accent.green,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
        if (item.date.isNotBlank()) {
            Text(
                text = item.date,
                color = colors.onSurfaceVariantSummary.copy(alpha = 0.85f),
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ExtFollowSection(
    items: List<ExtCatalogItem>,
    activeFilter: ExtFollowFilter,
    accent: ExtAccentPalette,
    showTranslated: Boolean,
    titleCacheRev: Int,
    onSelectFilter: (ExtFollowFilter) -> Unit,
    onManage: () -> Unit,
    onOpenDetail: (ExtCatalogItem) -> Unit,
    onToggleFavorite: (ExtCatalogItem) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier.animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Space.md, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的关注", color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.weight(1f).padding(start = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.End) {
                ExtFollowFilter.entries.forEach { f ->
                    ExtFilterPill(f.label, activeFilter == f, accent, { onSelectFilter(f) }, compact = true)
                }
            }
            PluginAction(MiuixSymbols.chevronForward, "管理我的关注", click = onManage)
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md)
                    .clip(RoundedCornerShape(Radius.sm))
                    .background(accent.surfaceSoft)
                    .padding(horizontal = Space.md, vertical = 12.dp),
            ) {
                Text(
                    text = "暂无关注条目，点卡片右上角爱心或详情页收藏即可在此快速回看",
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.md), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items.take(3).forEach { item ->
                    ExtPosterCard(item, accent, Modifier.weight(1f), home = true, unfollow = { onToggleFavorite(item) },
                        translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                            ExtTitleTranslator.displayTitle(item.title, showTranslated)
                        }, onClick = { onOpenDetail(item) })
                }
                repeat((3 - items.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 双联卡右侧的剧照只在卡片进入列表后补取，不影响详情页足迹。 */
@Composable
internal fun BoxScope.ExtStillBanner(item: ExtCatalogItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(emptySet<String>()) }
    var gallery by remember { mutableStateOf(ExtCatalogService.cachedStills(item)) }
    val listed = remember(item.sampleUrls) { item.stillUrls }
    val previews = remember(gallery, failed) {
        // 等剧照时先沿用封面，横滑中不闪出「暂无图片」图标。
        item.bannerUrls(gallery, failed).ifEmpty {
            listOfNotNull(item.coverUrl.takeIf { it.isNotBlank() && it !in failed })
        }
    }
    val needsGallery = LocalCatalogPageActive.current && gallery == null && previews.size < 2 && ExtCatalogService.isConfigured(item.detailUrl)
    LaunchedEffect(needsGallery) {
        if (!needsGallery) return@LaunchedEffect
        // Avoid detail requests for cards that are only passing through the viewport.
        delay(250)
        gallery = try {
            withTimeoutOrNull(8_000) { ExtCatalogService.fetchStills(item) }.orEmpty()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A card must not interrupt scrolling with a site-verification prompt.
            emptyList()
        }
    }
    if (previews.isEmpty()) {
        if (needsGallery) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center).size(18.dp))
        } else {
            Icon(MiuixSymbols.image, contentDescription = "暂无图片", modifier = Modifier.align(Alignment.Center).size(22.dp))
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { previews.size })
    HorizontalPager(
        state = pagerState,
        key = { previews[it] },
        userScrollEnabled = previews.size > 1,
        modifier = Modifier.fillMaxSize().clickable {
            if (previews.size == 1) {
                onClick()
            } else {
                scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1) % previews.size) }
            }
        },
    ) { index ->
        val url = previews.getOrNull(index) ?: return@HorizontalPager
        val cover = url == item.coverUrl
        val referer = if (cover || url in listed) item.referer else item.detailUrl
        val sourceRev = ResourceSourcePrefs.revision
        val mirrorPrefix = remember(sourceRev) { ResourceSourcePrefs.loadExtImageMirrorPrefix() }
        val mirroredUrl = remember(url, mirrorPrefix) { ExtImageDecoder.rewriteWithMirrorPrefix(url, mirrorPrefix) }
        var fallbackOrigin by remember(url, mirrorPrefix) { mutableStateOf(false) }
        val activeUrl = if (fallbackOrigin) url else mirroredUrl
        val extImageLoader = remember(context) { ExtImageLoader.get(context) }
        AsyncImage(
            model = remember(activeUrl, referer, sourceRev) {
                buildDetailImageRequest(
                    context = context,
                    url = activeUrl,
                    headers = ExtCatalogService.imageHeadersFor(referer, activeUrl),
                    placeholderKey = url,
                    applyMirror = false,
                )
            },
            imageLoader = extImageLoader,
            contentDescription = if (cover) "横版封面" else "剧照 ${index + 1} / ${previews.size}",
            contentScale = ContentScale.Crop,
            onError = {
                if (!fallbackOrigin && mirroredUrl != url) {
                    fallbackOrigin = true
                } else {
                    failed = failed + url
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    if (previews.size > 1) {
        val position = pagerState.currentPage.coerceIn(previews.indices)
        Row(
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 7.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.42f))
                .padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (previews.size > 5) {
                Text(text = "${position + 1} / ${previews.size}", color = Color.White, fontSize = 10.sp)
            } else {
                repeat(previews.size) { i ->
                    Box(
                        modifier = Modifier.size(if (i == position) 6.dp else 5.dp).clip(CircleShape)
                            .background(if (i == position) Color.White else Color.White.copy(alpha = 0.48f)),
                    )
                }
            }
        }
    }
}

/**
 * 无边框通透双联预览卡片（对齐官方移动端视觉）：
 * - 图区：左竖版封面（34% 宽） + 右侧剧照（66% 宽），可横滑或轻点换图，无剧照才显示横版封面。
 * - 下部直接排在页面底色上（去掉多余套盒），呈现标题、五星评分人数与彩色三段元数据。
 */
@Composable
internal fun ExtDualPreviewCard(
    item: ExtCatalogItem,
    isFavorite: Boolean,
    accent: ExtAccentPalette,
    rankNumber: Int?,
    modifier: Modifier = Modifier,
    translatedTitle: String? = null,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val sourceRev = ResourceSourcePrefs.revision
    val mirrorPrefix = remember(sourceRev) { ResourceSourcePrefs.loadExtImageMirrorPrefix() }
    val mirroredCover = remember(item.coverUrl, mirrorPrefix) {
        ExtImageDecoder.rewriteWithMirrorPrefix(item.coverUrl, mirrorPrefix)
    }
    var fallbackOrigin by remember(item.coverUrl, mirrorPrefix) { mutableStateOf(false) }
    val activeCoverUrl = if (fallbackOrigin) item.coverUrl else mirroredCover
    val coverHeaders = remember(item.referer, activeCoverUrl, sourceRev) {
        ExtCatalogService.imageHeadersFor(item.referer, activeCoverUrl)
    }
    val extImageLoader = remember(context) { ExtImageLoader.get(context) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // 双联媒体区：左竖封面 + 右横预览轮播（直接浮在底色上）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 左竖版封面
            Box(
                modifier = Modifier
                    .weight(0.34f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.surfaceSoft),
            ) {
                if (activeCoverUrl.isNotBlank()) {
                    AsyncImage(
                        model = remember(activeCoverUrl, coverHeaders, item.coverUrl) {
                            ImageRequest.Builder(context)
                                .data(activeCoverUrl)
                                .apply {
                                    coverHeaders.forEach { (k, v) -> addHeader(k, v) }
                                    if (activeCoverUrl != item.coverUrl) {
                                        addHeader(ExtImageDecoder.HEADER_FALLBACK_URL, item.coverUrl)
                                    }
                                }
                                .memoryCacheKey(activeCoverUrl)
                                .crossfade(false)
                                .build()
                        },
                        imageLoader = extImageLoader,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        onError = {
                            if (!fallbackOrigin && mirroredCover != item.coverUrl) {
                                fallbackOrigin = true
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        MiuixSymbols.image,
                        contentDescription = null,
                        tint = colors.onSurfaceVariantSummary.copy(alpha = 0.4f),
                        modifier = Modifier.size(22.dp).align(Alignment.Center),
                    )
                }
                if (rankNumber != null) {
                    val badgeBg = when (rankNumber) {
                        1 -> accent.pink
                        2 -> accent.amber
                        3 -> Color(0xFF4A90D9)
                        else -> Color.Black.copy(alpha = 0.68f)
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "#$rankNumber",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (item.isLtx) {
                    ExtLtxCornerBadge(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(5.dp),
                    )
                }
            }

            // 右横向预览图轮播
            Box(
                modifier = Modifier
                    .weight(0.66f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.surfaceSoft),
            ) {
                key(item.storageKey, item.coverUrl, item.sampleUrls) {
                    ExtStillBanner(item, onClick)
                }

                // 右上角轻量收藏开关
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                        contentDescription = if (isFavorite) "取消关注" else "关注",
                        tint = if (isFavorite) accent.pink else Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // 下半部 3 行信息直接排在底色上，通透留白
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.5.dp),
        ) {
            Text(
                text = translatedTitle?.takeIf { it.isNotBlank() } ?: item.title,
                color = colors.onSurface,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.rating > 0f) {
                val filledStars = (item.rating / 2f).roundToInt().coerceIn(0, 5)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    repeat(5) { idx ->
                        Icon(
                            imageVector = MiuixSymbols.starFill,
                            contentDescription = null,
                            tint = if (idx < filledStars) accent.amber else accent.starDim,
                            modifier = Modifier.size(12.5.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = String.format(Locale.US, "%.1f", item.rating),
                        color = accent.amber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (item.ratingCount > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${item.ratingCount}人",
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }

            ExtItemMetaBadgesRow(
                item = item,
                accent = accent,
                fontSizeSp = 11.5f,
            )
        }
    }
}

/** 排行榜卡片：上方剧照大图轮播（含左上角名次徽章）+ 下方左小方封面与右侧标题/评分/番号日期标签。 */
@Composable
private fun ExtRankPreviewCard(
    item: ExtCatalogItem,
    isFavorite: Boolean,
    accent: ExtAccentPalette,
    rankNumber: Int?,
    translatedTitle: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val sourceRev = ResourceSourcePrefs.revision
    val coverTarget = remember(item.coverUrl) { ExtCatalogService.portraitCoverOf(item.coverUrl) }
    val wideFallback = remember(coverTarget) { ExtCatalogService.wideCoverOf(coverTarget) }
    // 欧美作品镜像竖封偶发 404：回退链 = 镜像竖封 -> 镜像横封(自适应裁切) -> 原站地址
    var useWideFallback by remember(coverTarget, sourceRev) { mutableStateOf(false) }
    val activeCoverUrl = if (useWideFallback && wideFallback.isNotBlank()) wideFallback else coverTarget
    val coverHeaders = remember(item.referer, activeCoverUrl, sourceRev) {
        ExtCatalogService.imageHeadersFor(item.referer, activeCoverUrl)
    }
    val extImageLoader = remember(context) { ExtImageLoader.get(context) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.surfaceSoft),
        ) {
            key(item.storageKey, item.coverUrl, item.sampleUrls) {
                ExtStillBanner(item, onClick)
            }
            if (rankNumber != null) {
                val badgeBg = when (rankNumber) {
                    1 -> accent.amber
                    2 -> accent.amber.copy(alpha = 0.85f)
                    else -> Color(0xFFE5A94B)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeBg.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$rankNumber",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(onClick = onToggleFavorite),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isFavorite) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                    contentDescription = if (isFavorite) "取消关注" else "关注",
                    tint = if (isFavorite) accent.pink else Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 76.dp, height = 84.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.surfaceSoft),
            ) {
                if (activeCoverUrl.isNotBlank()) {
                    AsyncImage(
                        model = remember(activeCoverUrl, coverHeaders, sourceRev) {
                            buildDetailImageRequest(context, activeCoverUrl, coverHeaders)
                        },
                        imageLoader = extImageLoader,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        onError = {
                            if (!useWideFallback && wideFallback.isNotBlank() && wideFallback != coverTarget) {
                                useWideFallback = true
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (item.isLtx) {
                    ExtLtxCornerBadge(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = translatedTitle?.takeIf { it.isNotBlank() } ?: item.title.removePrefix(item.code).trim().ifBlank { item.title },
                    color = colors.onSurface,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.rating > 0f) {
                    val filledStars = (item.rating / 2f).roundToInt().coerceIn(0, 5)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        repeat(5) { idx ->
                            Icon(
                                imageVector = MiuixSymbols.starFill,
                                contentDescription = null,
                                tint = if (idx < filledStars) accent.amber else accent.starDim,
                                modifier = Modifier.size(11.5.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f", item.rating),
                            color = accent.amber,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (item.ratingCount > 0) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${item.ratingCount}人",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
                ExtItemMetaBadgesRow(
                    item = item,
                    accent = accent,
                    fontSizeSp = 11f,
                )
            }
        }
    }
}

@Composable
internal fun ExtLtxCornerBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xE62B91AF))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    ) {
        Text(
            text = "LTX",
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 列表/排行卡片底部元数据行（对齐原 App：`编号 / 日期 / 字幕 / 高清 / 有资源 / LTX`）。 */
@Composable
internal fun ExtItemMetaBadgesRow(
    item: ExtCatalogItem,
    accent: ExtAccentPalette,
    fontSizeSp: Float,
) {
    val colors = MiuixTheme.colorScheme
    val badges = remember(item.hasSub, item.is4k, item.isHd, item.hasMagnet, item.isLtx, item.badge) {
        buildList<Triple<String, Color, Boolean>> {
            if (item.hasSub) add(Triple("字幕", accent.amber, false))
            if (item.is4k) {
                add(Triple("4K", accent.blue, false))
            } else if (item.isHd) {
                add(Triple("高清", accent.blue, false))
            }
            if (!item.hasSub && !item.is4k && !item.isHd && item.hasMagnet) {
                add(Triple("有资源", accent.green, false))
            }
            if (item.isLtx) {
                add(Triple("LTX", accent.blue, true))
            }
            if (isEmpty() && item.badge.isNotBlank()) {
                val label = when {
                    item.badge.equals("HD", true) -> "高清"
                    item.badge.equals("磁力", true) -> "有资源"
                    else -> item.badge
                }
                add(Triple(label, accent.green, false))
            }
        }
    }
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        var needSep = false
        if (item.code.isNotBlank()) {
            Text(
                text = item.code,
                color = accent.pink,
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            needSep = true
        }
        if (item.date.isNotBlank()) {
            if (needSep) {
                Text("/", color = colors.onSurfaceVariantSummary.copy(alpha = 0.55f), fontSize = (fontSizeSp - 0.5f).sp)
            }
            Text(
                text = item.date,
                color = colors.onSurfaceVariantSummary,
                fontSize = fontSizeSp.sp,
                maxLines = 1,
            )
            needSep = true
        }
        badges.forEach { (label, color, bold) ->
            if (needSep) {
                Text("/", color = colors.onSurfaceVariantSummary.copy(alpha = 0.55f), fontSize = (fontSizeSp - 0.5f).sp)
            }
            Text(
                text = label,
                color = color,
                fontSize = fontSizeSp.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
            needSep = true
        }
    }
}

@Composable
private fun ExtSimpleItemFeed(
    state: LazyListState,
    items: List<ExtCatalogItem>,
    emptyTitle: String,
    emptyHint: String,
    favoriteKeys: Set<String>,
    accent: ExtAccentPalette,
    bottomClearance: Dp,
    showTranslated: Boolean,
    titleCacheRev: Int,
    onOpenDetail: (ExtCatalogItem) -> Unit,
    onToggleFavorite: (ExtCatalogItem) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    if (items.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.xl, vertical = Space.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = emptyTitle,
                color = colors.onSurface,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = emptyHint,
                color = colors.onSurfaceVariantSummary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
        }
        return
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Space.md,
            end = Space.md,
            top = Space.xs,
            bottom = bottomClearance + Space.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { "saved_${it.storageKey}" }) { item ->
            ExtDualPreviewCard(
                item = item,
                isFavorite = item.storageKey in favoriteKeys,
                accent = accent,
                rankNumber = null,
                translatedTitle = remember(item.title, showTranslated, titleCacheRev) {
                    ExtTitleTranslator.displayTitle(item.title, showTranslated)
                },
                onClick = { onOpenDetail(item) },
                onToggleFavorite = { onToggleFavorite(item) },
            )
        }
    }
}

@Composable
internal fun ExtPaginationBar(
    page: Int,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.xs),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarPill("上一页", enabled = page > 1, onClick = onPrev)
        Spacer(Modifier.width(Space.md))
        Text(
            text = "第 $page 页",
            color = colors.onSurfaceVariantSummary,
            fontSize = 12.sp,
        )
        Spacer(Modifier.width(Space.md))
        ToolbarPill("下一页", enabled = hasNext, onClick = onNext)
    }
}

@Composable
private fun ExtSkeletonFeed(
    isRecommend: Boolean,
    accent: ExtAccentPalette,
    bottomClearance: Dp,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Space.md,
            end = Space.md,
            top = 6.dp,
            bottom = bottomClearance + Space.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        if (isRecommend) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .clip(RoundedCornerShape(Radius.sm))
                                .background(accent.surfaceSoft),
                        )
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.70f)
                                    .clip(RoundedCornerShape(Radius.xs))
                                    .background(accent.surfaceSoft),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.85f)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(accent.surfaceSoft),
                            )
                        }
                    }
                }
            }
        }
        items(4) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.cardBg, RoundedCornerShape(Radius.sm)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(topStart = Radius.sm, topEnd = Radius.sm)),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(Modifier.weight(0.33f).fillMaxHeight().background(accent.surfaceSoft))
                    Box(Modifier.weight(0.67f).fillMaxHeight().background(accent.surfaceSoft))
                }
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth(0.8f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(accent.surfaceSoft))
                    Box(Modifier.fillMaxWidth(0.45f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(accent.surfaceSoft))
                    Box(Modifier.fillMaxWidth(0.6f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(accent.surfaceSoft))
                }
            }
        }
    }
}

@Composable
private fun ExtPluginRequiredState(
    onOpenImportPlugin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = Space.xl, vertical = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = MiuixSymbols.movie,
            contentDescription = null,
            tint = colors.onSurfaceVariantSummary.copy(alpha = 0.55f),
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(Space.md))
        Text(
            text = "请先导入数据源插件",
            color = colors.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "导入 JSON 文件或订阅链接，启用站源后即可浏览 AVDB。",
            color = colors.onSurfaceVariantSummary,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(Space.md))
        TextButton(
            text = "去导入数据源插件",
            colors = ButtonDefaults.textButtonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = Space.lg, vertical = 10.dp),
            onClick = onOpenImportPlugin,
        )
    }
}

@Composable
private fun ExtErrorState(
    message: String,
    verifyUrl: String,
    onVerify: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            color = colors.onSurfaceVariantSummary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(Space.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (verifyUrl.isNotBlank()) {
                TextButton(
                    text = "去网页验证",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                    onClick = onVerify,
                )
            }
            TextButton(
                text = "重试",
                colors = ButtonDefaults.textButtonColors(),
                insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                onClick = onRetry,
            )
        }
    }
}

@Composable
internal fun ExtInlineStatusBlock(
    loading: Boolean,
    message: String,
    actionText: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = Space.lg, vertical = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(size = 22.dp, strokeWidth = 2.dp)
        } else {
            Text(
                text = message,
                color = colors.onSurfaceVariantSummary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            TextButton(
                text = actionText,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                onClick = onAction,
            )
        }
    }
}
