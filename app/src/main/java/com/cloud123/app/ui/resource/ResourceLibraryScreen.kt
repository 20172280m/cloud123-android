package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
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
import com.cloud123.app.data.BatchSiteStatus
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogCollection
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtSourcePlugin
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.data.HgemeItem
import com.cloud123.app.data.LumenApi
import com.cloud123.app.data.LumenItem
import com.cloud123.app.data.LumenTransferManager
import com.cloud123.app.data.MikanBangumi
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.data.ResourceSizeFilter
import com.cloud123.app.data.ResourceSortMode
import com.cloud123.app.data.ResourceTimeFilter
import com.cloud123.app.data.ResourceVerificationRequiredException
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
    MAGNET("magnet", "磁力搜索"),
    EXT_CATALOG("ext_catalog", "扩展片库");

    companion object {
        fun fromId(id: String): ResourceSectionTab =
            entries.firstOrNull { it.id == id } ?: MIKAN
    }
}

/**
 * 在线资源库（底栏一级 Tab「资源库」）：
 * - 顶部横向板块切换：蜜柑计划（封面海报墙/番剧搜索/详情字幕组）、hgeme（原生海报墙/磁力/网盘 + 网页登录）、磁力搜索（多站聚合）；
 * - 资源库磁力按已保存的策略播放，手动转存仍可单独选盘和目录。
 */
private const val ALL_SOURCES_ID = "__all__"

// 类 iOS/MIUI 导航推入曲线：起步响应利落，收尾柔和缓冲，避免生硬急停
private val DetailEasePush = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private const val DETAIL_ENTER_MS = 420
private const val DETAIL_EXIT_MS = 360

private val detailEnterTransition =
    slideInHorizontally(
        animationSpec = tween(durationMillis = DETAIL_ENTER_MS, easing = DetailEasePush),
        initialOffsetX = { fullWidth -> fullWidth },
    )

private val detailExitTransition =
    slideOutHorizontally(
        animationSpec = tween(durationMillis = DETAIL_EXIT_MS, easing = DetailEasePush),
        targetOffsetX = { fullWidth -> fullWidth },
    )

internal sealed interface ExtOverlayEntry {
    val key: String

    data class Detail(val item: ExtCatalogItem) : ExtOverlayEntry {
        override val key: String = "d:${item.detailUrl.ifBlank { item.storageKey }}"
    }

    data class Actor(val actor: ExtCatalogActor, val referer: String) : ExtOverlayEntry {
        override val key: String = "a:${actor.storageKey}"
    }

    data class Collection(val collection: ExtCatalogCollection) : ExtOverlayEntry {
        override val key: String = "c:${collection.storageKey}"
    }
}

/**
 * 资源库进程内会话状态：资源库内容与当前激活网盘无关，在其他页面切换网盘导致
 * AccountDataGate 重建 MainScreen 后，恢复原先的详情栈、磁力搜索结果与板块位置。
 */
internal object ResourceLibrarySessionState {
    var detailBangumi: MikanBangumi? = null
    var detailHgeme: HgemeItem? = null
    var detailLumen: LumenItem? = null
    var extOverlayStack: List<ExtOverlayEntry> = emptyList()
    var extCatalogReloadSignal: Int = 0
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
        detailBangumi = null
        detailHgeme = null
        detailLumen = null
        extOverlayStack = emptyList()
        extCatalogReloadSignal = 0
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

private data class ExtOverlayFrame(
    val entry: ExtOverlayEntry,
    val depth: Int,
)

private const val RESOURCE_TOAST_MS = 1100L

@Composable
private fun CompactToastPill(
    message: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(Color(0xE01F2329))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(Radius.pill))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.detailOverlaySurface(background: Color): Modifier = this
    .fillMaxSize()
    .drawBehind {
        val shadowWidth = 18.dp.toPx()
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                startX = -shadowWidth,
                endX = 0f,
            ),
            topLeft = Offset(-shadowWidth, 0f),
            size = Size(shadowWidth, size.height),
        )
    }
    .background(background)

@Composable
fun ResourceLibraryScreen(
    bottomClearance: Dp = 0.dp,
    onOpenTransfer: (CloudProvider) -> Unit = {},
    onMagnetPlayback: (ResourceSearchItem, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val sourceRevision = ResourceSourcePrefs.revision
    val mikanBaseUrl = remember(sourceRevision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    val hgemeBaseUrl = remember(sourceRevision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    val extCatalogEnabled = remember(sourceRevision) { ResourceSourcePrefs.isExtCatalogEnabled() }
    val extCatalogName = remember(sourceRevision) { ResourceSourcePrefs.loadExtCatalogName() }
    val extCatalogBaseUrl = remember(sourceRevision) { ResourceSourcePrefs.loadExtCatalogBaseUrl() }
    val visibleTabs = remember(extCatalogEnabled) {
        if (extCatalogEnabled) ResourceSectionTab.entries
        else ResourceSectionTab.entries.filterNot { it == ResourceSectionTab.EXT_CATALOG }
    }
    val sources = remember(sourceRevision) { ResourceSourcePrefs.loadEnabled() }
    var activeSection by remember {
        val saved = ResourceSectionTab.fromId(ResourceSourcePrefs.loadSelectedSectionId())
        mutableStateOf(if (saved == ResourceSectionTab.EXT_CATALOG && !extCatalogEnabled) ResourceSectionTab.MIKAN else saved)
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

    var query by remember { mutableStateOf(ResourceLibrarySessionState.query) }
    var batchMode by remember { mutableStateOf(ResourceLibrarySessionState.batchMode) }
    var batchKeywordsText by remember { mutableStateOf(ResourceLibrarySessionState.batchKeywordsText) }
    var batchSelectedSourceIds by remember(sourceRevision) {
        mutableStateOf(sources.map { it.id }.toSet())
    }
    var menuOpen by remember { mutableStateOf(false) }
    var showSourceSettings by remember { mutableStateOf(false) }
    var openPluginImportSignal by remember { mutableIntStateOf(0) }
    var detailBangumi by remember { mutableStateOf(ResourceLibrarySessionState.detailBangumi) }
    var detailHgeme by remember { mutableStateOf(ResourceLibrarySessionState.detailHgeme) }
    var detailLumen by remember { mutableStateOf(ResourceLibrarySessionState.detailLumen) }
    var extOverlayStack by remember {
        mutableStateOf(if (extCatalogEnabled) ResourceLibrarySessionState.extOverlayStack else emptyList())
    }
    LaunchedEffect(extCatalogEnabled) {
        if (!extCatalogEnabled) {
            extOverlayStack = emptyList()
            ResourceLibrarySessionState.extOverlayStack = emptyList()
            ExtCatalogSessionCache.clear()
            extDetailPageCache.evictAll()
            if (activeSection == ResourceSectionTab.EXT_CATALOG) {
                activeSection = ResourceSectionTab.MIKAN
                ResourceSourcePrefs.saveSelectedSectionId(ResourceSectionTab.MIKAN.id)
            }
        }
    }
    var extCatalogReloadSignal by remember { mutableIntStateOf(ResourceLibrarySessionState.extCatalogReloadSignal) }
    var extCatalogPendingSearch by remember { mutableStateOf("") }
    var openHgemeWebSignal by remember { mutableIntStateOf(0) }
    var verifyTarget by remember { mutableStateOf<Pair<ResourceSource, String>?>(null) }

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
    var page by remember { mutableIntStateOf(ResourceLibrarySessionState.page) }
    var hasNext by remember { mutableStateOf(ResourceLibrarySessionState.hasNext) }
    var searchedOnce by remember { mutableStateOf(ResourceLibrarySessionState.searchedOnce) }
    var pageUrl by remember { mutableStateOf(ResourceLibrarySessionState.pageUrl) }
    var items by remember { mutableStateOf(ResourceLibrarySessionState.items) }
    var sortMode by remember { mutableStateOf(ResourceLibrarySessionState.sortMode) }
    var timeFilter by remember { mutableStateOf(ResourceLibrarySessionState.timeFilter) }
    var sizeFilter by remember { mutableStateOf(ResourceLibrarySessionState.sizeFilter) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var timeMenuOpen by remember { mutableStateOf(false) }
    var sizeMenuOpen by remember { mutableStateOf(false) }
    val displayedItems = remember(items, sortMode, sizeFilter, timeFilter) {
        ResourceSearchService.applyFiltersAndSort(items, sortMode, sizeFilter, timeFilter)
    }
    var batchStatuses by remember { mutableStateOf(ResourceLibrarySessionState.batchStatuses) }
    var needsVerifySource by remember { mutableStateOf<ResourceSource?>(null) }
    var needsVerifyUrl by remember { mutableStateOf("") }
    var warningText by remember { mutableStateOf(ResourceLibrarySessionState.warningText) }
    var errorText by remember { mutableStateOf(ResourceLibrarySessionState.errorText) }

    SideEffect {
        ResourceLibrarySessionState.detailBangumi = detailBangumi
        ResourceLibrarySessionState.detailHgeme = detailHgeme
        ResourceLibrarySessionState.detailLumen = detailLumen
        ResourceLibrarySessionState.extOverlayStack = extOverlayStack
        ResourceLibrarySessionState.extCatalogReloadSignal = extCatalogReloadSignal
        ResourceLibrarySessionState.query = query
        ResourceLibrarySessionState.batchMode = batchMode
        ResourceLibrarySessionState.batchKeywordsText = batchKeywordsText
        ResourceLibrarySessionState.page = page
        ResourceLibrarySessionState.hasNext = hasNext
        ResourceLibrarySessionState.searchedOnce = searchedOnce
        ResourceLibrarySessionState.pageUrl = pageUrl
        ResourceLibrarySessionState.items = items
        ResourceLibrarySessionState.batchStatuses = batchStatuses
        ResourceLibrarySessionState.sortMode = sortMode
        ResourceLibrarySessionState.timeFilter = timeFilter
        ResourceLibrarySessionState.sizeFilter = sizeFilter
        ResourceLibrarySessionState.warningText = warningText
        ResourceLibrarySessionState.errorText = errorText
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
                errorText = verify.message ?: ResourceSearchService.ANTI_BOT_MESSAGE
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
                    ResourceSearchService.extractInfoHash(it.magnet)
                        ?: it.magnet.trim().lowercase().takeIf { m -> m.isNotEmpty() }
                }.toHashSet()
                val added = res.items.filter { item ->
                    val k = ResourceSearchService.extractInfoHash(item.magnet)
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

    val openDetail = detailBangumi
    val hgemeOverlayActive = activeSection == ResourceSectionTab.HGEME &&
        !showSourceSettings && openDetail == null && detailHgeme == null && detailLumen == null && extOverlayStack.isEmpty()
    val switcherBar: @Composable () -> Unit = {}
    val openHgemeDetail = detailHgeme
    val openLumenDetail = detailLumen
    val openExtFrame = extOverlayStack.lastOrNull()?.let { ExtOverlayFrame(it, extOverlayStack.size) }
    val anyDetailOpen = showSourceSettings || openDetail != null || openHgemeDetail != null || openLumenDetail != null || openExtFrame != null
    val transitionDurationMs = if (anyDetailOpen) DETAIL_ENTER_MS else DETAIL_EXIT_MS
    val listOffsetFraction by animateFloatAsState(
        targetValue = if (anyDetailOpen) -0.22f else 0f,
        animationSpec = tween(durationMillis = transitionDurationMs, easing = DetailEasePush),
        label = "resourceListOffset",
    )
    val listScale by animateFloatAsState(
        targetValue = if (anyDetailOpen) 0.985f else 1f,
        animationSpec = tween(durationMillis = transitionDurationMs, easing = DetailEasePush),
        label = "resourceListScale",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (anyDetailOpen) 0.24f else 0f,
        animationSpec = tween(durationMillis = transitionDurationMs, easing = DetailEasePush),
        label = "resourceListScrim",
    )
    var cachedMikanDetail by remember { mutableStateOf<MikanBangumi?>(null) }
    var cachedHgemeDetail by remember { mutableStateOf<HgemeItem?>(null) }
    var cachedLumenDetail by remember { mutableStateOf<LumenItem?>(null) }
    var cachedExtFrame by remember { mutableStateOf<ExtOverlayFrame?>(null) }
    if (openDetail != null) cachedMikanDetail = openDetail
    if (openHgemeDetail != null) cachedHgemeDetail = openHgemeDetail
    if (openLumenDetail != null) cachedLumenDetail = openLumenDetail
    if (openExtFrame != null) cachedExtFrame = openExtFrame

    val overlayBg = MiuixTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(overlayBg)) {
        PageScaffold(
            title = "资源库",
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = size.width * listOffsetFraction
                    scaleX = listScale
                    scaleY = listScale
                },
            showTitle = false,
            compact = true,
        ) {
            // 顶部单行合并板块切换器与紧凑设置按钮，消除多余空白顶栏并对齐下方操作图标右缘
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.md, end = Space.sm, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ResourceSectionSwitcher(
                    active = activeSection,
                    tabs = visibleTabs,
                    extCatalogLabel = extCatalogName,
                    modifier = Modifier.weight(1f),
                    pillHeight = 32.dp,
                    onSelect = { tab ->
                        activeSection = tab
                        ResourceSourcePrefs.saveSelectedSectionId(tab.id)
                    },
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { showSourceSettings = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.settings,
                        contentDescription = "站源设置",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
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
                        HgemeSection(
                            initialUrl = hgemeBaseUrl,
                            bottomClearance = bottomClearance,
                            isActive = hgemeOverlayActive,
                            openWebSignal = openHgemeWebSignal,
                            // WebView 也会拦截页面自动跳转，保留手动确认，避免未经点击创建任务。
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
                                onPickItem = ::pickMagnet,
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
                    }
                    ResourceSectionTab.EXT_CATALOG -> {
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                            val activePluginName = remember(sourceRevision) {
                                ExtSourcePluginEngine.activeOrNull()?.name?.takeIf { it.isNotBlank() }
                            }
                            ExtCatalogSection(
                                siteName = activePluginName ?: extCatalogName,
                                baseUrl = extCatalogBaseUrl,
                                bottomClearance = bottomClearance,
                                reloadSignal = extCatalogReloadSignal,
                                externalSearchQuery = extCatalogPendingSearch,
                                onConsumeExternalSearch = { extCatalogPendingSearch = "" },
                                headerContent = switcherBar,
                                onOpenSettings = { showSourceSettings = true },
                                onOpenImportPlugin = {
                                    openPluginImportSignal += 1
                                    showSourceSettings = true
                                },
                                onOpenDetail = { extOverlayStack = listOf(ExtOverlayEntry.Detail(it)) },
                                onOpenActor = { actor, ref -> extOverlayStack = listOf(ExtOverlayEntry.Actor(actor, ref)) },
                                onOpenGlobalMagnetSearch = { kw ->
                                    query = kw
                                    activeSection = ResourceSectionTab.MAGNET
                                    ResourceSourcePrefs.saveSelectedSectionId(ResourceSectionTab.MAGNET.id)
                                },
                                onVerifySite = { url ->
                                    verifyTarget = ResourceSource(
                                        id = "ext_catalog",
                                        name = extCatalogName,
                                        baseUrl = extCatalogBaseUrl,
                                        parser = ResourceSiteParser.GENERIC_HTML,
                                    ) to url
                                },
                                onShowToast = { toast = it },
                            )
                        }
                    }
                }
            }
        }
        if (scrimAlpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha)),
            )
        }
        AnimatedVisibility(
            visible = showSourceSettings,
            enter = detailEnterTransition,
            exit = detailExitTransition,
        ) {
            Box(Modifier.detailOverlaySurface(overlayBg)) {
                ResourceSourcesScreen(
                    bottomClearance = bottomClearance,
                    onClose = { showSourceSettings = false },
                    openPluginImportSignal = openPluginImportSignal,
                )
            }
        }
        AnimatedVisibility(
            visible = !showSourceSettings && openDetail != null,
            enter = detailEnterTransition,
            exit = detailExitTransition,
        ) {
            cachedMikanDetail?.let { mikan ->
                Box(Modifier.detailOverlaySurface(overlayBg)) {
                    MikanDetailScreen(
                        baseUrl = mikanBaseUrl,
                        bangumi = mikan,
                        bottomClearance = bottomClearance,
                        onClose = { detailBangumi = null },
                        onPickItem = ::pickMagnet,
                        onShowToast = { toast = it },
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = !showSourceSettings && openDetail == null && openHgemeDetail != null,
            enter = detailEnterTransition,
            exit = detailExitTransition,
        ) {
            cachedHgemeDetail?.let { hg ->
                Box(Modifier.detailOverlaySurface(overlayBg)) {
                    HgemeDetailScreen(
                        baseUrl = hgemeBaseUrl,
                        item = hg,
                        bottomClearance = bottomClearance,
                        onClose = { detailHgeme = null },
                        onPickItem = ::pickMagnet,
                        onShowToast = { toast = it },
                        onRequireLogin = {
                            detailHgeme = null
                            openHgemeWebSignal += 1
                        },
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = !showSourceSettings && openDetail == null && openHgemeDetail == null && openLumenDetail != null,
            enter = detailEnterTransition,
            exit = detailExitTransition,
        ) {
            cachedLumenDetail?.let { lm ->
                Box(Modifier.detailOverlaySurface(overlayBg)) {
                    LumenDetailScreen(
                        item = lm,
                        bottomClearance = bottomClearance,
                        onClose = { detailLumen = null },
                        onOpenShareLink = { link ->
                            detailLumen = null
                            SharedLinkInbox.offer(link)
                        },
                        onShowToast = { toast = it },
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = !showSourceSettings && openDetail == null && openHgemeDetail == null && openLumenDetail == null && openExtFrame != null,
            enter = detailEnterTransition,
            exit = detailExitTransition,
        ) {
            cachedExtFrame?.let { currentFrame ->
                Box(Modifier.detailOverlaySurface(overlayBg)) {
                    AnimatedContent(
                        targetState = currentFrame,
                        contentKey = { "${it.depth}:${it.entry.key}" },
                        transitionSpec = {
                            val pushing = targetState.depth >= initialState.depth
                            if (pushing) {
                                ContentTransform(
                                    targetContentEnter = slideInHorizontally(
                                        tween(DETAIL_ENTER_MS, easing = DetailEasePush),
                                    ) { it },
                                    initialContentExit = slideOutHorizontally(
                                        tween(DETAIL_EXIT_MS, easing = DetailEasePush),
                                    ) { -(it * 0.22f).toInt() },
                                    targetContentZIndex = 1f,
                                )
                            } else {
                                ContentTransform(
                                    targetContentEnter = slideInHorizontally(
                                        tween(DETAIL_EXIT_MS, easing = DetailEasePush),
                                    ) { -(it * 0.22f).toInt() },
                                    initialContentExit = slideOutHorizontally(
                                        tween(DETAIL_EXIT_MS, easing = DetailEasePush),
                                    ) { it },
                                    targetContentZIndex = 0f,
                                )
                            }
                        },
                        label = "extOverlaySwitch",
                    ) { frame ->
                        val overlayExtName = remember(sourceRevision) {
                            ExtSourcePluginEngine.activeOrNull()?.name?.takeIf { it.isNotBlank() } ?: extCatalogName
                        }
                        val overlayExtBaseUrl = remember(sourceRevision) {
                            ExtSourcePluginEngine.activeOrNull()?.baseUrl?.takeIf { it.isNotBlank() } ?: extCatalogBaseUrl
                        }
                        when (val entry = frame.entry) {
                            is ExtOverlayEntry.Detail -> ExtCatalogDetailScreen(
                                siteName = overlayExtName,
                                baseUrl = overlayExtBaseUrl,
                                item = entry.item,
                                bottomClearance = bottomClearance,
                                reloadSignal = extCatalogReloadSignal,
                                onClose = {
                                    extOverlayStack = if (extOverlayStack.size > 1) {
                                        extOverlayStack.dropLast(1)
                                    } else {
                                        emptyList()
                                    }
                                },
                                onPickItem = ::pickMagnet,
                                onManualSave = { pendingSaveItem = it },
                                onOpenRelated = { rel ->
                                    extOverlayStack = extOverlayStack + ExtOverlayEntry.Detail(rel)
                                },
                                onOpenActor = { actor, referer ->
                                    extOverlayStack = extOverlayStack + ExtOverlayEntry.Actor(actor, referer)
                                },
                                onOpenCollection = { collection ->
                                    extOverlayStack = extOverlayStack + ExtOverlayEntry.Collection(collection)
                                },
                                onSearchKeyword = { kw ->
                                    extOverlayStack = emptyList()
                                    extCatalogPendingSearch = kw
                                },
                                onVerifySite = { url ->
                                    verifyTarget = ResourceSource(
                                        id = "ext_catalog",
                                        name = overlayExtName,
                                        baseUrl = overlayExtBaseUrl,
                                        parser = ResourceSiteParser.GENERIC_HTML,
                                    ) to url
                                },
                                onShowToast = { toast = it },
                            )
                            is ExtOverlayEntry.Actor -> ExtCatalogActorScreen(
                                siteName = overlayExtName,
                                baseUrl = overlayExtBaseUrl,
                                actor = entry.actor,
                                initialReferer = entry.referer,
                                bottomClearance = bottomClearance,
                                reloadSignal = extCatalogReloadSignal,
                                onClose = {
                                    extOverlayStack = if (extOverlayStack.size > 1) {
                                        extOverlayStack.dropLast(1)
                                    } else {
                                        emptyList()
                                    }
                                },
                                onOpenDetail = { work ->
                                    extOverlayStack = extOverlayStack + ExtOverlayEntry.Detail(work)
                                },
                                onVerifySite = { url ->
                                    verifyTarget = ResourceSource(
                                        id = "ext_catalog",
                                        name = overlayExtName,
                                        baseUrl = overlayExtBaseUrl,
                                        parser = ResourceSiteParser.GENERIC_HTML,
                                    ) to url
                                },
                                onShowToast = { toast = it },
                            )
                            is ExtOverlayEntry.Collection -> ExtCatalogCollectionScreen(
                                siteName = overlayExtName,
                                baseUrl = overlayExtBaseUrl,
                                collection = entry.collection,
                                bottomClearance = bottomClearance,
                                reloadSignal = extCatalogReloadSignal,
                                onClose = {
                                    extOverlayStack = if (extOverlayStack.size > 1) {
                                        extOverlayStack.dropLast(1)
                                    } else {
                                        emptyList()
                                    }
                                },
                                onOpenDetail = { work ->
                                    extOverlayStack = extOverlayStack + ExtOverlayEntry.Detail(work)
                                },
                                onVerifySite = { url ->
                                    verifyTarget = ResourceSource(
                                        id = "ext_catalog",
                                        name = overlayExtName,
                                        baseUrl = overlayExtBaseUrl,
                                        parser = ResourceSiteParser.GENERIC_HTML,
                                    ) to url
                                },
                                onShowToast = { toast = it },
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = toast.isNotBlank() && (anyDetailOpen || activeSection != ResourceSectionTab.MAGNET),
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = Space.md, end = Space.md, bottom = bottomClearance + 14.dp),
        ) {
            CompactToastPill(message = lastShownToast)
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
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

    val activeVerify = verifyTarget
    if (activeVerify != null) {
        val (vSource, vUrl) = activeVerify
        BackHandler { verifyTarget = null }
        ResourceVerifyWebViewOverlay(
            source = vSource,
            verifyUrl = vUrl,
            onDismiss = { verifyTarget = null },
            onVerified = { saved ->
                if (saved) {
                    if (vSource.id == "ext_catalog") {
                        extCatalogReloadSignal += 1
                    } else if (batchMode || isAllSourcesSelected) {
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
internal fun ResourceSectionSwitcher(
    active: ResourceSectionTab,
    tabs: List<ResourceSectionTab> = ResourceSectionTab.entries,
    extCatalogLabel: String = "扩展片库",
    modifier: Modifier = Modifier.padding(horizontal = Space.md, vertical = 2.dp),
    pillHeight: Dp = 34.dp,
    onSelect: (ResourceSectionTab) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        tabs.forEach { tab ->
            val selected = tab == active
            val label = if (tab == ResourceSectionTab.EXT_CATALOG) extCatalogLabel.ifBlank { tab.label } else tab.label
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(if (selected) MiuixTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onSelect(tab) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = if (tabs.size >= 5) 11.5.sp else 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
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

@Composable
internal fun ToolbarPill(
    text: String,
    enabled: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = when {
            selected -> MiuixTheme.colorScheme.primary
            enabled -> MiuixTheme.colorScheme.onSurface
            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
        },
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(
                if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
            )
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
internal fun ResourceSourcesScreen(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
    openPluginImportSignal: Int = 0,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val sources = remember(revision) { ResourceSourcePrefs.loadAll() }
    val mikanBaseUrl = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    val hgemeBaseUrl = remember(revision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    val whatsLinkBaseUrl = remember(revision) { ResourceSourcePrefs.loadWhatsLinkBaseUrl() }
    val extCatalogEnabled = remember(revision) { ResourceSourcePrefs.isExtCatalogEnabled() }
    val extCatalogName = remember(revision) { ResourceSourcePrefs.loadExtCatalogName() }
    val extCatalogBaseUrl = remember(revision) { ResourceSourcePrefs.loadExtCatalogBaseUrl() }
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
    var showMagnetSettings by remember { mutableStateOf(false) }
    var showEmbySettings by remember { mutableStateOf(false) }
    var showLumenAccountDialog by remember { mutableStateOf(false) }
    var lumenAccountBusy by remember { mutableStateOf(false) }
    var lumenAccountError by remember { mutableStateOf("") }
    var showHgemeSpeedDialog by remember { mutableStateOf(false) }
    var showHgemeCredDialog by remember { mutableStateOf(false) }
    var showWhatsLinkDialog by remember { mutableStateOf(false) }
    var showExtPluginDialog by remember { mutableStateOf(false) }
    LaunchedEffect(openPluginImportSignal) {
        if (openPluginImportSignal > 0) showExtPluginDialog = true
    }
    var lumenPickerSlotIndex by remember { mutableIntStateOf(-1) }
    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    if (showMagnetSettings) {
        Box(Modifier.fillMaxSize().padding(bottom = bottomClearance)) {
            MagnetSettingsScreen(forPlayback = false, onClose = { showMagnetSettings = false }) {
                showMagnetSettings = false
                sourceToast = "磁力设置已保存"
            }
        }
        return
    }
    if (showEmbySettings) {
        com.cloud123.app.ui.settings.EmbySettingsScreen(onClose = { showEmbySettings = false })
        return
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "站源设置",
            onBack = onClose,
            compact = true,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
            actions = {
                PageIconButton(onClick = { addingCustom = true }) {
                    Icon(MiuixSymbols.add, "添加自定义站点")
                }
            },
        ) {
            MagnetSettingsEntry { showMagnetSettings = true }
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

            PreferenceGroup("扩展片库（默认关闭）") {
                val extAutoTranslate = remember(revision) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
                val extImageXorDecode = remember(revision) { ResourceSourcePrefs.isExtImageXorDecodeEnabled() }
                val extPluginRaw = remember(revision) { ResourceSourcePrefs.loadExtPluginJson() }
                val extPluginEnabled = remember(revision) { ResourceSourcePrefs.isExtPluginEnabled() }
                val extPlugin = remember(extPluginRaw) {
                    if (extPluginRaw.isBlank()) null
                    else runCatching { ExtSourcePluginEngine.parse(extPluginRaw) }.getOrNull()
                }
                SwitchPreference(
                    title = "启用扩展片库板块",
                    summary = "开启后在资源库顶部显示插件片库板块，站点参数全部由已导入插件提供",
                    checked = extCatalogEnabled,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtCatalogEnabled(it)
                        sourceToast = if (it) "已开启「$extCatalogName」板块" else "已关闭扩展片库板块"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showExtPluginDialog = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "数据源插件（站点参数由此导入）",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (extPlugin == null) "导入 ›" else "管理 ›",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = when {
                            extPlugin == null -> "未导入 · 导入后自动接管站点域名、接口、图床与解码"
                            extPluginEnabled -> "已启用 · ${extPlugin.summaryText}"
                            else -> "已停用 · ${extPlugin.summaryText}"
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
                SwitchPreference(
                    title = "自动翻译外文标题",
                    summary = "优先复用「AI 字幕」配置，未配置时回退免费翻译并本地缓存",
                    checked = extAutoTranslate,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtTitleAutoTranslate(it)
                        sourceToast = if (it) "已开启自动翻译外文标题" else "已关闭自动翻译外文标题"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                SwitchPreference(
                    title = "自动解码单字节混淆图片",
                    summary = "仅作用于扩展片库：返回非标准图片字节时按首字节 XOR 尝试解码",
                    checked = extImageXorDecode,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtImageXorDecodeEnabled(it)
                        sourceToast = if (it) "已开启单字节混淆图片解码" else "已关闭单字节混淆图片解码"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                if (extPlugin != null) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Space.md),
                        thickness = Control.hairline,
                        color = MiuixTheme.colorScheme.dividerLine,
                    )
                    Text(
                        text = buildString {
                            append("插件接口与图床已接管：")
                            append(extPlugin.baseUrl)
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = 6.dp),
                    )
                }
            }

            PreferenceGroup("磁力内容预览") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showWhatsLinkDialog = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "WhatsLink 接口",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text("编辑 ›", color = MiuixTheme.colorScheme.primary, fontSize = 12.sp)
                    }
                    Text(
                        whatsLinkBaseUrl,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = src.baseUrl,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (ResourceSourcePrefs.hasSiteVerification(src.baseUrl)) {
                                Text(
                                    text = "已保存验证 · 清除",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier
                                        .clickable {
                                            ResourceSourcePrefs.clearSiteVerification(src.baseUrl)
                                            sourceToast = "已清除 ${src.name} 验证缓存"
                                        }
                                        .padding(start = 8.dp),
                                )
                            }
                        }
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

        if (sourceToast.isNotEmpty()) {
            CompactToastPill(
                message = sourceToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = Space.md, end = Space.md, bottom = bottomClearance + 14.dp),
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

    if (showWhatsLinkDialog) {
        var url by remember { mutableStateOf(whatsLinkBaseUrl) }
        val trimmed = url.trim()
        val valid = trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "WhatsLink 预览接口",
            onDismissRequest = { showWhatsLinkDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    "用于在保存磁力弹窗中按需查询文件名、大小与预览截图",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                )
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = ResourceSourcePrefs.DEFAULT_WHATSLINK_URL,
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        "恢复默认",
                        onClick = {
                            ResourceSourcePrefs.saveWhatsLinkBaseUrl(ResourceSourcePrefs.DEFAULT_WHATSLINK_URL)
                            showWhatsLinkDialog = false
                            sourceToast = "已恢复默认 WhatsLink 接口"
                        },
                        colors = ButtonDefaults.textButtonColors(),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        "保存",
                        enabled = valid,
                        onClick = {
                            ResourceSourcePrefs.saveWhatsLinkBaseUrl(trimmed)
                            showWhatsLinkDialog = false
                            sourceToast = "已保存 WhatsLink 接口"
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showExtPluginDialog) {
        val savedRaw = remember(revision) { ResourceSourcePrefs.loadExtPluginJson() }
        val savedUrl = remember(revision) { ResourceSourcePrefs.loadExtPluginUrl() }
        val savedEnabled = remember(revision) { ResourceSourcePrefs.isExtPluginEnabled() }
        val savedPlugin = remember(savedRaw) {
            if (savedRaw.isBlank()) null
            else runCatching { ExtSourcePluginEngine.parse(savedRaw) }.getOrNull()
        }
        var importMode by remember { mutableIntStateOf(if (savedUrl.isNotBlank()) 1 else 0) }
        var jsonInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf(savedUrl) }
        var pluginBusy by remember { mutableStateOf(false) }
        var pluginError by remember { mutableStateOf("") }

        fun applyImportedPlugin(plugin: ExtSourcePlugin, sourceUrl: String) {
            ResourceSourcePrefs.saveExtPluginJson(plugin.rawJson)
            ResourceSourcePrefs.saveExtPluginUrl(sourceUrl)
            ResourceSourcePrefs.saveExtPluginEnabled(true)
            ResourceSourcePrefs.saveExtCatalogEnabled(true)
            ResourceSourcePrefs.saveExtCatalogName(plugin.name)
            ResourceSourcePrefs.saveExtCatalogBaseUrl(plugin.baseUrl)
            ResourceSourcePrefs.saveExtImageMirrorPrefix(plugin.image.mirrorPrefix)
            ResourceSourcePrefs.saveExtImageXorDecodeEnabled(plugin.image.xorDecode)
            showExtPluginDialog = false
            sourceToast = "已导入并启用「${plugin.name}」"
        }

        val docLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            pluginBusy = true
            pluginError = ""
            scope.launch {
                val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            com.cloud123.app.data.BoundedInput.read(
                                input,
                                ExtSourcePluginEngine.MAX_PLUGIN_BYTES.toLong(),
                            ) {}
                        } ?: error("无法读取所选文件")
                        ExtSourcePluginEngine.parse(bytes.toString(Charsets.UTF_8))
                    }
                }
                pluginBusy = false
                parsed.onSuccess { applyImportedPlugin(it, "") }
                    .onFailure { pluginError = it.message ?: "插件文件解析失败" }
            }
        }

        OverlayDialog(
            show = true,
            title = "数据源插件",
            onDismissRequest = { if (!pluginBusy) showExtPluginDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                if (savedPlugin != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.sm))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                savedPlugin.summaryText,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (savedEnabled) "已启用" else "已停用",
                                color = if (savedEnabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Text(
                            savedPlugin.baseUrl,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "端点：${savedPlugin.endpointCoverageLabel}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                if (savedEnabled) "停用" else "启用",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    ResourceSourcePrefs.saveExtPluginEnabled(!savedEnabled)
                                    sourceToast = if (!savedEnabled) "已启用插件" else "已停用插件，恢复网页模式"
                                },
                            )
                            if (savedUrl.isNotBlank()) {
                                Text(
                                    if (pluginBusy) "更新中…" else "更新订阅",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable(enabled = !pluginBusy) {
                                        pluginBusy = true
                                        pluginError = ""
                                        scope.launch {
                                            val res = runCatching { ExtSourcePluginEngine.fetchPluginFromUrl(savedUrl) }
                                            pluginBusy = false
                                            res.onSuccess { applyImportedPlugin(it, savedUrl) }
                                                .onFailure { pluginError = it.message ?: "更新订阅失败" }
                                        }
                                    },
                                )
                            }
                            Text(
                                "移除",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(enabled = !pluginBusy) {
                                    ResourceSourcePrefs.clearExtPlugin()
                                    sourceToast = "已移除数据源插件"
                                },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("粘贴 JSON", "订阅链接", "本地文件").forEachIndexed { idx, label ->
                        val selected = importMode == idx
                        Text(
                            text = label,
                            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(
                                    if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else MiuixTheme.colorScheme.secondaryContainer,
                                )
                                .clickable(enabled = !pluginBusy) {
                                    importMode = idx
                                    pluginError = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                when (importMode) {
                    0 -> TextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it; pluginError = "" },
                        label = "粘贴 schemaVersion=1 的 JSON 插件内容",
                        useLabelAsPlaceholder = true,
                        singleLine = false,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 108.dp, max = 180.dp),
                    )
                    1 -> TextField(
                        value = urlInput,
                        onValueChange = { urlInput = it; pluginError = "" },
                        label = "https://example.test/plugin.json",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else -> TextButton(
                        text = if (pluginBusy) "读取中…" else "选择本地 .json 插件文件",
                        enabled = !pluginBusy,
                        onClick = {
                            docLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (pluginError.isNotBlank()) {
                    Text(
                        text = pluginError,
                        color = MiuixTheme.colorScheme.error,
                        fontSize = 12.sp,
                    )
                }

                Text(
                    text = "复制空白插件模板",
                    color = MiuixTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable {
                            clipboard.setText(AnnotatedString(ExtSourcePluginEngine.TEMPLATE_JSON))
                            sourceToast = "已复制空白插件模板"
                        }
                        .padding(vertical = 2.dp),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        "关闭",
                        enabled = !pluginBusy,
                        onClick = { showExtPluginDialog = false },
                        colors = ButtonDefaults.textButtonColors(),
                        modifier = Modifier.weight(1f),
                    )
                    if (importMode != 2) {
                        TextButton(
                            if (pluginBusy) "导入中…" else "导入并启用",
                            enabled = !pluginBusy && (if (importMode == 0) jsonInput.isNotBlank() else urlInput.isNotBlank()),
                            onClick = {
                                pluginError = ""
                                if (importMode == 0) {
                                    runCatching { ExtSourcePluginEngine.parse(jsonInput) }
                                        .onSuccess { applyImportedPlugin(it, "") }
                                        .onFailure { pluginError = it.message ?: "插件 JSON 解析失败" }
                                } else {
                                    val cleanUrl = urlInput.trim()
                                    pluginBusy = true
                                    scope.launch {
                                        val res = runCatching { ExtSourcePluginEngine.fetchPluginFromUrl(cleanUrl) }
                                        pluginBusy = false
                                        res.onSuccess { applyImportedPlugin(it, cleanUrl) }
                                            .onFailure { pluginError = it.message ?: "拉取插件失败" }
                                    }
                                }
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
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
