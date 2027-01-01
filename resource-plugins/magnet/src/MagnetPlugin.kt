package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.BatchSiteStatus
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.data.ResourceLinkTools
import com.cloud123.app.data.ResourceSizeFilter
import com.cloud123.app.data.ResourceSortMode
import com.cloud123.app.data.ResourceTimeFilter
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val ALL_SOURCES_ID = "__all__"
internal object MagnetSession {
    var query: String = ""
    var batchMode: Boolean = false
    var batchKeywordsText: String = ""
    var page: Int = 1
    var hasNext: Boolean = false
    var searchedOnce: Boolean = false
    var pageUrl: String = ""
    var items: List<ResourceSearchItem> = emptyList()
    var batchStatuses: List<BatchSiteStatus> = emptyList()
    var sortMode: ResourceSortMode = ResourceSortMode.DEFAULT
    var timeFilter: ResourceTimeFilter = ResourceTimeFilter.ALL
    var sizeFilter: ResourceSizeFilter = ResourceSizeFilter.ALL
    var warningText: String = ""
    var errorText: String = ""

    fun clear() {
        query = ""
        batchMode = false
        batchKeywordsText = ""
        page = 1
        hasNext = false
        searchedOnce = false
        pageUrl = ""
        items = emptyList()
        batchStatuses = emptyList()
        sortMode = ResourceSortMode.DEFAULT
        timeFilter = ResourceTimeFilter.ALL
        sizeFilter = ResourceSizeFilter.ALL
        warningText = ""
        errorText = ""
    }
}
class MagnetResourcePlugin : ResourcePlugin, ResourceFeed {
    override suspend fun find(query: String): List<ShelfItem> {
        val enabled = ResourceSourcePrefs.loadAll().filter { it.enabled }
        check(enabled.isNotEmpty()) { "请先启用搜索站点" }
        val result = ResourceSearchService.batchSearch(enabled, listOf(query))
        return result.items.take(30).map { ShelfItem("magnet", it.id, it.title, status = it.sizeText, link = it) }
    }

    @Composable override fun Settings(close: () -> Unit) = MagnetOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) = MagnetBrowser(host)
}

@Composable
private fun MagnetBrowser(host: ResourcePluginHost) {
    val bottomClearance = host.bottom
    val onOpenTransfer = host.transfer
    val onMagnetPlayback = host.play
    val switcherBar: @Composable () -> Unit = {}
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val sourceRevision = ResourceSourcePrefs.revision
    val sources = remember(sourceRevision) { ResourceSourcePrefs.loadAll().filter { it.enabled } }
    if (sources.isEmpty()) {
        PluginNote("所有搜索站点均已停用，请在插件设置中启用站点。")
        return
    }
    var selectedSourceId by remember(sourceRevision) {
        val saved = ResourceSourcePrefs.loadSelectedId()
        mutableStateOf(
            when {
                saved == ALL_SOURCES_ID -> ALL_SOURCES_ID
                sources.any { it.id == saved } -> saved
                else -> sources.first().id
            },
        )
    }
    val isAllSourcesSelected = selectedSourceId == ALL_SOURCES_ID
    val activeSource = remember(sources, selectedSourceId) {
        sources.firstOrNull { it.id == selectedSourceId } ?: sources.first()
    }

    var query by remember { mutableStateOf(MagnetSession.query) }
    var batchMode by remember { mutableStateOf(MagnetSession.batchMode) }
    var batchKeywordsText by remember { mutableStateOf(MagnetSession.batchKeywordsText) }
    var batchSelectedSourceIds by remember(sourceRevision) {
        mutableStateOf(sources.map { it.id }.toSet())
    }
    var menuOpen by remember { mutableStateOf(false) }
    var verifyTarget by remember { mutableStateOf<Pair<ResourceSource, String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchRequestId by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(MagnetSession.page) }
    var hasNext by remember { mutableStateOf(MagnetSession.hasNext) }
    var searchedOnce by remember { mutableStateOf(MagnetSession.searchedOnce) }
    var pageUrl by remember { mutableStateOf(MagnetSession.pageUrl) }
    var items by remember { mutableStateOf(MagnetSession.items) }
    var sortMode by remember { mutableStateOf(MagnetSession.sortMode) }
    var timeFilter by remember { mutableStateOf(MagnetSession.timeFilter) }
    var sizeFilter by remember { mutableStateOf(MagnetSession.sizeFilter) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var timeMenuOpen by remember { mutableStateOf(false) }
    var sizeMenuOpen by remember { mutableStateOf(false) }
    val displayedItems = remember(items, sortMode, sizeFilter, timeFilter) {
        ResourceSearchService.applyFiltersAndSort(items, sortMode, sizeFilter, timeFilter)
    }
    var batchStatuses by remember { mutableStateOf(MagnetSession.batchStatuses) }
    var needsVerifySource by remember { mutableStateOf<ResourceSource?>(null) }
    var needsVerifyUrl by remember { mutableStateOf("") }
    var warningText by remember { mutableStateOf(MagnetSession.warningText) }
    var errorText by remember { mutableStateOf(MagnetSession.errorText) }

    SideEffect {
        MagnetSession.query = query
        MagnetSession.batchMode = batchMode
        MagnetSession.batchKeywordsText = batchKeywordsText
        MagnetSession.page = page
        MagnetSession.hasNext = hasNext
        MagnetSession.searchedOnce = searchedOnce
        MagnetSession.pageUrl = pageUrl
        MagnetSession.items = items
        MagnetSession.batchStatuses = batchStatuses
        MagnetSession.sortMode = sortMode
        MagnetSession.timeFilter = timeFilter
        MagnetSession.sizeFilter = sizeFilter
        MagnetSession.warningText = warningText
        MagnetSession.errorText = errorText
    }
    var toast by remember { mutableStateOf("") }
    var lastShownToast by remember { mutableStateOf("") }
    if (toast.isNotBlank()) lastShownToast = toast
    var pendingSaveItem by remember { mutableStateOf<ResourceSearchItem?>(null) }
    fun pickMagnet(item: ResourceSearchItem) {
        if (ResourceSourcePrefs.loadMagnetPlan()?.mode == com.cloud123.app.core.MagnetMode.MANUAL) {
            pendingSaveItem = item
        } else {
            onMagnetPlayback(item) { pendingSaveItem = item }
        }
    }

    DisposableEffect(Unit) {
        onDispose { searchJob?.cancel() }
    }

    fun runSearch(targetPage: Int, sourceIdOverride: String = selectedSourceId, useBatchOverride: Boolean = batchMode) {
        keyboard?.hide()
        val safePage = targetPage.coerceAtLeast(1)
        if (useBatchOverride || sourceIdOverride == ALL_SOURCES_ID) {
            val keywords = if (useBatchOverride) {
                ResourceSearchService.splitBatchKeywords(batchKeywordsText)
            } else {
                listOfNotNull(query.trim().takeIf { it.isNotEmpty() })
            }
            if (keywords.isEmpty()) {
                errorText = if (useBatchOverride) "请输入至少一个关键词（每行或用逗号/分号分隔）" else "请输入搜索关键词"
                return
            }
            val targetSources = if (useBatchOverride) {
                sources.filter { it.id in batchSelectedSourceIds }
            } else {
                sources
            }
            if (targetSources.isEmpty()) {
                errorText = "请至少选择一个搜索站点"
                return
            }
            searchJob?.cancel()
            searching = true
            searchedOnce = true
            errorText = ""
            warningText = ""
            toast = ""
            needsVerifySource = null
            needsVerifyUrl = ""
            val requestId = ++searchRequestId
            val currentJob = scope.launch {
                try {
                    val res = ResourceSearchService.batchSearch(targetSources, keywords, safePage)
                    if (requestId != searchRequestId) return@launch
                    items = res.items
                    batchStatuses = res.statuses
                    page = safePage
                    hasNext = res.hasNext
                    pageUrl = res.statuses.firstOrNull { it.pageUrl.isNotBlank() }?.pageUrl.orEmpty()
                    val blockedCount = res.statuses.count { it.needsVerification }
                    val failCount = res.statuses.count { it.error.isNotBlank() && !it.needsVerification }
                    warningText = buildList {
                        if (blockedCount > 0) add("$blockedCount 个站点需人工验证，点按上方标签完成")
                        if (failCount > 0) add("$failCount 个站点请求失败")
                    }.joinToString(" · ")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    if (requestId != searchRequestId) return@launch
                    items = emptyList()
                    batchStatuses = emptyList()
                    hasNext = false
                    errorText = err.message ?: "批量搜索失败"
                } finally {
                    if (requestId == searchRequestId) {
                        searching = false
                    }
                }
            }
            searchJob = currentJob
            return
        }

        val sourceOverride = sources.firstOrNull { it.id == sourceIdOverride } ?: activeSource
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            errorText = "请输入搜索关键词"
            return
        }
        searchJob?.cancel()
        searching = true
        searchedOnce = true
        errorText = ""
        warningText = ""
        toast = ""
        batchStatuses = emptyList()
        needsVerifySource = null
        needsVerifyUrl = ""
        val requestId = ++searchRequestId
        val currentJob = scope.launch {
            try {
                val res = ResourceSearchService.search(sourceOverride, trimmed, safePage)
                if (requestId != searchRequestId) return@launch
                items = res.items
                page = res.page
                hasNext = res.hasNext
                pageUrl = res.pageUrl
                warningText = res.warning
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (verify: ResourceVerificationRequiredException) {
                if (requestId != searchRequestId) return@launch
                items = emptyList()
                hasNext = false
                pageUrl = verify.verifyUrl
                needsVerifySource = sourceOverride
                needsVerifyUrl = verify.verifyUrl
                errorText = verify.message ?: ResourceLinkTools.ANTI_BOT_MESSAGE
            } catch (err: Exception) {
                if (requestId != searchRequestId) return@launch
                items = emptyList()
                hasNext = false
                pageUrl = ResourceSearchService.buildBrowserPageUrl(sourceOverride, trimmed, safePage)
                errorText = err.message ?: "搜索失败"
            } finally {
                if (requestId == searchRequestId) {
                    searching = false
                }
            }
        }
        searchJob = currentJob
    }

    fun retrySingleSiteInBatch(targetSource: ResourceSource) {
        val keywords = if (batchMode) {
            ResourceSearchService.splitBatchKeywords(batchKeywordsText)
        } else {
            listOfNotNull(query.trim().takeIf { it.isNotEmpty() })
        }
        if (keywords.isEmpty()) return
        searching = true
        toast = "正在重试 ${targetSource.name}…"
        val requestId = ++searchRequestId
        val currentJob = scope.launch {
            try {
                val res = ResourceSearchService.batchSearch(listOf(targetSource), keywords, page)
                if (requestId != searchRequestId) return@launch
                val existingKeys = items.mapNotNull {
                    ResourceLinkTools.extractInfoHash(it.magnet)
                        ?: it.magnet.trim().lowercase().takeIf { m -> m.isNotEmpty() }
                }.toHashSet()
                val added = res.items.filter { item ->
                    val k = ResourceLinkTools.extractInfoHash(item.magnet)
                        ?: item.magnet.trim().lowercase().takeIf { m -> m.isNotEmpty() }
                    k == null || existingKeys.add(k)
                }
                items = items + added
                val updatedMap = res.statuses.associateBy { "${it.source.id}|${it.keyword}" }
                batchStatuses = batchStatuses.map { prev ->
                    updatedMap["${prev.source.id}|${prev.keyword}"] ?: prev
                }
                hasNext = batchStatuses.any { it.hasNext }
                val blockedCount = batchStatuses.count { it.needsVerification }
                val failCount = batchStatuses.count { it.error.isNotBlank() && !it.needsVerification }
                warningText = buildList {
                    if (blockedCount > 0) add("$blockedCount 个站点需人工验证，点按上方标签完成")
                    if (failCount > 0) add("$failCount 个站点请求失败")
                }.joinToString(" · ")
                val stillBlocked = res.statuses.any { it.needsVerification }
                toast = when {
                    stillBlocked -> "${targetSource.name} 仍需人工验证，请确认网页已加载结果后再完成"
                    added.isNotEmpty() -> "${targetSource.name} 新增 ${added.size} 条结果"
                    else -> "${targetSource.name} 已重新检索"
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                if (requestId != searchRequestId) return@launch
                toast = err.message ?: "${targetSource.name} 重试失败"
            } finally {
                if (requestId == searchRequestId) searching = false
            }
        }
        searchJob = currentJob
    }
    LaunchedEffect(host.searchQuery) {
        if (host.searchQuery.isNotBlank()) {
            query = host.searchQuery
            batchMode = false
            host.consumeQuery()
            runSearch(1, selectedSourceId, useBatchOverride = false)
        }
    }
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                            MagnetSearchListContent(
                        bottomClearance = bottomClearance,
                        headerContent = switcherBar,
                        sources = sources,
                        activeSource = activeSource,
                        isAllSourcesSelected = isAllSourcesSelected,
                        batchMode = batchMode,
                        batchKeywordsText = batchKeywordsText,
                        batchSelectedSourceIds = batchSelectedSourceIds,
                        batchStatuses = batchStatuses,
                        needsVerifySource = needsVerifySource,
                        menuOpen = menuOpen,
                        query = query,
                        searching = searching,
                        searchedOnce = searchedOnce,
                        page = page,
                        hasNext = hasNext,
                        pageUrl = pageUrl,
                        items = displayedItems,
                        totalRawCount = items.size,
                        sortMode = sortMode,
                        timeFilter = timeFilter,
                        sizeFilter = sizeFilter,
                        sortMenuOpen = sortMenuOpen,
                        timeMenuOpen = timeMenuOpen,
                        sizeMenuOpen = sizeMenuOpen,
                        warningText = warningText,
                        errorText = errorText,
                        toast = toast,
                        onToggleMenu = { menuOpen = it },
                        onToggleSortMenu = { sortMenuOpen = it },
                        onToggleTimeMenu = { timeMenuOpen = it },
                        onToggleSizeMenu = { sizeMenuOpen = it },
                        onSelectSortMode = { sortMode = it; sortMenuOpen = false },
                        onSelectTimeFilter = { timeFilter = it; timeMenuOpen = false },
                        onSelectSizeFilter = { sizeFilter = it; sizeMenuOpen = false },
                        onResetFilters = {
                            sortMode = ResourceSortMode.DEFAULT
                            timeFilter = ResourceTimeFilter.ALL
                            sizeFilter = ResourceSizeFilter.ALL
                        },
                        onSelectSource = { source ->
                            menuOpen = false
                            batchMode = false
                            selectedSourceId = source.id
                            ResourceSourcePrefs.saveSelectedId(source.id)
                            if (query.isNotBlank()) runSearch(1, source.id, useBatchOverride = false)
                        },
                        onSelectAllSources = {
                            menuOpen = false
                            batchMode = false
                            selectedSourceId = ALL_SOURCES_ID
                            ResourceSourcePrefs.saveSelectedId(ALL_SOURCES_ID)
                            if (query.isNotBlank()) runSearch(1, ALL_SOURCES_ID, useBatchOverride = false)
                        },
                        onToggleBatchMode = {
                            val next = !batchMode
                            batchMode = next
                            if (next && batchKeywordsText.isBlank() && query.isNotBlank()) {
                                batchKeywordsText = query.trim()
                            } else if (!next && query.isBlank()) {
                                val first = ResourceSearchService.splitBatchKeywords(batchKeywordsText).firstOrNull().orEmpty()
                                if (first.isNotBlank()) query = first
                            }
                            errorText = ""
                        },
                        onBatchKeywordsChange = { batchKeywordsText = it },
                        onToggleBatchSource = { id ->
                            batchSelectedSourceIds = if (id in batchSelectedSourceIds) {
                                batchSelectedSourceIds - id
                            } else {
                                batchSelectedSourceIds + id
                            }
                        },
                        onQueryChange = { query = it },
                        onSearch = { runSearch(1) },
                        onPrevPage = { if (page > 1) runSearch(page - 1) },
                        onNextPage = { if (hasNext) runSearch(page + 1) },
                        onRefresh = { runSearch(page) },
                        onVerifySite = { src, url ->
                            val cleanUrl = url.ifBlank {
                                val kw = if (batchMode) {
                                    ResourceSearchService.splitBatchKeywords(batchKeywordsText).firstOrNull().orEmpty()
                                } else {
                                    query.trim()
                                }
                                ResourceSearchService.buildBrowserPageUrl(src, kw, page)
                            }
                            verifyTarget = src to cleanUrl
                        },
                        onCopyAllMagnets = {
                            val magnets = displayedItems.map { it.magnet.trim() }.filter { it.startsWith("magnet:", true) }.distinct()
                            if (magnets.isNotEmpty()) {
                                clipboard.setText(AnnotatedString(magnets.joinToString("\n")))
                                toast = "已复制 ${magnets.size} 条磁力链接"
                            } else {
                                toast = "当前列表无直接磁力链接"
                            }
                        },
                        onCopyPageUrl = {
                            val url = pageUrl.ifBlank { ResourceSearchService.buildBrowserPageUrl(activeSource, query, page) }
                            if (url.isNotBlank()) {
                                clipboard.setText(AnnotatedString(url))
                                toast = "已复制"
                            }
                        },
                        onOpenBrowser = {
                            val url = pageUrl.ifBlank { ResourceSearchService.buildBrowserPageUrl(activeSource, query, page) }
                            if (url.startsWith("http", ignoreCase = true)) {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    .onFailure { toast = "未找到可用浏览器" }
                            }
                        },
                        onCopyMagnet = { item ->
                            if (item.magnet.isNotBlank()) {
                                clipboard.setText(AnnotatedString(item.magnet))
                                toast = "已复制"
                            } else {
                                toast = "请点击条目进入详情提取磁力"
                            }
                        },
                        onPickItem = ::pickMagnet,
                    )
                        }
    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            toast = ""
        }
    }
    val activeVerify = verifyTarget
    if (activeVerify != null) {
        val (vSource, vUrl) = activeVerify
        ResourceVerifyWebViewOverlay(
            source = vSource,
            verifyUrl = vUrl,
            onDismiss = { verifyTarget = null },
            onVerified = { saved ->
                if (saved) {
                    if (batchMode || isAllSourcesSelected) {
                        retrySingleSiteInBatch(vSource)
                    } else {
                        runSearch(page, vSource.id, useBatchOverride = false)
                    }
                } else {
                    toast = "未检测到验证 Cookie，可重试或在浏览器打开"
                }
            },
        )
    }

    val saveTarget = pendingSaveItem
    if (saveTarget != null) {
        SaveMagnetSheet(
            item = saveTarget,
            onDismiss = { pendingSaveItem = null },
            onSaved = { provider, msg ->
                pendingSaveItem = null
                toast = msg
                onOpenTransfer(provider)
            },
        )
    }
}
@Composable
internal fun MagnetSearchListContent(
    bottomClearance: Dp,
    headerContent: @Composable () -> Unit = {},
    sources: List<ResourceSource>,
    activeSource: ResourceSource,
    isAllSourcesSelected: Boolean = false,
    batchMode: Boolean = false,
    batchKeywordsText: String = "",
    batchSelectedSourceIds: Set<String> = emptySet(),
    batchStatuses: List<BatchSiteStatus> = emptyList(),
    needsVerifySource: ResourceSource? = null,
    menuOpen: Boolean,
    query: String,
    searching: Boolean,
    searchedOnce: Boolean,
    page: Int,
    hasNext: Boolean,
    pageUrl: String,
    items: List<ResourceSearchItem>,
    totalRawCount: Int = items.size,
    sortMode: ResourceSortMode = ResourceSortMode.DEFAULT,
    timeFilter: ResourceTimeFilter = ResourceTimeFilter.ALL,
    sizeFilter: ResourceSizeFilter = ResourceSizeFilter.ALL,
    sortMenuOpen: Boolean = false,
    timeMenuOpen: Boolean = false,
    sizeMenuOpen: Boolean = false,
    warningText: String,
    errorText: String,
    toast: String,
    onToggleMenu: (Boolean) -> Unit,
    onToggleSortMenu: (Boolean) -> Unit = {},
    onToggleTimeMenu: (Boolean) -> Unit = {},
    onToggleSizeMenu: (Boolean) -> Unit = {},
    onSelectSortMode: (ResourceSortMode) -> Unit = {},
    onSelectTimeFilter: (ResourceTimeFilter) -> Unit = {},
    onSelectSizeFilter: (ResourceSizeFilter) -> Unit = {},
    onResetFilters: () -> Unit = {},
    onSelectSource: (ResourceSource) -> Unit,
    onSelectAllSources: () -> Unit = {},
    onToggleBatchMode: () -> Unit = {},
    onBatchKeywordsChange: (String) -> Unit = {},
    onToggleBatchSource: (String) -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onRefresh: () -> Unit,
    onVerifySite: (ResourceSource, String) -> Unit = { _, _ -> },
    onCopyAllMagnets: () -> Unit = {},
    onCopyPageUrl: () -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyMagnet: (ResourceSearchItem) -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(pageUrl, page, activeSource.id, isAllSourcesSelected, batchMode) {
        if (searchedOnce && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }
    val batchKeywordsCount = remember(batchKeywordsText) {
        ResourceSearchService.splitBatchKeywords(batchKeywordsText).size
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Space.xxs, bottom = bottomClearance + Space.xxl),
    ) {
        item(key = "section_header") {
            headerContent()
        }
        // 搜索栏：单站保持紧凑 36dp 单行胶囊；点击「批量」展开多关键词 + 多站点选择
        item(key = "search_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!batchMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                    .clickable { onToggleMenu(true) }
                                    .padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = if (isAllSourcesSelected) "全部站点" else activeSource.name,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                                Text("▾", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp)
                            }
                            AnchoredActionMenu(
                                expanded = menuOpen,
                                onDismissRequest = { onToggleMenu(false) },
                                title = "选择搜索站点",
                            ) {
                                AnchoredActionMenuItem(
                                    text = "全部站点",
                                    icon = MiuixSymbols.search,
                                    selected = isAllSourcesSelected,
                                    onClick = onSelectAllSources,
                                )
                                sources.forEach { src ->
                                    AnchoredActionMenuItem(
                                        text = src.name,
                                        icon = MiuixSymbols.search,
                                        selected = !isAllSourcesSelected && src.id == activeSource.id,
                                        onClick = { onSelectSource(src) },
                                    )
                                }
                            }
                        }

                        HgemeCompactSearchInput(
                            value = query,
                            placeholder = if (isAllSourcesSelected) "跨站搜索磁力资源" else "搜索磁力资源",
                            onValueChange = onQueryChange,
                            onSearch = onSearch,
                            onClear = { onQueryChange("") },
                            modifier = Modifier.weight(1f),
                        )

                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(
                                    if (!searching) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.primary.copy(alpha = 0.5f),
                                )
                                .clickable(enabled = !searching, onClick = onSearch)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (searching) "搜…" else "搜索",
                                color = MiuixTheme.colorScheme.onPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.md))
                            .background(MiuixTheme.colorScheme.surface)
                            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.md))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 68.dp, max = 128.dp)
                                .clip(RoundedCornerShape(Radius.sm))
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            if (batchKeywordsText.isEmpty()) {
                                Text(
                                    text = "每行一个关键词，或用逗号 / 分号分隔（最多 ${ResourceSearchService.MAX_BATCH_KEYWORDS} 个）",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
                                    fontSize = 12.5.sp,
                                )
                            }
                            BasicTextField(
                                value = batchKeywordsText,
                                onValueChange = onBatchKeywordsChange,
                                textStyle = TextStyle(
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                ),
                                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            sources.forEach { src ->
                                val picked = src.id in batchSelectedSourceIds
                                Text(
                                    text = src.name,
                                    color = if (picked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(
                                            if (picked) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                        )
                                        .clickable { onToggleBatchSource(src.id) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "$batchKeywordsCount 个词 × ${batchSelectedSourceIds.count { id -> sources.any { it.id == id } }} 个站",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(
                                        if (!searching) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.primary.copy(alpha = 0.5f),
                                    )
                                    .clickable(enabled = !searching, onClick = onSearch)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (searching) "检索中…" else "批量搜索",
                                    color = MiuixTheme.colorScheme.onPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                // 工具栏（上一页 / 下一页 / 批量 / 刷新 / 复制全部 / 复制链接 / 浏览器）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolbarPill("‹ 上一页", enabled = searchedOnce && page > 1 && !searching, onClick = onPrevPage)
                    ToolbarPill("下一页 ›", enabled = searchedOnce && hasNext && !searching, onClick = onNextPage)
                    ToolbarPill(
                        text = if (batchMode) "退出批量" else "批量",
                        enabled = true,
                        selected = batchMode,
                        onClick = onToggleBatchMode,
                    )
                    ToolbarPill("刷新", enabled = searchedOnce && !searching, onClick = onRefresh)
                    if ((batchMode || isAllSourcesSelected) && items.isNotEmpty()) {
                        ToolbarPill("复制全部", enabled = true, onClick = onCopyAllMagnets)
                    }
                    if (!batchMode && !isAllSourcesSelected) {
                        ToolbarPill("复制链接", enabled = pageUrl.isNotBlank() || query.isNotBlank(), onClick = onCopyPageUrl)
                        ToolbarPill("浏览器", enabled = pageUrl.isNotBlank() || query.isNotBlank(), onClick = onOpenBrowser)
                    }
                }

                // 排序与筛选栏（参考黑马磁力：默认排序 / 不限时间 / 不限大小，统一作用于全部站点与批量结果）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterDropdownPill(
                        label = sortMode.label,
                        active = sortMode != ResourceSortMode.DEFAULT,
                        expanded = sortMenuOpen,
                        menuTitle = "排序方式",
                        onToggle = onToggleSortMenu,
                    ) {
                        ResourceSortMode.entries.forEach { mode ->
                            AnchoredActionMenuItem(
                                text = mode.label,
                                icon = MiuixSymbols.sort1,
                                selected = sortMode == mode,
                                onClick = { onSelectSortMode(mode) },
                            )
                        }
                    }
                    FilterDropdownPill(
                        label = timeFilter.label,
                        active = timeFilter != ResourceTimeFilter.ALL,
                        expanded = timeMenuOpen,
                        menuTitle = "时间筛选",
                        onToggle = onToggleTimeMenu,
                    ) {
                        ResourceTimeFilter.entries.forEach { tf ->
                            AnchoredActionMenuItem(
                                text = tf.label,
                                icon = MiuixSymbols.timer,
                                selected = timeFilter == tf,
                                onClick = { onSelectTimeFilter(tf) },
                            )
                        }
                    }
                    FilterDropdownPill(
                        label = sizeFilter.label,
                        active = sizeFilter != ResourceSizeFilter.ALL,
                        expanded = sizeMenuOpen,
                        menuTitle = "大小筛选",
                        onToggle = onToggleSizeMenu,
                    ) {
                        ResourceSizeFilter.entries.forEach { sf ->
                            AnchoredActionMenuItem(
                                text = sf.label,
                                icon = MiuixSymbols.filter,
                                selected = sizeFilter == sf,
                                onClick = { onSelectSizeFilter(sf) },
                            )
                        }
                    }
                    if (sortMode != ResourceSortMode.DEFAULT || timeFilter != ResourceTimeFilter.ALL || sizeFilter != ResourceSizeFilter.ALL) {
                        ToolbarPill("重置", enabled = true, onClick = onResetFilters)
                    }
                }

                // 批量/跨站各站结果状态条（点击需验证标签直接打开网页验证）
                if (batchStatuses.isNotEmpty()) {
                    val grouped = batchStatuses.groupBy { it.source.id }.values.map { list ->
                        val src = list.first().source
                        val totalCount = list.sumOf { it.count }
                        val needVerify = list.firstOrNull { it.needsVerification }
                        val failed = list.firstOrNull { it.error.isNotBlank() && !it.needsVerification }
                        Triple(src, totalCount, needVerify to failed)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        grouped.forEach { (src, totalCount, pair) ->
                            val (verifyStatus, failedStatus) = pair
                            val fg = when {
                                verifyStatus != null -> Color(0xFFB45309)
                                failedStatus != null && totalCount == 0 -> MiuixTheme.colorScheme.error
                                totalCount > 0 -> Color(0xFF15803D)
                                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                            }
                            val bg = when {
                                verifyStatus != null -> Color(0x1FF59E0B)
                                failedStatus != null && totalCount == 0 -> MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                                totalCount > 0 -> Color(0x1816A34A)
                                else -> MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                            }
                            val label = when {
                                verifyStatus != null -> "${src.name} 需验证 ›"
                                failedStatus != null && totalCount == 0 -> "${src.name} 失败"
                                else -> "${src.name} $totalCount"
                            }
                            Text(
                                text = label,
                                color = fg,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(bg)
                                    .then(
                                        if (verifyStatus != null) {
                                            Modifier.clickable { onVerifySite(src, verifyStatus.verifyUrl) }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

                if (toast.isNotBlank()) {
                    item(key = "toast") {
                        Spacer(Modifier.height(Space.xs))
                        PageMessage(message = toast, modifier = Modifier.padding(horizontal = Space.md))
                    }
                }

                if (warningText.isNotBlank()) {
                    item(key = "warning") {
                        Spacer(Modifier.height(Space.xs))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(Color(0x18F59E0B))
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(warningText, color = Color(0xFFB45309), fontSize = 12.sp)
                        }
                    }
                }

                if (errorText.isNotBlank()) {
                    item(key = "error") {
                        Spacer(Modifier.height(Space.xs))
                        val verifySrc = needsVerifySource
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(
                                    if (verifySrc != null) Color(0x18F59E0B)
                                    else MiuixTheme.colorScheme.error.copy(alpha = 0.10f),
                                )
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = errorText,
                                color = if (verifySrc != null) Color(0xFFB45309) else MiuixTheme.colorScheme.error,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                            if (verifySrc != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "去网页验证",
                                        color = MiuixTheme.colorScheme.onPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(Radius.pill))
                                            .background(MiuixTheme.colorScheme.primary)
                                            .clickable { onVerifySite(verifySrc, pageUrl) }
                                            .padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                    Text(
                                        text = "浏览器打开",
                                        color = Color(0xFFB45309),
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(Radius.pill))
                                            .background(Color(0x1FF59E0B))
                                            .clickable(onClick = onOpenBrowser)
                                            .padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "spacer_main") {
                    Spacer(Modifier.height(Space.sm))
                }

                when {
                    searching -> {
                        item(key = "loading") {
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                                    Spacer(Modifier.width(Space.xs))
                                    Text(
                                        text = when {
                                            batchMode -> "正在批量检索选中站点…"
                                            isAllSourcesSelected -> "正在并发检索全部启用站点…"
                                            else -> "正在检索 ${activeSource.name}…"
                                        },
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = FontSize.body,
                                    )
                                }
                            }
                        }
                    }
                    items.isEmpty() -> {
                        item(key = "empty") {
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = Space.md),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                                ) {
                                    Icon(
                                        MiuixSymbols.search,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.55f),
                                        modifier = Modifier.size(44.dp),
                                    )
                                    val filteredOut = searchedOnce && totalRawCount > 0 && items.isEmpty()
                                    Text(
                                        text = when {
                                            filteredOut -> "筛选后无匹配结果"
                                            !searchedOnce -> "暂无搜索结果"
                                            else -> "未找到匹配资源"
                                        },
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = when {
                                            filteredOut -> "当前共抓到 $totalRawCount 条，可放宽时间或大小筛选"
                                            !searchedOnce -> "输入关键字搜索，点击结果可播放或转存"
                                            else -> "可尝试切换站点、精简关键词或点击「站源设置」更换镜像域名"
                                        },
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 12.5.sp,
                                    )
                                    if (filteredOut) {
                                        Spacer(Modifier.height(4.dp))
                                        ToolbarPill("重置筛选", enabled = true, selected = true, onClick = onResetFilters)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        item(key = "summary") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xxs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val countLabel = if (items.size != totalRawCount) {
                                    "筛选后 ${items.size} / $totalRawCount 条"
                                } else {
                                    "共 ${items.size} 条"
                                }
                                Text(
                                    text = when {
                                        batchMode -> "批量结果 · 第 $page 页 · 去重$countLabel（点击播放或转存）"
                                        isAllSourcesSelected -> "全部站点 · 第 $page 页 · 去重$countLabel（点击播放或转存）"
                                        else -> "${activeSource.name} · 第 $page 页 · $countLabel（点击播放或转存）"
                                    },
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                )
                            }
                            Spacer(Modifier.height(Space.xxs))
                        }
                        itemsIndexed(
                            items = items,
                            key = { idx, entry -> "${entry.sourceId}_${entry.id}_$idx" },
                        ) { idx, entry ->
                            val isFirst = idx == 0
                            val isLast = idx == items.lastIndex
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
                                ResourceResultRow(
                                    item = entry,
                                    onClick = { onPickItem(entry) },
                                    onCopy = { onCopyMagnet(entry) },
                                )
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
                    }
                }
    }
}

@Composable
private fun ResourceResultRow(
    item: ResourceSearchItem,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = item.title,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetaPill(item.sourceName, MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                if (item.matchedKeyword.isNotBlank()) {
                    MetaPill(item.matchedKeyword, Color(0xFF0369A1), Color(0x180284C7))
                }
                if (item.sizeText.isNotBlank()) {
                    MetaPill(item.sizeText, MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                }
                if (item.fileCount >= 0) {
                    MetaPill("${item.fileCount} 个文件", MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                }
                if (item.seeders >= 0) {
                    MetaPill("做种 ${item.seeders}", Color(0xFF15803D), Color(0x1816A34A))
                }
                if (item.dateText.isNotBlank()) {
                    Text(
                        text = item.dateText,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(Radius.pill))
                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                .clickable(onClick = onCopy),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixSymbols.copy, "复制磁力", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FilterDropdownPill(
    label: String,
    active: Boolean,
    expanded: Boolean,
    menuTitle: String,
    onToggle: (Boolean) -> Unit,
    menuContent: @Composable () -> Unit,
) {
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(
                    if (active) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                    else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                )
                .clickable { onToggle(true) }
                .padding(horizontal = 9.dp, vertical = 5.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
            Text(
                text = "▾",
                color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 10.5.sp,
            )
        }
        AnchoredActionMenu(
            expanded = expanded,
            onDismissRequest = { onToggle(false) },
            title = menuTitle,
        ) {
            menuContent()
        }
    }
}

