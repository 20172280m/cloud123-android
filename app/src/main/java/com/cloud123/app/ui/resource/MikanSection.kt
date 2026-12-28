package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.EmbyLookupResult
import com.cloud123.app.data.EmbyQuery
import com.cloud123.app.data.MikanApi
import com.cloud123.app.data.MikanBangumi
import com.cloud123.app.data.MikanBangumiDetail
import com.cloud123.app.data.MikanDayGroup
import com.cloud123.app.data.MikanEpisode
import com.cloud123.app.data.MikanSearchResult
import com.cloud123.app.data.MikanSeason
import com.cloud123.app.data.MikanTagKind
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.parseMikanReleaseTags
import com.cloud123.app.data.toResourceSearchItem
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 蜜柑板块进程内轻量缓存：切换板块或底栏页面返回时直接复用海报墙与搜索结果，手动刷新或换域名才重载。 */
private object MikanTabCache {
    var baseUrl: String = ""
    var seasons: List<MikanSeason> = emptyList()
    var selectedSeason: MikanSeason? = null
    var dayGroups: List<MikanDayGroup> = emptyList()
    var selectedDay: Int = -1
    var query: String = ""
    var inSearchMode: Boolean = false
    var searchResult: MikanSearchResult? = null
}

/**
 * 蜜柑计划（Mikan Project）独立板块：
 * - 默认加载当季番剧封面海报墙（支持季度切换 + 星期筛选）；
 * - 支持关键词搜索（同时展示相关番剧封面与磁力列表）；
 * - 点击任意番剧打开详情页，支持字幕组筛选与一键保存磁力到 123 / 光鸭云盘。
 */
@Composable
internal fun MikanSection(
    baseUrl: String,
    bottomClearance: Dp,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenDetail: (MikanBangumi) -> Unit,
    headerContent: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val cacheHit = remember(baseUrl) {
        MikanTabCache.baseUrl.equals(baseUrl, ignoreCase = true) && MikanTabCache.dayGroups.isNotEmpty()
    }

    var loadingHome by remember(baseUrl) { mutableStateOf(false) }
    var homeError by remember(baseUrl) { mutableStateOf("") }
    var seasons by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.seasons else emptyList()) }
    var selectedSeason by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.selectedSeason else null) }
    var dayGroups by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.dayGroups else emptyList()) }
    var selectedDay by remember(baseUrl) { mutableIntStateOf(if (cacheHit) MikanTabCache.selectedDay else -1) }
    var seasonMenuOpen by remember { mutableStateOf(false) }
    var homeRequestId by remember { mutableIntStateOf(0) }
    var homeJob by remember { mutableStateOf<Job?>(null) }

    var query by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.query else "") }
    var inSearchMode by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.inSearchMode else false) }
    var searching by remember { mutableStateOf(false) }
    var searchResult by remember(baseUrl) { mutableStateOf(if (cacheHit) MikanTabCache.searchResult else null) }
    var searchError by remember { mutableStateOf("") }
    var searchRequestId by remember { mutableIntStateOf(0) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(baseUrl, seasons, selectedSeason, dayGroups, selectedDay, query, inSearchMode, searchResult) {
        if (dayGroups.isNotEmpty() || searchResult != null) {
            MikanTabCache.baseUrl = baseUrl
            MikanTabCache.seasons = seasons
            MikanTabCache.selectedSeason = selectedSeason
            MikanTabCache.dayGroups = dayGroups
            MikanTabCache.selectedDay = selectedDay
            MikanTabCache.query = query
            MikanTabCache.inSearchMode = inSearchMode
            MikanTabCache.searchResult = searchResult
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            homeJob?.cancel()
            searchJob?.cancel()
        }
    }

    fun loadHome() {
        homeJob?.cancel()
        val reqId = ++homeRequestId
        loadingHome = true
        homeError = ""
        homeJob = scope.launch {
            try {
                val data = MikanApi.fetchHome(baseUrl)
                if (reqId != homeRequestId) return@launch
                seasons = data.seasons
                selectedSeason = data.currentSeason ?: data.seasons.firstOrNull()
                dayGroups = data.dayGroups
                selectedDay = -1
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                if (reqId != homeRequestId) return@launch
                homeError = err.message ?: "加载蜜柑番剧失败"
            } finally {
                if (reqId == homeRequestId) loadingHome = false
            }
        }
    }

    fun loadSeason(season: MikanSeason) {
        homeJob?.cancel()
        val reqId = ++homeRequestId
        selectedSeason = season
        loadingHome = true
        homeError = ""
        homeJob = scope.launch {
            try {
                val groups = MikanApi.fetchSeason(baseUrl, season.year, season.season)
                if (reqId != homeRequestId) return@launch
                dayGroups = groups
                selectedDay = -1
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                if (reqId != homeRequestId) return@launch
                homeError = err.message ?: "切换季度失败"
            } finally {
                if (reqId == homeRequestId) loadingHome = false
            }
        }
    }

    fun runSearch() {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            inSearchMode = false
            searchResult = null
            searchError = ""
            return
        }
        searchJob?.cancel()
        val reqId = ++searchRequestId
        inSearchMode = true
        searching = true
        searchError = ""
        searchJob = scope.launch {
            try {
                val res = MikanApi.search(baseUrl, trimmed)
                if (reqId != searchRequestId) return@launch
                searchResult = res
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                if (reqId != searchRequestId) return@launch
                searchResult = null
                searchError = err.message ?: "搜索失败"
            } finally {
                if (reqId == searchRequestId) searching = false
            }
        }
    }

    LaunchedEffect(baseUrl) {
        if (!cacheHit) loadHome()
    }

    MikanBrowseContent(
        bottomClearance = bottomClearance,
        headerContent = headerContent,
        query = query,
        inSearchMode = inSearchMode,
        searching = searching,
        searchResult = searchResult,
        searchError = searchError,
        loadingHome = loadingHome,
        homeError = homeError,
        seasons = seasons,
        selectedSeason = selectedSeason,
        seasonMenuOpen = seasonMenuOpen,
        dayGroups = dayGroups,
        selectedDay = selectedDay,
        onQueryChange = { query = it },
        onSearch = { runSearch() },
        onExitSearch = {
            searchJob?.cancel()
            query = ""
            inSearchMode = false
            searchResult = null
            searchError = ""
        },
        onToggleSeasonMenu = { seasonMenuOpen = it },
        onSelectSeason = {
            seasonMenuOpen = false
            loadSeason(it)
        },
        onSelectDay = { selectedDay = it },
        onRefreshHome = {
            val cur = selectedSeason
            if (cur != null && seasons.isNotEmpty()) loadSeason(cur) else loadHome()
        },
        onOpenBrowser = {
            val target = if (inSearchMode && searchResult?.pageUrl?.isNotBlank() == true) {
                searchResult!!.pageUrl
            } else {
                baseUrl
            }
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
                .onFailure { onShowToast("未找到可用浏览器") }
        },
        onOpenDetail = onOpenDetail,
        onPickEpisode = { ep -> onPickItem(ep.toResourceSearchItem()) },
        onCopyMagnet = { ep ->
            clipboard.setText(AnnotatedString(ep.magnet))
            onShowToast("已复制磁力链接")
        },
    )
}

@Composable
internal fun MikanBrowseContent(
    bottomClearance: Dp,
    headerContent: @Composable () -> Unit = {},
    query: String,
    inSearchMode: Boolean,
    searching: Boolean,
    searchResult: MikanSearchResult?,
    searchError: String,
    loadingHome: Boolean,
    homeError: String,
    seasons: List<MikanSeason>,
    selectedSeason: MikanSeason?,
    seasonMenuOpen: Boolean,
    dayGroups: List<MikanDayGroup>,
    selectedDay: Int,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onExitSearch: () -> Unit,
    onToggleSeasonMenu: (Boolean) -> Unit,
    onSelectSeason: (MikanSeason) -> Unit,
    onSelectDay: (Int) -> Unit,
    onRefreshHome: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenDetail: (MikanBangumi) -> Unit,
    onPickEpisode: (MikanEpisode) -> Unit,
    onCopyMagnet: (MikanEpisode) -> Unit,
) {
    val displayedGroups = remember(dayGroups, selectedDay) {
        if (selectedDay == -1) dayGroups else dayGroups.filter { it.dayOfWeek == selectedDay }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Space.xxs, bottom = bottomClearance + Space.xxl),
    ) {
        item(key = "header") {
            headerContent()
        }

        item(key = "search_bar") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        TextField(
                            value = query,
                            onValueChange = onQueryChange,
                            label = "搜索番剧或字幕组资源",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                            modifier = Modifier.weight(1f),
                        )
                        if (inSearchMode) {
                            TextButton(
                                text = "返回",
                                colors = ButtonDefaults.textButtonColors(),
                                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                onClick = onExitSearch,
                            )
                        }
                        TextButton(
                            text = if (searching) "搜…" else "搜索",
                            enabled = !searching,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            onClick = onSearch,
                        )
                    }

                    if (!inSearchMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                        .clickable(enabled = seasons.isNotEmpty()) { onToggleSeasonMenu(true) }
                                        .padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = selectedSeason?.label ?: "当季新番",
                                        color = MiuixTheme.colorScheme.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                    Text("▾", color = MiuixTheme.colorScheme.primary, fontSize = 10.sp)
                                }
                                AnchoredActionMenu(
                                    expanded = seasonMenuOpen,
                                    onDismissRequest = { onToggleSeasonMenu(false) },
                                    title = "选择季度",
                                ) {
                                    seasons.take(20).forEach { s ->
                                        AnchoredActionMenuItem(
                                            text = "${s.year} 年 ${s.season}季番组",
                                            icon = MiuixSymbols.movie,
                                            selected = s == selectedSeason,
                                            onClick = { onSelectSeason(s) },
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip("全部", selectedDay == -1) { onSelectDay(-1) }
                                dayGroups.forEach { g ->
                                    FilterChip(g.label, selectedDay == g.dayOfWeek) { onSelectDay(g.dayOfWeek) }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "蜜柑搜索 · 含相关番剧封面与磁力列表",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "浏览器",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .clickable(onClick = onOpenBrowser)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        item(key = "top_spacer") { Spacer(Modifier.height(Space.sm)) }

        if (inSearchMode) {
            when {
                searching -> item(key = "searching") {
                    LoadingCard("正在搜索蜜柑计划…")
                }
                searchError.isNotBlank() -> item(key = "search_error") {
                    ErrorCard(searchError, onRetry = onSearch, onOpenBrowser = onOpenBrowser)
                }
                searchResult != null -> {
                    if (searchResult.warning.isNotBlank()) {
                        item(key = "search_warning") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md, vertical = 4.dp)
                                    .clip(RoundedCornerShape(Radius.md))
                                    .background(Color(0x18F59E0B))
                                    .padding(horizontal = Space.sm, vertical = Space.xs),
                            ) {
                                Text(searchResult.warning, color = Color(0xFFB45309), fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(Space.xs))
                        }
                    }
                    if (searchResult.bangumis.isNotEmpty()) {
                        item(key = "search_bg_title") {
                            SectionCaption("相关番剧（${searchResult.bangumis.size}）")
                        }
                        item(key = "search_bg_row") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = Space.md),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(searchResult.bangumis, key = { it.id }) { bg ->
                                    BangumiPosterCard(
                                        bangumi = bg,
                                        modifier = Modifier.width(106.dp),
                                        onClick = { onOpenDetail(bg) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(Space.sm))
                        }
                    }
                    if (searchResult.episodes.isNotEmpty()) {
                        item(key = "search_ep_title") {
                            SectionCaption("磁力资源（${searchResult.episodes.size}）")
                        }
                        itemsIndexed(
                            items = searchResult.episodes,
                            key = { idx, ep -> "mikan_s_${ep.id}_$idx" },
                        ) { idx, ep ->
                            GroupedEpisodeRow(
                                episode = ep,
                                isFirst = idx == 0,
                                isLast = idx == searchResult.episodes.lastIndex,
                                onClick = { onPickEpisode(ep) },
                                onCopy = { onCopyMagnet(ep) },
                            )
                        }
                    } else if (searchResult.bangumis.isEmpty()) {
                        item(key = "search_empty") {
                            EmptyCard("未找到相关番剧或磁力资源", "可尝试更简短的关键字，或在右上角切换备用域名")
                        }
                    }
                }
            }
        } else {
            when {
                loadingHome -> item(key = "home_loading") {
                    LoadingCard("正在加载蜜柑番剧封面…")
                }
                homeError.isNotBlank() -> item(key = "home_error") {
                    ErrorCard(homeError, onRetry = onRefreshHome, onOpenBrowser = onOpenBrowser)
                }
                displayedGroups.isEmpty() -> item(key = "home_empty") {
                    EmptyCard("暂无番剧数据", "可下拉或点击「站源设置」切换蜜柑备用域名 mikanime.tv")
                }
                else -> {
                    displayedGroups.forEach { group ->
                        item(key = "day_${group.dayOfWeek}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = group.label,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${group.items.size} 部",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        val rows = group.items.chunked(3)
                        itemsIndexed(
                            items = rows,
                            key = { rowIdx, row -> "row_${group.dayOfWeek}_${rowIdx}_${row.first().id}" },
                        ) { _, row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                row.forEach { bg ->
                                    BangumiPosterCard(
                                        bangumi = bg,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenDetail(bg) },
                                    )
                                }
                                repeat(3 - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        item(key = "day_space_${group.dayOfWeek}") {
                            Spacer(Modifier.height(Space.xs))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MikanDetailScreen(
    baseUrl: String,
    bangumi: MikanBangumi,
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var loading by remember(bangumi.id) { mutableStateOf(true) }
    var error by remember(bangumi.id) { mutableStateOf("") }
    var detail by remember(bangumi.id) { mutableStateOf<MikanBangumiDetail?>(null) }
    var selectedSubgroupId by remember(bangumi.id) { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }
    var embyRefreshSeq by remember(bangumi.id) { mutableIntStateOf(0) }
    var embyResult by remember(bangumi.id) {
        mutableStateOf<EmbyLookupResult>(
            if (EmbyCredentialStore.isConfigured()) EmbyLookupResult.Loading else EmbyLookupResult.NotConfigured,
        )
    }
    val embyCredRevision = EmbyCredentialStore.revision

    LaunchedEffect(bangumi.id, loading, detail?.title, embyRefreshSeq, embyCredRevision) {
        if (!EmbyCredentialStore.isConfigured()) {
            embyResult = EmbyLookupResult.NotConfigured
            return@LaunchedEffect
        }
        if (loading) {
            embyResult = EmbyLookupResult.Loading
            return@LaunchedEffect
        }
        embyResult = EmbyLookupResult.Loading
        val resolvedTitle = detail?.title?.ifBlank { bangumi.title } ?: bangumi.title
        embyResult = EmbyLibraryManager.lookupDetail(
            query = EmbyQuery(
                title = resolvedTitle,
                mediaType = "tv",
            ),
            forceRefresh = embyRefreshSeq > 0,
        )
    }

    LaunchedEffect(baseUrl, bangumi.id, reloadKey) {
        loading = true
        error = ""
        try {
            detail = MikanApi.fetchDetail(baseUrl, bangumi.id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            error = err.message ?: "加载番剧详情失败"
        } finally {
            loading = false
        }
    }

    val filteredEpisodes = remember(detail, selectedSubgroupId) {
        val all = detail?.episodes.orEmpty()
        if (selectedSubgroupId.isEmpty()) all else all.filter { it.subgroupId == selectedSubgroupId }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        PageScaffold(
            title = "番剧详情",
            onBack = onClose,
            compact = true,
            actions = {
                PageIconButton(
                    onClick = {
                        val url = detail?.detailUrl?.ifBlank { bangumi.detailUrl } ?: "${baseUrl.trimEnd('/')}/Home/Bangumi/${bangumi.id}"
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure { onShowToast("未找到可用浏览器") }
                    },
                ) {
                    Icon(MiuixSymbols.link, "在浏览器打开")
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = Space.xs, bottom = bottomClearance + Space.xxl),
            ) {
                item(key = "hero") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(Space.md),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .aspectRatio(0.72f)
                                        .clip(RoundedCornerShape(Radius.md))
                                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                                ) {
                                    val cover = detail?.coverUrl?.ifBlank { bangumi.coverUrl } ?: bangumi.coverUrl
                                    if (cover.isNotBlank()) {
                                        val placeholderKey = bangumi.coverUrl.ifBlank { cover }
                                        val coverModel = remember(cover, baseUrl, placeholderKey) {
                                            ImageRequest.Builder(context)
                                                .data(cover)
                                                .setHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                                                .setHeader("Referer", "${baseUrl.trimEnd('/')}/")
                                                .memoryCacheKey(cover)
                                                .placeholderMemoryCacheKey(placeholderKey.ifBlank { null })
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = coverModel,
                                            contentDescription = bangumi.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = detail?.title?.ifBlank { bangumi.title } ?: bangumi.title,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 22.sp,
                                    )
                                    if (bangumi.updateText.isNotBlank()) {
                                        Text(
                                            text = bangumi.updateText,
                                            color = MiuixTheme.colorScheme.primary,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    detail?.infoLines?.take(4)?.forEach { line ->
                                        Text(
                                            text = line,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            val desc = detail?.description.orEmpty()
                            if (desc.isNotBlank()) {
                                Text(
                                    text = desc,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Space.sm))
                }

                if (embyResult !is EmbyLookupResult.NotConfigured) {
                    item(key = "emby_status") {
                        EmbyLibraryStatusSection(
                            result = embyResult,
                            onRefresh = { embyRefreshSeq += 1 },
                            modifier = Modifier.padding(horizontal = Space.md),
                        )
                        Spacer(Modifier.height(Space.sm))
                    }
                }

                when {
                    loading -> item(key = "detail_loading") { LoadingCard("正在加载字幕组与剧集磁力…") }
                    error.isNotBlank() -> item(key = "detail_error") {
                        ErrorCard(
                            error = error,
                            onRetry = { reloadKey += 1 },
                            onOpenBrowser = {
                                val url = bangumi.detailUrl.ifBlank { "${baseUrl.trimEnd('/')}/Home/Bangumi/${bangumi.id}" }
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    .onFailure { onShowToast("未找到可用浏览器") }
                            },
                        )
                    }
                    else -> {
                        val subgroups = detail?.subgroups.orEmpty()
                        if (subgroups.isNotEmpty()) {
                            item(key = "subgroups") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = Space.md, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip("全部 (${detail?.episodes?.size ?: 0})", selectedSubgroupId.isEmpty()) {
                                        selectedSubgroupId = ""
                                    }
                                    subgroups.forEach { sg ->
                                        FilterChip(sg.name, selectedSubgroupId == sg.id) {
                                            selectedSubgroupId = sg.id
                                        }
                                    }
                                }
                                Spacer(Modifier.height(Space.xs))
                            }
                        }
                        if (filteredEpisodes.isEmpty()) {
                            item(key = "detail_empty") {
                                EmptyCard("暂无可下载磁力条目", "可切换其他字幕组或在浏览器查看")
                            }
                        } else {
                            item(key = "detail_ep_caption") {
                                SectionCaption("剧集磁力（${filteredEpisodes.size} 条 · 点击选择保存云盘与目录）")
                            }
                            itemsIndexed(
                                items = filteredEpisodes,
                                key = { idx, ep -> "mikan_d_${ep.id}_$idx" },
                            ) { idx, ep ->
                                GroupedEpisodeRow(
                                    episode = ep,
                                    isFirst = idx == 0,
                                    isLast = idx == filteredEpisodes.lastIndex,
                                    onClick = { onPickItem(ep.toResourceSearchItem()) },
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(ep.magnet))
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
}

@Composable
internal fun BangumiPosterCard(
    bangumi: MikanBangumi,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(Radius.md))
                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        ) {
            if (bangumi.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = remember(bangumi.coverUrl) {
                        val origin = runCatching {
                            val u = Uri.parse(bangumi.coverUrl)
                            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}/" else "https://mikanime.tv/"
                        }.getOrDefault("https://mikanime.tv/")
                        ImageRequest.Builder(context)
                            .data(bangumi.coverUrl)
                            .setHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                            .setHeader("Referer", origin)
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = bangumi.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    MiuixSymbols.movie,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f),
                    modifier = Modifier.size(28.dp).align(Alignment.Center),
                )
            }
            if (bangumi.updateText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.72f),
                            ),
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = bangumi.updateText.replace(Regex("^\\d{4}/"), ""),
                        color = Color.White,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            text = bangumi.title,
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupedEpisodeRow(
    episode: MikanEpisode,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
    val releaseTags = remember(episode.title) { parseMikanReleaseTags(episode.title) }
    val shape = RoundedCornerShape(
        topStart = if (isFirst) Radius.lg else 0.dp,
        topEnd = if (isFirst) Radius.lg else 0.dp,
        bottomStart = if (isLast) Radius.lg else 0.dp,
        bottomEnd = if (isLast) Radius.lg else 0.dp,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md)
            .clip(shape)
            .background(MiuixTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = Space.md, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = episode.title,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
            if (releaseTags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    releaseTags.forEach { tag ->
                        val isRes = tag.kind == MikanTagKind.RESOLUTION
                        val fg = if (isRes) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.primary.copy(alpha = 0.86f)
                        }
                        val bg = if (isRes) {
                            MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MiuixTheme.colorScheme.primary.copy(alpha = 0.08f)
                        }
                        MetaPill(tag.label, fg, bg)
                    }
                }
            }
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
                    if (episode.subgroupName.isNotBlank()) {
                        MetaPill(
                            episode.subgroupName,
                            MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        )
                    }
                    if (episode.sizeText.isNotBlank()) {
                        Text(
                            text = episode.sizeText,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                        )
                    }
                    if (episode.dateText.isNotBlank()) {
                        Text(
                            text = episode.dateText,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .clickable(onClick = onCopy),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MiuixSymbols.copy,
                        "复制磁力",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        if (!isLast) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md)
                    .height(Control.hairline)
                    .background(MiuixTheme.colorScheme.dividerLine),
            )
        }
    }
}

@Composable
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun SectionCaption(text: String) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = Space.md, vertical = 4.dp),
    )
}

@Composable
private fun LoadingCard(text: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
            Spacer(Modifier.width(Space.xs))
            Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.body)
        }
    }
}

@Composable
private fun EmptyCard(title: String, hint: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp, horizontal = Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Icon(
                MiuixSymbols.movie,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f),
                modifier = Modifier.size(40.dp),
            )
            Text(title, color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(hint, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ErrorCard(error: String, onRetry: () -> Unit, onOpenBrowser: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(error, color = MiuixTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton("重试", onClick = onRetry, colors = ButtonDefaults.textButtonColorsPrimary())
                TextButton("浏览器打开", onClick = onOpenBrowser, colors = ButtonDefaults.textButtonColors())
            }
        }
    }
}
