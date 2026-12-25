package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.core.HgemeCredentialStore
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.core.SharedLinkInbox
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.HgemeItem
import com.cloud123.app.data.LumenApi
import com.cloud123.app.data.LumenItem
import com.cloud123.app.data.LumenTransferManager
import com.cloud123.app.data.MikanBangumi
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.files.CloudFolderPickerSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

enum class ResourceSectionTab(val id: String, val label: String) {
    MIKAN("mikan", "蜜柑计划"),
    HGEME("hgeme", "观影"),
    LUMEN("lumen", "光影阁"),
    MAGNET("magnet", "磁力搜索");

    companion object {
        fun fromId(id: String): ResourceSectionTab =
            entries.firstOrNull { it.id == id } ?: MIKAN
    }
}

/**
 * 在线资源库（底栏一级 Tab「资源库」）：
 * - 顶部横向板块切换：蜜柑计划（封面海报墙/番剧搜索/详情字幕组）、hgeme（原生海报墙/磁力/网盘 + 网页登录）、磁力搜索（多站聚合）；
 * - 三个板块共享同一「保存磁力到云盘」面板，可自由选择 123 云盘或光鸭云盘及指定目录（记忆上次目标盘与目录）。
 */
@Composable
fun ResourceLibraryScreen(
    bottomClearance: Dp = 0.dp,
    onOpenTransfer: (CloudProvider) -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val sourceRevision = ResourceSourcePrefs.revision
    val mikanBaseUrl = remember(sourceRevision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    val hgemeBaseUrl = remember(sourceRevision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    val sources = remember(sourceRevision) { ResourceSourcePrefs.loadEnabled() }
    var activeSection by remember {
        mutableStateOf(ResourceSectionTab.fromId(ResourceSourcePrefs.loadSelectedSectionId()))
    }
    var selectedSourceId by remember(sourceRevision) {
        val saved = ResourceSourcePrefs.loadSelectedId()
        mutableStateOf(sources.firstOrNull { it.id == saved }?.id ?: sources.first().id)
    }
    val activeSource = remember(sources, selectedSourceId) {
        sources.firstOrNull { it.id == selectedSourceId } ?: sources.first()
    }

    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showSourceSettings by remember { mutableStateOf(false) }
    var detailBangumi by remember { mutableStateOf<MikanBangumi?>(null) }
    var detailHgeme by remember { mutableStateOf<HgemeItem?>(null) }
    var detailLumen by remember { mutableStateOf<LumenItem?>(null) }
    var openHgemeWebSignal by remember { mutableIntStateOf(0) }

    val embyCredRevision = EmbyCredentialStore.revision
    LaunchedEffect(embyCredRevision) {
        EmbyLibraryManager.ensureLoaded(context)
    }
    var hgemeMounted by remember { mutableStateOf(activeSection == ResourceSectionTab.HGEME) }

    LaunchedEffect(activeSection) {
        if (activeSection == ResourceSectionTab.HGEME) hgemeMounted = true
    }

    var searching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchRequestId by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var searchedOnce by remember { mutableStateOf(false) }
    var pageUrl by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<ResourceSearchItem>>(emptyList()) }
    var warningText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var pendingSaveItem by remember { mutableStateOf<ResourceSearchItem?>(null) }

    DisposableEffect(Unit) {
        onDispose { searchJob?.cancel() }
    }

    fun runSearch(targetPage: Int, sourceOverride: ResourceSource = activeSource) {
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
        val safePage = targetPage.coerceAtLeast(1)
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

    val openDetail = detailBangumi
    val hgemeOverlayActive = activeSection == ResourceSectionTab.HGEME &&
        !showSourceSettings && openDetail == null && detailHgeme == null && detailLumen == null
    val switcherBar: @Composable () -> Unit = {
        ResourceSectionSwitcher(
            active = activeSection,
            onSelect = { tab ->
                activeSection = tab
                ResourceSourcePrefs.saveSelectedSectionId(tab.id)
            },
        )
    }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "资源库",
            modifier = Modifier.fillMaxSize(),
            compact = activeSection == ResourceSectionTab.HGEME,
            actions = {
                PageIconButton(onClick = { showSourceSettings = true }) {
                    Icon(MiuixSymbols.settings, "站源设置")
                }
            },
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // 单一固定槽位保留 hgeme 板块与 WebView 会话，切换板块或打开站源设置时不销毁登录态
                if (hgemeMounted) {
                    val hgemeActive = activeSection == ResourceSectionTab.HGEME
                    Column(
                        modifier = if (hgemeActive) {
                            Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)
                        } else {
                            Modifier.size(1.dp).alpha(0f)
                        },
                    ) {
                        if (hgemeActive) switcherBar()
                        HgemeSection(
                            initialUrl = hgemeBaseUrl,
                            bottomClearance = bottomClearance,
                            isActive = hgemeOverlayActive,
                            openWebSignal = openHgemeWebSignal,
                            onPickItem = { pendingSaveItem = it },
                            onShowToast = { toast = it },
                            onOpenDetail = { detailHgeme = it },
                        )
                    }
                }
                when (activeSection) {
                    ResourceSectionTab.MIKAN -> {
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                            MikanSection(
                                baseUrl = mikanBaseUrl,
                                bottomClearance = bottomClearance,
                                onPickItem = { pendingSaveItem = it },
                                onShowToast = { toast = it },
                                onOpenDetail = { detailBangumi = it },
                                headerContent = switcherBar,
                            )
                        }
                    }
                    ResourceSectionTab.HGEME -> Unit
                    ResourceSectionTab.LUMEN -> {
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                            LumenSection(
                                bottomClearance = bottomClearance,
                                headerContent = switcherBar,
                                onOpenDetail = { detailLumen = it },
                                onShowToast = { toast = it },
                            )
                        }
                    }
                    ResourceSectionTab.MAGNET -> {
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                            MagnetSearchListContent(
                        bottomClearance = bottomClearance,
                        headerContent = switcherBar,
                        sources = sources,
                        activeSource = activeSource,
                        menuOpen = menuOpen,
                        query = query,
                        searching = searching,
                        searchedOnce = searchedOnce,
                        page = page,
                        hasNext = hasNext,
                        pageUrl = pageUrl,
                        items = items,
                        warningText = warningText,
                        errorText = errorText,
                        toast = toast,
                        onToggleMenu = { menuOpen = it },
                        onSelectSource = { source ->
                            menuOpen = false
                            selectedSourceId = source.id
                            ResourceSourcePrefs.saveSelectedId(source.id)
                            if (query.isNotBlank()) runSearch(1, source)
                        },
                        onQueryChange = { query = it },
                        onSearch = { runSearch(1) },
                        onPrevPage = { if (page > 1) runSearch(page - 1) },
                        onNextPage = { if (hasNext) runSearch(page + 1) },
                        onRefresh = { runSearch(page) },
                        onCopyPageUrl = {
                            val url = pageUrl.ifBlank { ResourceSearchService.buildBrowserPageUrl(activeSource, query, page) }
                            if (url.isNotBlank()) {
                                clipboard.setText(AnnotatedString(url))
                                toast = "已复制当前页链接"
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
                                toast = "已复制磁力链接"
                            } else {
                                toast = "请点击条目进入详情提取磁力"
                            }
                        },
                        onPickItem = { pendingSaveItem = it },
                    )
                        }
                    }
                }
            }
        }
        val openHgemeDetail = detailHgeme
        val openLumenDetail = detailLumen
        if (showSourceSettings) {
            ResourceSourcesScreen(
                onClose = { showSourceSettings = false },
            )
        } else if (openDetail != null) {
            MikanDetailScreen(
                baseUrl = mikanBaseUrl,
                bangumi = openDetail,
                bottomClearance = bottomClearance,
                onClose = { detailBangumi = null },
                onPickItem = { pendingSaveItem = it },
                onShowToast = { toast = it },
            )
            if (toast.isNotBlank()) {
                PageMessage(
                    message = toast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = Space.md, vertical = Space.md),
                )
            }
        } else if (openHgemeDetail != null) {
            HgemeDetailScreen(
                baseUrl = hgemeBaseUrl,
                item = openHgemeDetail,
                bottomClearance = bottomClearance,
                onClose = { detailHgeme = null },
                onPickItem = { pendingSaveItem = it },
                onShowToast = { toast = it },
                onRequireLogin = {
                    detailHgeme = null
                    openHgemeWebSignal += 1
                },
            )
            if (toast.isNotBlank()) {
                PageMessage(
                    message = toast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = Space.md, vertical = Space.md),
                )
            }
        } else if (openLumenDetail != null) {
            LumenDetailScreen(
                item = openLumenDetail,
                bottomClearance = bottomClearance,
                onClose = { detailLumen = null },
                onOpenShareLink = { link ->
                    detailLumen = null
                    SharedLinkInbox.offer(link)
                },
                onShowToast = { toast = it },
            )
            if (toast.isNotBlank()) {
                PageMessage(
                    message = toast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = Space.md, vertical = Space.md),
                )
            }
        } else if (toast.isNotBlank() && activeSection != ResourceSectionTab.MAGNET) {
            PageMessage(
                message = toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = Space.md, vertical = bottomClearance + Space.sm),
            )
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            kotlinx.coroutines.delay(2400)
            toast = ""
        }
    }
    val lumenToast = LumenTransferManager.latestToast
    LaunchedEffect(lumenToast?.first) {
        if (lumenToast != null) {
            toast = lumenToast.second
            LumenTransferManager.consumeToast(lumenToast.first)
        }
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
internal fun ResourceSectionSwitcher(
    active: ResourceSectionTab,
    onSelect: (ResourceSectionTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 2.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ResourceSectionTab.entries.forEach { tab ->
            val selected = tab == active
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(if (selected) MiuixTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onSelect(tab) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}

@Composable
internal fun ResourceLibraryContent(
    bottomClearance: Dp,
    sources: List<ResourceSource>,
    activeSource: ResourceSource,
    menuOpen: Boolean,
    query: String,
    searching: Boolean,
    searchedOnce: Boolean,
    page: Int,
    hasNext: Boolean,
    pageUrl: String,
    items: List<ResourceSearchItem>,
    warningText: String,
    errorText: String,
    toast: String,
    onToggleMenu: (Boolean) -> Unit,
    onSelectSource: (ResourceSource) -> Unit,
    onOpenSettings: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onRefresh: () -> Unit,
    onCopyPageUrl: () -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyMagnet: (ResourceSearchItem) -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "资源库",
            modifier = Modifier.fillMaxSize(),
            actions = {
                PageIconButton(onClick = onOpenSettings) {
                    Icon(MiuixSymbols.settings, "站源设置")
                }
            },
        ) {
            MagnetSearchListContent(
                bottomClearance = bottomClearance,
                headerContent = { ResourceSectionSwitcher(ResourceSectionTab.MAGNET) {} },
                sources = sources,
                activeSource = activeSource,
                menuOpen = menuOpen,
                query = query,
                searching = searching,
                searchedOnce = searchedOnce,
                page = page,
                hasNext = hasNext,
                pageUrl = pageUrl,
                items = items,
                warningText = warningText,
                errorText = errorText,
                toast = toast,
                onToggleMenu = onToggleMenu,
                onSelectSource = onSelectSource,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                onPrevPage = onPrevPage,
                onNextPage = onNextPage,
                onRefresh = onRefresh,
                onCopyPageUrl = onCopyPageUrl,
                onOpenBrowser = onOpenBrowser,
                onCopyMagnet = onCopyMagnet,
                onPickItem = onPickItem,
            )
        }
    }
}

@Composable
internal fun MagnetSearchListContent(
    bottomClearance: Dp,
    headerContent: @Composable () -> Unit = {},
    sources: List<ResourceSource>,
    activeSource: ResourceSource,
    menuOpen: Boolean,
    query: String,
    searching: Boolean,
    searchedOnce: Boolean,
    page: Int,
    hasNext: Boolean,
    pageUrl: String,
    items: List<ResourceSearchItem>,
    warningText: String,
    errorText: String,
    toast: String,
    onToggleMenu: (Boolean) -> Unit,
    onSelectSource: (ResourceSource) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onRefresh: () -> Unit,
    onCopyPageUrl: () -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyMagnet: (ResourceSearchItem) -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(pageUrl, page, activeSource.id) {
        if (searchedOnce && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Space.xxs, bottom = bottomClearance + Space.xxl),
    ) {
        item(key = "section_header") {
            headerContent()
        }
        // 搜索栏：与「观影」一致的 36dp 紧凑单行胶囊（站点下拉 + 输入框 + 搜索按钮 + 快捷操作条）
        item(key = "search_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                                text = activeSource.name,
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
                            sources.forEach { src ->
                                AnchoredActionMenuItem(
                                    text = src.name,
                                    icon = MiuixSymbols.search,
                                    selected = src.id == activeSource.id,
                                    onClick = { onSelectSource(src) },
                                )
                            }
                        }
                    }

                    HgemeCompactSearchInput(
                        value = query,
                        placeholder = "搜索磁力资源",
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

                // 工具栏（上一页 / 下一页 / 刷新 / 复制链接 / 浏览器）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolbarPill("‹ 上一页", enabled = searchedOnce && page > 1 && !searching, onClick = onPrevPage)
                    ToolbarPill("下一页 ›", enabled = searchedOnce && hasNext && !searching, onClick = onNextPage)
                    ToolbarPill("刷新", enabled = searchedOnce && !searching, onClick = onRefresh)
                    ToolbarPill("复制链接", enabled = pageUrl.isNotBlank() || query.isNotBlank(), onClick = onCopyPageUrl)
                    ToolbarPill("浏览器", enabled = pageUrl.isNotBlank() || query.isNotBlank(), onClick = onOpenBrowser)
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(errorText, color = MiuixTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 17.sp)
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
                                    Text("正在检索 ${activeSource.name}…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.body)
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
                                    Text(
                                        text = if (!searchedOnce) "暂无搜索结果" else "未找到匹配资源",
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = if (!searchedOnce) {
                                            "请输入关键字并点击搜索；点击结果可直接选择保存云盘与目录"
                                        } else {
                                            "可尝试切换站点、精简关键词或点击「站源设置」更换镜像域名"
                                        },
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 12.5.sp,
                                    )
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
                                Text(
                                    text = "${activeSource.name} · 第 $page 页 · 共 ${items.size} 条（点击选择保存位置）",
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
                if (item.sizeText.isNotBlank()) {
                    MetaPill(item.sizeText, MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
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
private fun ToolbarPill(text: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f),
        fontSize = 12.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}

@Composable
internal fun MetaPill(text: String, fg: Color, bg: Color) {
    Text(
        text = text,
        color = fg,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

/** 站源管理页：统一管理 Emby、光影阁账号与默认转存、观影账号与节点测速、蜜柑及磁力站源。 */
@Composable
internal fun ResourceSourcesScreen(onClose: () -> Unit) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val sources = remember(revision) { ResourceSourcePrefs.loadAll() }
    val mikanBaseUrl = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    val hgemeBaseUrl = remember(revision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    val hgemeHost = remember(hgemeBaseUrl) {
        runCatching { Uri.parse(hgemeBaseUrl).host }.getOrNull().orEmpty().ifBlank { hgemeBaseUrl }
    }
    val hgemeCredRevision = HgemeCredentialStore.revision
    val hgemeHasCreds = remember(hgemeCredRevision) { HgemeCredentialStore.hasSaved() }
    val hgemeSavedUser = remember(hgemeCredRevision) { HgemeCredentialStore.loadUsername() }
    val hgemeSpeedTesting = HgemeSpeedState.testing
    val hgemeSpeedResults = HgemeSpeedState.results
    val hgemeCurrentPing = remember(hgemeBaseUrl, hgemeSpeedResults) {
        val target = hgemeBaseUrl.trim().trimEnd('/')
        hgemeSpeedResults.entries.firstOrNull { it.key.trim().trimEnd('/').equals(target, ignoreCase = true) }?.value
    }
    val embyRevision = EmbyCredentialStore.revision
    val embyConfig = remember(embyRevision) { EmbyCredentialStore.loadConfig() }
    val embySyncMeta = remember(embyRevision) { EmbyCredentialStore.loadSyncMeta() }
    val lumenRevision = LumenCredentialStore.revision
    val lumenHasCreds = remember(lumenRevision) { LumenCredentialStore.hasCredentials() }
    val lumenBaseUrl = remember(lumenRevision) { LumenCredentialStore.loadBaseUrl() }
    val lumenFolderCount = remember(lumenRevision) { LumenCredentialStore.loadTargetFolderCount() }
    val lumenFolderSlots = remember(lumenRevision, lumenFolderCount) {
        LumenCredentialStore.loadTargetFolderSlots(lumenFolderCount)
    }
    var editingSource by remember { mutableStateOf<ResourceSource?>(null) }
    var editingPortal by remember { mutableStateOf<String?>(null) }
    var addingCustom by remember { mutableStateOf(false) }
    var showEmbySettings by remember { mutableStateOf(false) }
    var showLumenAccountDialog by remember { mutableStateOf(false) }
    var lumenAccountBusy by remember { mutableStateOf(false) }
    var lumenAccountError by remember { mutableStateOf("") }
    var showHgemeSpeedDialog by remember { mutableStateOf(false) }
    var showHgemeCredDialog by remember { mutableStateOf(false) }
    var lumenPickerSlotIndex by remember { mutableIntStateOf(-1) }
    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(1800)
            sourceToast = ""
        }
    }

    if (showEmbySettings) {
        com.cloud123.app.ui.settings.EmbySettingsScreen(onClose = { showEmbySettings = false })
        return
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "站源设置",
            onBack = onClose,
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
            actions = {
                PageIconButton(onClick = { addingCustom = true }) {
                    Icon(MiuixSymbols.add, "添加自定义站点")
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
            PreferenceGroup("Emby 片库查重") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showEmbySettings = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Emby 媒体库",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        val statusText = when {
                            embyConfig == null -> "去配置 ›"
                            embySyncMeta.totalCount > 0 -> "已索引 ${embySyncMeta.totalCount} 部 ›"
                            else -> "已连接 ›"
                        }
                        Text(
                            statusText,
                            color = if (embyConfig != null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = embyConfig?.let {
                            "${it.serverName.ifBlank { "Emby" }} · ${it.serverUrl}"
                        } ?: "连接后可在浏览资源库时自动提示是否已收录及已有版本规格",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PreferenceGroup("光影阁") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            lumenAccountError = ""
                            showLumenAccountDialog = true
                        }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "账号与站点",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (lumenHasCreds) "已登录 ›" else "未登录 ›",
                            color = if (lumenHasCreds) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (lumenHasCreds) {
                            "$lumenBaseUrl · 点击更新口令、站点或退出"
                        } else {
                            "$lumenBaseUrl · 点击输入访问口令登录"
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                LumenDefaultTransferSettingsBlock(
                    folderCount = lumenFolderCount,
                    folderSlotNames = lumenFolderSlots.map { it?.second.orEmpty() },
                    onFolderCountChange = { count ->
                        LumenCredentialStore.saveTargetFolderCount(count)
                        sourceToast = "光影阁默认同时转存目录已设为 $count 个"
                    },
                    onPickFolderAt = { slotIdx ->
                        if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                            sourceToast = "请先登录 123 云盘后再选择保存目录"
                        } else {
                            lumenPickerSlotIndex = slotIdx
                        }
                    },
                )
            }
            PreferenceGroup("观影") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showHgemeSpeedDialog = true
                            HgemeSpeedState.start(scope)
                        }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "节点测速与镜像",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        val pingText = when {
                            hgemeSpeedTesting -> "测速中…"
                            hgemeCurrentPing?.latencyMs != null -> "${hgemeCurrentPing.latencyMs} ms · 测速 ›"
                            else -> "测速切换 ›"
                        }
                        Text(
                            text = pingText,
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = "当前节点：$hgemeHost",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showHgemeCredDialog = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "账号密码",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (hgemeHasCreds) "已保存 ›" else "去设置 ›",
                            color = if (hgemeHasCreds) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (hgemeHasCreds) {
                            val userLabel = hgemeSavedUser.ifBlank { "已加密保存" }
                            "已保存账号：$userLabel · 换节点登录页自动填入"
                        } else {
                            "本机加密保存，切换节点打开登录页时自动填入"
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PreferenceGroup("蜜柑计划") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingPortal = "mikan" }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("镜像域名", color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("番剧封面墙 ›", color = MiuixTheme.colorScheme.primary, fontSize = 12.sp)
                    }
                    Text(mikanBaseUrl, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            PreferenceGroup("磁力搜索内置站点（可点击修改镜像域名）") {
                sources.filter { it.builtIn }.forEach { src ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingSource = src }
                            .padding(horizontal = Space.md, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(src.name, color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(
                                text = if (src.enabled) "已启用" else "已停用",
                                color = if (src.enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                            )
                        }
                        Text(src.baseUrl, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            val customs = sources.filter { !it.builtIn }
            if (customs.isNotEmpty()) {
                PreferenceGroup("自定义站点") {
                    customs.forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingSource = src }
                                .padding(horizontal = Space.md, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(src.name, color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    src.searchUrlTemplate.ifBlank { src.baseUrl },
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                "删除",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 12.5.sp,
                                modifier = Modifier
                                    .clickable { ResourceSourcePrefs.deleteCustomSource(src.id) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "添加自定义站源",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = { addingCustom = true },
                )
                TextButton(
                    text = "恢复默认域名",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = { ResourceSourcePrefs.resetBuiltIns() },
                )
            }

            Text(
                text = "说明：初版仅内置常规/动漫公共站点（未内置成人索引站）。若部分站点在当前网络不可达或触发 Cloudflare / 人机验证，可点击对应站点更换镜像域名，或使用搜索页的「浏览器」。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = Space.md),
            )
            Spacer(Modifier.height(Space.md))
            }
        }

        if (sourceToast.isNotEmpty()) {
            PageMessage(
                message = sourceToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp),
            )
        }
    }

    if (lumenPickerSlotIndex >= 0) {
        val slotIdx = lumenPickerSlotIndex
        CloudFolderPickerSheet(
            title = if (slotIdx == 0) "选择光影阁默认保存目录" else "选择光影阁保存目录 ${slotIdx + 1}",
            confirmText = if (slotIdx == 0) "设为默认目录" else "设为目录 ${slotIdx + 1}",
            backend = AppGraph.cloud123Files,
            onDismiss = { lumenPickerSlotIndex = -1 },
            onPick = { id, name ->
                sourceToast = saveLumenFolderSlotChecked(slotIdx, id, name)
            },
        )
    }

    if (showLumenAccountDialog) {
        LumenAccountSiteDialog(
            loggedIn = lumenHasCreds,
            busy = lumenAccountBusy,
            errorText = lumenAccountError,
            onDismiss = {
                showLumenAccountDialog = false
                lumenAccountError = ""
            },
            onSave = { newUrl, newPass ->
                lumenAccountError = ""
                if (newPass.isNotBlank()) {
                    lumenAccountBusy = true
                    scope.launch {
                        runCatching { LumenApi.login(newPass, newUrl) }
                            .onSuccess {
                                lumenAccountBusy = false
                                LumenApi.clearMemoryCache(context)
                                showLumenAccountDialog = false
                                sourceToast = if (lumenHasCreds) "已更新光影阁口令" else "已登录光影阁"
                            }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                lumenAccountBusy = false
                                lumenAccountError = err.message ?: "登录失败，请检查站点地址与访问口令"
                            }
                    }
                } else {
                    LumenCredentialStore.saveBaseUrl(newUrl)
                    showLumenAccountDialog = false
                    sourceToast = "已保存光影阁站点地址"
                }
            },
            onLogout = {
                lumenAccountBusy = true
                lumenAccountError = ""
                scope.launch {
                    runCatching {
                        LumenApi.logout()
                        LumenApi.clearMemoryCache(context)
                    }
                    lumenAccountBusy = false
                    showLumenAccountDialog = false
                    sourceToast = "已清除光影阁口令与登录态"
                }
            },
        )
    }

    if (showHgemeSpeedDialog) {
        HgemeSpeedTestDialog(
            activeBase = hgemeBaseUrl,
            speedTesting = hgemeSpeedTesting,
            speedResults = hgemeSpeedResults,
            onRetest = { HgemeSpeedState.start(scope) },
            onSelectNode = { url ->
                ResourceSourcePrefs.saveHgemeBaseUrl(url)
                showHgemeSpeedDialog = false
                val pickedHost = runCatching { Uri.parse(url).host }.getOrNull().orEmpty().ifBlank { url }
                sourceToast = "已切换观影节点：$pickedHost"
            },
            onDismiss = { showHgemeSpeedDialog = false },
            onCustomDomain = {
                showHgemeSpeedDialog = false
                editingPortal = "hgeme"
            },
        )
    }

    if (showHgemeCredDialog) {
        HgemeAccountCredentialDialog(
            onDismiss = { showHgemeCredDialog = false },
            onSaved = {
                showHgemeCredDialog = false
                sourceToast = "已保存观影账号密码，登录页将自动填入"
            },
            onCleared = {
                showHgemeCredDialog = false
                sourceToast = "已清除观影账号密码"
            },
            onError = { msg -> sourceToast = msg },
        )
    }

    val portal = editingPortal
    if (portal != null) {
        val isMikan = portal == "mikan"
        val presets = if (isMikan) ResourceSourcePrefs.MIKAN_MIRRORS else ResourceSourcePrefs.HGEME_MIRRORS
        var url by remember(portal) { mutableStateOf(if (isMikan) mikanBaseUrl else hgemeBaseUrl) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = if (isMikan) "蜜柑计划域名设置" else "观影默认节点设置",
            onDismissRequest = { editingPortal = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = "https://...",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("快捷节点", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.5.sp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEach { (label, presetUrl) ->
                            ToolbarPill(label.substringBefore(" ("), enabled = true) { url = presetUrl }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { editingPortal = null }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "保存",
                        enabled = isValidHttpUrl,
                        onClick = {
                            if (isMikan) ResourceSourcePrefs.saveMikanBaseUrl(trimmedUrl)
                            else ResourceSourcePrefs.saveHgemeBaseUrl(trimmedUrl)
                            editingPortal = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    val editing = editingSource
    if (editing != null) {
        var url by remember(editing.id) { mutableStateOf(if (editing.builtIn) editing.baseUrl else editing.searchUrlTemplate.ifBlank { editing.baseUrl }) }
        var enabled by remember(editing.id) { mutableStateOf(editing.enabled) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "编辑站源：${editing.name}",
            onDismissRequest = { editingSource = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                SwitchPreference(
                    title = "启用该站点",
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (editing.builtIn) "站点域名（镜像地址）" else "搜索 URL 模板（含 {q} 或 {query}）",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                    )
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        label = "https://...",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isValidHttpUrl && trimmedUrl.isNotEmpty()) {
                        Text(
                            "地址必须以 http:// 或 https:// 开头",
                            color = MiuixTheme.colorScheme.error,
                            fontSize = 11.sp,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { editingSource = null }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "保存",
                        enabled = isValidHttpUrl,
                        onClick = {
                            if (editing.builtIn) {
                                ResourceSourcePrefs.updateBuiltIn(editing.id, trimmedUrl, enabled)
                            } else {
                                val hasPlaceholder = "{q}" in trimmedUrl || "{query}" in trimmedUrl
                                val parsedBase = runCatching {
                                    val u = Uri.parse(trimmedUrl)
                                    if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                                        "${u.scheme}://${u.host}"
                                    } else {
                                        trimmedUrl.substringBefore('?').trimEnd('/')
                                    }
                                }.getOrDefault(trimmedUrl.substringBefore('?').trimEnd('/'))
                                ResourceSourcePrefs.saveCustomSource(
                                    editing.copy(
                                        baseUrl = parsedBase,
                                        searchUrlTemplate = if (hasPlaceholder) trimmedUrl else "",
                                        enabled = enabled,
                                    ),
                                )
                            }
                            editingSource = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (addingCustom) {
        var name by remember { mutableStateOf("") }
        var template by remember { mutableStateOf("") }
        var isRss by remember { mutableStateOf(false) }
        OverlayDialog(
            show = true,
            title = "添加自定义站源",
            onDismissRequest = { addingCustom = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("站点名称", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    TextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "例如：我的 RSS 站",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("搜索地址模板（支持 {q} 和 {page}）", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    TextField(
                        value = template,
                        onValueChange = { template = it },
                        label = "https://example.com/search?q={q}&page={page}",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OverlayDropdownPreference(
                    title = "解析格式",
                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
                    items = listOf("HTML 网页（提取磁力/Hash）", "RSS XML（解析 enclosure/infoHash）"),
                    selectedIndex = if (isRss) 1 else 0,
                    onSelectedIndexChange = { isRss = it == 1 },
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { addingCustom = false }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "添加",
                        enabled = name.isNotBlank() && (
                            template.trim().startsWith("http://", ignoreCase = true) ||
                                template.trim().startsWith("https://", ignoreCase = true)
                            ),
                        onClick = {
                            val cleanTpl = template.trim()
                            val cleanBase = runCatching {
                                val u = Uri.parse(cleanTpl)
                                "${u.scheme}://${u.host}"
                            }.getOrDefault(cleanTpl)
                            ResourceSourcePrefs.saveCustomSource(
                                ResourceSource(
                                    id = "custom-${UUID.randomUUID().toString().take(8)}",
                                    name = name.trim(),
                                    baseUrl = cleanBase,
                                    parser = if (isRss) ResourceSiteParser.GENERIC_RSS else ResourceSiteParser.GENERIC_HTML,
                                    enabled = true,
                                    builtIn = false,
                                    searchUrlTemplate = cleanTpl,
                                ),
                            )
                            addingCustom = false
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
