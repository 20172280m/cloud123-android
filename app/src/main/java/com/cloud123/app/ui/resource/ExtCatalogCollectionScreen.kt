package com.cloud123.app.ui.resource

import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtCatalogCollection
import com.cloud123.app.data.ExtCatalogCollectionPage
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtLoginRequiredException
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ExtTitleTranslator
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val collectionPageCache = LruCache<String, ExtCatalogCollectionPage>(16)

private val MULTI_WORK_REGEX = Regex("合集|BEST|総集編|厳選|コンプリート|パック|\\bpack\\b|\\bcollection\\b", RegexOption.IGNORE_CASE)

private enum class ExtCollectionFilterTab(val label: String) {
    ALL("影片"),
    SOLO("单体作品"),
    DOWNLOADABLE("可下载"),
    SUB("字幕"),
}

private enum class ExtCollectionSortMode(val label: String) {
    DATE_DESC("发布日期倒序"),
    RATING_DESC("评分最高"),
    DEFAULT("默认顺序"),
}

/**
 * 扩展片库实体列表页（制作商 / 导演 / 系列 / 发行 / 类别 / 标签）：
 * - 顶栏支持爱心关注（本地持久化）与右上角视图形态切换（双联宽卡 ↔ 3 列竖版海报网格，偏好持久化）；
 * - 二级下划线 Tab：影片 | 单体作品 | 可下载 | 字幕；
 * - 标题行展示引号名称 + 轻巧「译 / 原」胶囊 + 排序下拉选择（发布日期倒序 / 评分最高 / 默认顺序）；
 * - 直连站点真实实体链接并自动翻页，缺少链接时自动回退姓名搜索。
 */
@Composable
internal fun ExtCatalogCollectionScreen(
    siteName: String,
    baseUrl: String,
    collection: ExtCatalogCollection,
    bottomClearance: Dp = 0.dp,
    reloadSignal: Int = 0,
    onClose: () -> Unit,
    onOpenDetail: (ExtCatalogItem) -> Unit,
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val accent = rememberExtAccentPalette()
    val sourceRev = ResourceSourcePrefs.revision

    val cacheKey = remember(baseUrl, collection.storageKey) { "$baseUrl|${collection.storageKey}" }
    val cachedFirstPage = remember(cacheKey) { collectionPageCache.get(cacheKey) }

    var pageData by remember(cacheKey) { mutableStateOf(cachedFirstPage) }
    var items by remember(cacheKey) { mutableStateOf(cachedFirstPage?.items.orEmpty()) }
    var page by remember(cacheKey) { mutableIntStateOf(cachedFirstPage?.page ?: 1) }
    var hasNext by remember(cacheKey) { mutableStateOf(cachedFirstPage?.hasNext ?: false) }
    var nextPageUrl by remember(cacheKey) { mutableStateOf(cachedFirstPage?.nextPageUrl.orEmpty()) }
    var loading by remember(cacheKey) { mutableStateOf(cachedFirstPage == null) }
    var loadingMore by remember(cacheKey) { mutableStateOf(false) }
    var errorText by remember(cacheKey) { mutableStateOf("") }
    var loginRequiredUrl by remember(cacheKey) { mutableStateOf("") }
    var verifyUrl by remember(cacheKey) { mutableStateOf("") }
    var localReload by remember { mutableIntStateOf(0) }
    var filterTab by remember(cacheKey) { mutableStateOf(ExtCollectionFilterTab.ALL) }
    var sortMode by remember(cacheKey) { mutableStateOf(ExtCollectionSortMode.DATE_DESC) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    val gridMode = remember(sourceRev) { ResourceSourcePrefs.isExtCatalogGridMode() }
    val favoriteItems = remember(sourceRev) { ExtCatalogStore.loadFavorites() }
    val favoriteKeys = remember(favoriteItems) { favoriteItems.map { it.storageKey }.toSet() }
    val isFollowed = remember(collection.storageKey, sourceRev) {
        ExtCatalogStore.isCollectionFollowed(collection)
    }

    val autoTranslatePref = remember(sourceRev) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
    var showTranslated by remember(autoTranslatePref) { mutableStateOf(autoTranslatePref) }
    var translatingTitles by remember { mutableStateOf(false) }
    var manualTranslateSignal by remember { mutableIntStateOf(0) }
    val titleCacheRev = ExtTitleTranslator.cacheRevision
    val listState = rememberLazyListState()

    BackHandler {
        when {
            sortMenuOpen -> sortMenuOpen = false
            menuOpen -> menuOpen = false
            else -> onClose()
        }
    }

    LaunchedEffect(cacheKey, reloadSignal, localReload) {
        val forceFresh = localReload > 0 || reloadSignal > 0
        if (!forceFresh && cachedFirstPage != null && pageData != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorText = ""
        loginRequiredUrl = ""
        verifyUrl = ""
        try {
            val fetched = ExtCatalogService.fetchCollectionPage(
                collection = collection,
                baseUrl = baseUrl,
                siteName = siteName,
                page = 1,
            )
            pageData = fetched
            items = fetched.items
            page = fetched.page
            hasNext = fetched.hasNext
            nextPageUrl = fetched.nextPageUrl
            collectionPageCache.put(cacheKey, fetched)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            errorText = verify.message ?: "该站点需要完成人工验证"
        } catch (login: ExtLoginRequiredException) {
            items = emptyList()
            loginRequiredUrl = login.loginUrl.ifBlank { baseUrl }
            errorText = "请先登录"
        } catch (err: Exception) {
            errorText = err.message ?: "加载列表失败"
        } finally {
            loading = false
        }
    }

    var loadMoreTrigger by remember(cacheKey) { mutableIntStateOf(0) }
    LaunchedEffect(loadMoreTrigger) {
        if (loadMoreTrigger == 0 || loading || loadingMore || !hasNext) return@LaunchedEffect
        loadingMore = true
        try {
            val nextPage = page + 1
            val fetched = ExtCatalogService.fetchCollectionPage(
                collection = collection,
                baseUrl = baseUrl,
                siteName = siteName,
                page = nextPage,
                pageUrlOverride = nextPageUrl,
            )
            val existing = items.map { it.storageKey }.toHashSet()
            val merged = items + fetched.items.filter { existing.add(it.storageKey) }
            items = merged
            page = fetched.page
            hasNext = fetched.hasNext && fetched.items.isNotEmpty()
            nextPageUrl = fetched.nextPageUrl
            val updatedHead = (pageData ?: fetched).copy(
                page = page,
                hasNext = hasNext,
                nextPageUrl = nextPageUrl,
                items = merged,
            )
            pageData = updatedHead
            collectionPageCache.put(cacheKey, updatedHead)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            onShowToast(verify.message ?: "请先完成网页验证")
        } catch (err: Exception) {
            onShowToast(err.message ?: "加载更多失败")
        } finally {
            loadingMore = false
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMore, hasNext, loading, loadingMore) {
        if (shouldLoadMore && hasNext && !loading && !loadingMore) {
            loadMoreTrigger += 1
        }
    }

    LaunchedEffect(showTranslated, items, manualTranslateSignal) {
        if (!showTranslated || items.isEmpty()) return@LaunchedEffect
        val isManual = manualTranslateSignal > 0
        val entries = items.distinctBy { it.title }.map { it.title to it.code }
        val needCount = entries.count { (t, c) ->
            ExtTitleTranslator.getCached(t) == null && ExtTitleTranslator.needsTranslation(t, c)
        }
        if (needCount == 0) return@LaunchedEffect
        translatingTitles = true
        try {
            val done = ExtTitleTranslator.translateItems(entries)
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

    val shownItems = remember(items, filterTab, sortMode) {
        val filtered = when (filterTab) {
            ExtCollectionFilterTab.ALL -> items
            ExtCollectionFilterTab.SOLO -> items.filterNot { MULTI_WORK_REGEX.containsMatchIn(it.title) }
            ExtCollectionFilterTab.DOWNLOADABLE -> items.filter {
                it.hasMagnet ||
                    it.hasSub ||
                    it.isHd ||
                    it.is4k ||
                    it.isLtx ||
                    it.badge.contains("资源") ||
                    it.badge.contains("HD", true) ||
                    it.badge.contains("4K", true) ||
                    it.badge.contains("磁")
            }
            ExtCollectionFilterTab.SUB -> items.filter { it.hasSub || it.badge.contains("字") }
        }
        when (sortMode) {
            ExtCollectionSortMode.DATE_DESC -> filtered.sortedByDescending { it.date }
            ExtCollectionSortMode.RATING_DESC -> filtered.sortedByDescending { it.rating }
            ExtCollectionSortMode.DEFAULT -> filtered
        }
    }

    val displayUrl = remember(collection, baseUrl, pageData?.pageUrl) {
        pageData?.pageUrl?.takeIf { it.isNotBlank() }
            ?: ExtCatalogService.buildCollectionUrl(collection, baseUrl, page = 1)
    }
    val menuBg = if (isDark) Color(0xFF23232A) else Color.White

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部栏：返回 + 实体类型标题 + 关注 + 视图切换 + 更多
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.back,
                        contentDescription = "返回",
                        tint = colors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = collection.kindLabel.ifBlank { "分类" },
                    color = colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable {
                            val followed = ExtCatalogStore.toggleFollowCollection(collection)
                            onShowToast(if (followed) "已关注" else "已取消关注")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFollowed) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                        contentDescription = if (isFollowed) "取消关注" else "关注",
                        tint = if (isFollowed) accent.pink else colors.onSurface,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { ResourceSourcePrefs.saveExtCatalogGridMode(!gridMode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (gridMode) MiuixSymbols.listView else MiuixSymbols.gridView,
                        contentDescription = if (gridMode) "切换为列表视图" else "切换为三列海报网格",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.more,
                        contentDescription = "更多",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 二级下划线 Tab：影片 | 单体作品 | 可下载 | 字幕
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExtCollectionFilterTab.entries.forEach { t ->
                    val selected = filterTab == t
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable { filterTab = t }
                            .padding(top = 4.dp, bottom = 2.dp),
                    ) {
                        Text(
                            text = t.label,
                            color = if (selected) accent.pink else colors.onSurfaceVariantSummary,
                            fontSize = 14.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(if (selected) accent.pink else Color.Transparent),
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.md,
                    end = Space.md,
                    top = 8.dp,
                    bottom = bottomClearance + Space.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 引号实体名 + 译/原 + 排序切换行
                item(key = "collection_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "\"${collection.name}\"",
                            color = colors.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (items.isNotEmpty()) {
                            Box(
                                modifier = Modifier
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
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (translatingTitles) {
                                    CircularProgressIndicator(size = 11.dp, strokeWidth = 1.6.dp)
                                } else {
                                    Text(
                                        text = if (showTranslated) "原" else "译",
                                        color = if (showTranslated) accent.pink else colors.onSurfaceVariantSummary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (showTranslated) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.xs))
                                    .clickable { sortMenuOpen = true }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = sortMode.label,
                                    color = colors.onSurface,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Icon(
                                    imageVector = MiuixSymbols.chevronDown,
                                    contentDescription = "选择排序方式",
                                    tint = colors.onSurfaceVariantSummary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            AnchoredActionMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                                title = "排序方式",
                                width = 212.dp,
                            ) {
                                ExtCollectionSortMode.entries.forEach { mode ->
                                    AnchoredActionMenuItem(
                                        text = mode.label,
                                        icon = MiuixSymbols.sort1,
                                        selected = sortMode == mode,
                                        onClick = {
                                            sortMode = mode
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                when {
                    loading -> item(key = "loading") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xxl),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "正在加载作品列表…",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    errorText.isNotBlank() && items.isEmpty() -> item(key = "error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (loginRequiredUrl.isNotBlank()) "请先登录" else errorText,
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (loginRequiredUrl.isNotBlank() || verifyUrl.isNotBlank()) {
                                    TextButton(
                                        text = if (loginRequiredUrl.isNotBlank()) "网页登录" else "去网页验证",
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                                        onClick = { onVerifySite(loginRequiredUrl.ifBlank { verifyUrl }) },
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
                    }
                    shownItems.isEmpty() -> item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xxl),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (filterTab == ExtCollectionFilterTab.ALL) "暂无可显示的作品" else "当前筛选下暂无匹配条目",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    gridMode -> {
                        val rows = shownItems.chunked(3)
                        items(rows.size, key = { idx -> "grid3_${idx}_${rows[idx].firstOrNull()?.storageKey}" }) { idx ->
                            val rowItems = rows[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                rowItems.forEach { work ->
                                    ExtPosterCard(
                                        item = work,
                                        accent = accent,
                                        modifier = Modifier.weight(1f),
                                        translatedTitle = remember(work.title, showTranslated, titleCacheRev) {
                                            ExtTitleTranslator.displayTitle(work.title, showTranslated)
                                        },
                                        onClick = { onOpenDetail(work) },
                                    )
                                }
                                repeat((3 - rowItems.size).coerceAtLeast(0)) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    else -> {
                        items(shownItems, key = { "col_work_${it.storageKey}" }) { work ->
                            ExtDualPreviewCard(
                                item = work,
                                isFavorite = work.storageKey in favoriteKeys,
                                accent = accent,
                                rankNumber = null,
                                translatedTitle = remember(work.title, showTranslated, titleCacheRev) {
                                    ExtTitleTranslator.displayTitle(work.title, showTranslated)
                                },
                                onClick = { onOpenDetail(work) },
                                onToggleFavorite = {
                                    val saved = ExtCatalogStore.toggleFavorite(work)
                                    onShowToast(if (saved) "已加入关注" else "已取消关注")
                                },
                            )
                        }
                    }
                }

                if (!loading && items.isNotEmpty()) {
                    item(key = "collection_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.sm),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                loadingMore -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CircularProgressIndicator(size = 15.dp, strokeWidth = 2.dp)
                                    Text("加载更多…", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                                }
                                hasNext -> ToolbarPill("加载更多", enabled = true) {
                                    loadMoreTrigger += 1
                                }
                                else -> Text(
                                    text = "已加载全部",
                                    color = colors.onSurfaceVariantSummary.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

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
                    .background(menuBg)
                    .border(0.6.dp, colors.onSurface.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
            ) {
                CollectionMenuRow("刷新列表", colors.onSurface) {
                    menuOpen = false
                    localReload += 1
                }
                CollectionMenuRow("网页打开", colors.onSurface) {
                    menuOpen = false
                    onVerifySite(displayUrl)
                }
                CollectionMenuRow("复制页面链接", colors.onSurface) {
                    menuOpen = false
                    clipboard.setText(AnnotatedString(displayUrl))
                    onShowToast("已复制")
                }
            }
        }
    }
}

@Composable
private fun CollectionMenuRow(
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
