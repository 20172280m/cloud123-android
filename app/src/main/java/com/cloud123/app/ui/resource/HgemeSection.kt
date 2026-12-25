package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.HgemeCredentialStore
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.HgemeApi
import com.cloud123.app.data.HgemeAuthRequiredException
import com.cloud123.app.data.HgemeBanner
import com.cloud123.app.data.HgemeHome
import com.cloud123.app.data.HgemeItem
import com.cloud123.app.data.HgemePingResult
import com.cloud123.app.data.HgemeSessionFetcher
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.sortHgemeSpeedNodes
import java.util.concurrent.atomic.AtomicInteger
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** hgeme 板块进程内轻量缓存：切离资源库或返回时保留首页/分类/搜索/测速状态，避免反复重载。 */
private object HgemeTabCache {
    var baseUrl: String = ""
    var homeData: HgemeHome? = null
    var category: String = "home"
    var listItems: List<HgemeItem> = emptyList()
    var listPage: Int = 1
    var listTotalPages: Int = 1
    var listSort: String = ""
    var listResFilter: String = ""
    var listQuality: String = ""
    var query: String = ""
    var inSearchMode: Boolean = false
    var searchResults: List<HgemeItem> = emptyList()
    var searchSort: String = ""
}

/** 观影镜像节点并发测速状态：主栏节点菜单与右上角「站源设置」共享同一份测速结果。 */
internal object HgemeSpeedState {
    private val seqCounter = AtomicInteger(0)
    private var activeJob: Job? = null

    var testing by mutableStateOf(false)
        private set
    var results by mutableStateOf<Map<String, HgemePingResult>>(emptyMap())
        private set

    fun start(scope: CoroutineScope) {
        activeJob?.cancel()
        val nodes = ResourceSourcePrefs.HGEME_MIRRORS.filterNot { HgemeApi.isNavBase(it.second) }
        if (nodes.isEmpty()) {
            testing = false
            return
        }
        val seq = seqCounter.incrementAndGet()
        testing = true
        results = emptyMap()
        activeJob = scope.launch {
            try {
                coroutineScope {
                    nodes.forEach { (_, url) ->
                        launch {
                            val res = try {
                                HgemeApi.ping(url)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (err: Exception) {
                                HgemePingResult(error = err.message ?: "测速失败")
                            }
                            if (seq == seqCounter.get()) {
                                results = results + (url to res)
                            }
                        }
                    }
                }
            } finally {
                if (seq == seqCounter.get()) {
                    testing = false
                }
            }
        }
    }
}

/**
 * 挂了站点（hgeme / xn--ykq321c.com 镜像节点）独立板块：
 * - 原生移植站点首页（轮播 + 分类海报墙）、电影/剧集/动漫列表、搜索与详情页；
 * - 详情页提供磁力资源（支持清晰度/关键词筛选，点击保存到 123 / 光鸭云盘）与网盘资源（复制/打开）；
 * - 登录与浏览器安全验证完全交给可见 WebView：登录一次后复用会话 Cookie 走原生接口，不做任何验证绕过。
 */
@Composable
internal fun HgemeSection(
    initialUrl: String,
    bottomClearance: Dp,
    isActive: Boolean = true,
    openWebSignal: Int = 0,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenDetail: (HgemeItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionController = remember { HgemeWebSessionController() }

    LaunchedEffect(context) {
        runCatching { HgemeApi.setRuntimeUserAgent(WebSettings.getDefaultUserAgent(context)) }
    }

    val cacheHit = remember {
        HgemeTabCache.homeData != null &&
            HgemeTabCache.baseUrl.trim().trimEnd('/').equals(initialUrl.trim().trimEnd('/'), ignoreCase = true)
    }

    var activeBase by remember { mutableStateOf(initialUrl) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var skipNextHomeFetch by remember { mutableStateOf(cacheHit) }

    var webVisible by remember { mutableStateOf(false) }
    var webStartUrl by remember { mutableStateOf(initialUrl) }
    var webLoadSeq by remember { mutableIntStateOf(0) }
    var webCurrentUrl by remember { mutableStateOf(initialUrl) }
    var webPageTitle by remember { mutableStateOf("") }
    var webProgress by remember { mutableIntStateOf(0) }
    var webCanGoBack by remember { mutableStateOf(false) }
    var webCanGoForward by remember { mutableStateOf(false) }
    var openWebOnAuth by remember { mutableStateOf(false) }
    var lastHandledOpenWebSignal by remember { mutableIntStateOf(openWebSignal) }

    var nodeMenuOpen by remember { mutableStateOf(false) }
    var homeData by remember { mutableStateOf(if (cacheHit) HgemeTabCache.homeData else null) }
    var homeLoading by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf("") }
    var authRequired by remember { mutableStateOf(false) }
    var diagnosticText by remember { mutableStateOf("") }

    var category by remember { mutableStateOf(if (cacheHit) HgemeTabCache.category else "home") }
    var listItems by remember { mutableStateOf(if (cacheHit) HgemeTabCache.listItems else emptyList()) }
    var listPage by remember { mutableIntStateOf(if (cacheHit) HgemeTabCache.listPage else 1) }
    var listTotalPages by remember { mutableIntStateOf(if (cacheHit) HgemeTabCache.listTotalPages else 1) }
    var listSort by remember { mutableStateOf(if (cacheHit) HgemeTabCache.listSort else "") }
    var listResFilter by remember { mutableStateOf(if (cacheHit) HgemeTabCache.listResFilter else "") }
    var listQuality by remember { mutableStateOf(if (cacheHit) HgemeTabCache.listQuality else "") }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf("") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var resMenuOpen by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var showJumpPageDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    var query by remember { mutableStateOf(if (cacheHit) HgemeTabCache.query else "") }
    var inSearchMode by remember { mutableStateOf(if (cacheHit) HgemeTabCache.inSearchMode else false) }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf(if (cacheHit) HgemeTabCache.searchResults else emptyList()) }
    var searchSort by remember { mutableStateOf(if (cacheHit) HgemeTabCache.searchSort else "") }
    var searchError by remember { mutableStateOf("") }

    var requestSeq by remember { mutableIntStateOf(0) }
    var searchSeq by remember { mutableIntStateOf(0) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var showSpeedDialog by remember { mutableStateOf(false) }
    val speedTesting = HgemeSpeedState.testing
    val speedResults = HgemeSpeedState.results
    val credRevision = HgemeCredentialStore.revision
    val savedCreds = remember(credRevision) { HgemeCredentialStore.loadCredentials() }
    val hasSavedCreds = savedCreds != null

    LaunchedEffect(
        activeBase, homeData, category, listItems, listPage, listTotalPages,
        listSort, listResFilter, listQuality, query, inSearchMode, searchResults, searchSort,
    ) {
        HgemeTabCache.baseUrl = activeBase
        HgemeTabCache.homeData = homeData
        HgemeTabCache.category = category
        HgemeTabCache.listItems = listItems
        HgemeTabCache.listPage = listPage
        HgemeTabCache.listTotalPages = listTotalPages
        HgemeTabCache.listSort = listSort
        HgemeTabCache.listResFilter = listResFilter
        HgemeTabCache.listQuality = listQuality
        HgemeTabCache.query = query
        HgemeTabCache.inSearchMode = inSearchMode
        HgemeTabCache.searchResults = searchResults
        HgemeTabCache.searchSort = searchSort
    }

    DisposableEffect(sessionController) {
        val fetcher = HgemeSessionFetcher { url, referer, maxBytes ->
            sessionController.fetchSameOrigin(url, referer, maxBytes)
        }
        HgemeApi.sessionFetcher = fetcher
        onDispose {
            loadJob?.cancel()
            searchJob?.cancel()
            if (HgemeApi.sessionFetcher === fetcher) {
                HgemeApi.sessionFetcher = null
            }
            sessionController.dispose()
        }
    }

    fun openExternal(url: String) {
        if (!url.startsWith("http", ignoreCase = true)) return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { onShowToast("未找到可用浏览器") }
    }

    fun sameBase(a: String, b: String): Boolean =
        a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

    fun resetContentStates() {
        homeData = null
        homeLoading = false
        homeError = ""
        authRequired = false
        category = "home"
        listItems = emptyList()
        listPage = 1
        listTotalPages = 1
        listSort = ""
        listResFilter = ""
        listQuality = ""
        listError = ""
        listLoading = false
        query = ""
        inSearchMode = false
        searching = false
        searchResults = emptyList()
        searchSort = ""
        searchError = ""
    }

    LaunchedEffect(initialUrl) {
        if (!sameBase(initialUrl, activeBase)) {
            loadJob?.cancel()
            searchJob?.cancel()
            requestSeq += 1
            searchSeq += 1
            activeBase = initialUrl
            openWebOnAuth = true
            resetContentStates()
            reloadKey += 1
        }
    }

    fun loginPageUrl(base: String): String = "${base.trimEnd('/')}/user/login"

    fun showWeb(url: String) {
        openWebOnAuth = false
        webStartUrl = url
        webLoadSeq += 1
        webVisible = true
    }

    fun selectNode(url: String, autoLoginIfSaved: Boolean = true) {
        nodeMenuOpen = false
        loadJob?.cancel()
        searchJob?.cancel()
        requestSeq += 1
        searchSeq += 1
        ResourceSourcePrefs.saveHgemeBaseUrl(url)
        activeBase = url
        openWebOnAuth = autoLoginIfSaved
        resetContentStates()
        reloadKey += 1
    }

    fun openLoginWeb() {
        val target = if (hasSavedCreds && !HgemeApi.isNavBase(activeBase)) loginPageUrl(activeBase) else activeBase
        showWeb(target)
    }

    LaunchedEffect(openWebSignal) {
        if (openWebSignal != lastHandledOpenWebSignal) {
            lastHandledOpenWebSignal = openWebSignal
            openLoginWeb()
        }
    }

    BackHandler(enabled = isActive && webVisible) {
        if (webCanGoBack) {
            sessionController.goBack()
        } else {
            openWebOnAuth = false
            webVisible = false
        }
    }

    LaunchedEffect(activeBase, reloadKey) {
        if (skipNextHomeFetch) {
            skipNextHomeFetch = false
            return@LaunchedEffect
        }
        loadJob?.cancel()
        searchJob?.cancel()
        val base = activeBase
        if (HgemeApi.isNavBase(base)) {
            homeLoading = false
            homeError = ""
            authRequired = false
            homeData = null
            return@LaunchedEffect
        }
        val req = ++requestSeq
        homeLoading = true
        homeError = ""
        authRequired = false
        homeData = null
        try {
            val data = HgemeApi.fetchHome(base)
            if (req != requestSeq) return@LaunchedEffect
            homeData = data
            category = "home"
            diagnosticText = ""
            openWebOnAuth = false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: HgemeAuthRequiredException) {
            if (req == requestSeq) {
                authRequired = true
                homeError = err.message ?: "请先在网页登录观影账号"
            }
        } catch (err: Exception) {
            if (req == requestSeq) {
                homeError = err.message ?: "加载观影站点失败"
            }
        } finally {
            if (req == requestSeq) homeLoading = false
        }
    }

    LaunchedEffect(isActive, authRequired, activeBase, credRevision, openWebOnAuth) {
        if (isActive && authRequired && openWebOnAuth && !HgemeApi.isNavBase(activeBase) &&
            HgemeCredentialStore.loadCredentials() != null
        ) {
            openWebOnAuth = false
            showWeb(loginPageUrl(activeBase))
        }
    }

    fun loadCategory(
        dir: String,
        force: Boolean = false,
        targetPage: Int = 1,
        sort: String = listSort,
        res: String = listResFilter,
        quality: String = listQuality,
        scrollToTop: Boolean = false,
    ) {
        if (dir == "home") {
            category = "home"
            inSearchMode = false
            if (homeData == null) reloadKey += 1
            return
        }
        val safePage = targetPage.coerceAtLeast(1)
        val filterSame = category == dir && listPage == safePage &&
            listSort == sort && listResFilter == res && listQuality == quality
        if (!force && filterSame && listItems.isNotEmpty() && listError.isBlank()) return
        loadJob?.cancel()
        val req = ++requestSeq
        val base = activeBase
        category = dir
        inSearchMode = false
        listSort = sort
        listResFilter = res
        listQuality = quality
        listPage = safePage
        listItems = emptyList()
        listError = ""
        listLoading = true
        authRequired = false
        loadJob = scope.launch {
            try {
                val pageData = HgemeApi.fetchList(
                    baseUrl = base,
                    dir = dir,
                    page = safePage,
                    sort = sort,
                    res = res,
                    quality = quality,
                )
                if (req != requestSeq) return@launch
                listItems = pageData.items
                listPage = pageData.page
                listTotalPages = pageData.totalPages.coerceAtLeast(safePage)
                if (scrollToTop) listState.scrollToItem(0)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: HgemeAuthRequiredException) {
                if (req == requestSeq) {
                    authRequired = true
                    homeError = err.message ?: "请先在网页登录观影账号"
                }
            } catch (err: Exception) {
                if (req == requestSeq) listError = err.message ?: "加载分类列表失败"
            } finally {
                if (req == requestSeq) listLoading = false
            }
        }
    }

    fun jumpToPage(targetPage: Int) {
        val clamped = targetPage.coerceIn(1, listTotalPages.coerceAtLeast(1))
        if (category == "home") return
        loadCategory(
            dir = category,
            force = true,
            targetPage = clamped,
            sort = listSort,
            res = listResFilter,
            quality = listQuality,
            scrollToTop = true,
        )
    }

    fun exitSearch() {
        searchJob?.cancel()
        searchSeq += 1
        query = ""
        inSearchMode = false
        searching = false
        searchResults = emptyList()
        searchError = ""
    }

    fun runSearch() {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            exitSearch()
            return
        }
        searchJob?.cancel()
        val req = ++searchSeq
        inSearchMode = true
        searching = true
        searchResults = emptyList()
        searchError = ""
        authRequired = false
        val base = activeBase
        searchJob = scope.launch {
            try {
                val result = HgemeApi.fetchSearch(base, trimmed)
                if (req != searchSeq) return@launch
                searchResults = result
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: HgemeAuthRequiredException) {
                if (req == searchSeq) {
                    authRequired = true
                    homeError = err.message ?: "请先在网页登录观影账号"
                }
            } catch (err: Exception) {
                if (req == searchSeq) searchError = err.message ?: "搜索观影站点失败"
            } finally {
                if (req == searchSeq) searching = false
            }
        }
    }

    fun enterNativeFromWeb(url: String) {
        runCatching { CookieManager.getInstance().flush() }
        val liveUrl = sessionController.currentUrl().ifBlank { url }
        val originBase = HgemeApi.originOf(liveUrl)
        if (originBase.isBlank()) {
            onShowToast("当前页面不是观影镜像节点，请先点击节点并完成登录")
            return
        }
        val origin = "$originBase/"
        if (HgemeApi.isNavBase(origin)) {
            onShowToast("请先点击某个镜像节点并在网页中登录")
            return
        }
        openWebOnAuth = false
        loadJob?.cancel()
        searchJob?.cancel()
        val req = ++requestSeq
        searchSeq += 1
        resetContentStates()
        diagnosticText = ""
        webVisible = false
        homeLoading = true
        scope.launch {
            var diag = ""
            val liveSnap = runCatching {
                sessionController.readLiveHomeSnapshot(originBase, 3 * 1024 * 1024)
            }.getOrNull()
            val liveHome = if (liveSnap != null) {
                val res = runCatching { HgemeApi.parseLiveHomeSnapshotJson(liveSnap.rawJson) }
                val parsed = res.getOrNull()
                if (parsed != null && (parsed.sections.isNotEmpty() || parsed.banners.isNotEmpty())) {
                    parsed
                } else {
                    val reason = res.exceptionOrNull()?.message ?: "首页区块为空"
                    diag = "快照(${liveSnap.summary()})：$reason"
                    null
                }
            } else {
                diag = "快照不可用(url=${runCatching { Uri.parse(liveUrl).path }.getOrNull().orEmpty().ifBlank { "/" }})"
                null
            }
            val snapshotHome = liveHome ?: run {
                val htmlRes = runCatching {
                    val html = sessionController.readCurrentHomeSnapshot(originBase, 3 * 1024 * 1024)
                        ?: return@runCatching null
                    val parsed = HgemeApi.parseHomeHtml(html, originBase)
                    parsed.takeIf { it.sections.isNotEmpty() || it.banners.isNotEmpty() }
                }
                val parsed = htmlRes.getOrNull()
                if (parsed == null && htmlRes.exceptionOrNull() != null) {
                    val htmlErr = "HTML快照：${htmlRes.exceptionOrNull()?.message}"
                    diag = if (diag.isBlank()) htmlErr else "$diag | $htmlErr"
                }
                parsed
            }
            if (req != requestSeq) return@launch
            val baseChanged = !sameBase(origin, activeBase)
            if (baseChanged) {
                ResourceSourcePrefs.saveHgemeBaseUrl(origin)
                activeBase = origin
            }
            if (snapshotHome != null) {
                homeData = snapshotHome
                category = "home"
                diagnosticText = ""
                homeLoading = false
                if (baseChanged) skipNextHomeFetch = true
            } else {
                diagnosticText = diag
                homeLoading = false
                if (!baseChanged) reloadKey += 1
            }
        }
    }

    val navBase = HgemeApi.isNavBase(activeBase)
    val activeNodeLabel = ResourceSourcePrefs.HGEME_MIRRORS
        .firstOrNull { sameBase(it.second, activeBase) }
        ?.first
        ?.substringBefore(" (")
        ?: runCatching { Uri.parse(activeBase).host }.getOrNull().orEmpty().ifBlank { "观影" }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            if (webVisible) {
                HgemeWebToolbar(
                    pageTitle = webPageTitle,
                    currentUrl = webCurrentUrl,
                    progress = webProgress,
                    canGoBack = webCanGoBack,
                    canGoForward = webCanGoForward,
                    onClose = {
                        openWebOnAuth = false
                        webVisible = false
                    },
                    onEnterNative = { enterNativeFromWeb(webCurrentUrl) },
                    onBack = { sessionController.goBack() },
                    onForward = { sessionController.goForward() },
                    onRefresh = { sessionController.reload() },
                    onOpenExternal = { openExternal(webCurrentUrl) },
                )
            } else {
                // 节点切换 / 登录状态 / 网页 / 刷新（账号与测速收敛到右上角「站源设置」）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(MiuixTheme.colorScheme.surface)
                                .clickable { nodeMenuOpen = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = activeNodeLabel,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text("▾", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 10.sp)
                        }
                        AnchoredActionMenu(
                            expanded = nodeMenuOpen,
                            onDismissRequest = { nodeMenuOpen = false },
                            title = "切换观影节点",
                        ) {
                            ResourceSourcePrefs.HGEME_MIRRORS.forEach { (label, url) ->
                                val result = speedResults[url]
                                val speedSuffix = when {
                                    speedTesting && result == null -> " · 测速中…"
                                    result?.latencyMs != null -> " · ${result.latencyMs}ms"
                                    result != null -> " · ${result.error ?: "失败"}"
                                    else -> ""
                                }
                                AnchoredActionMenuItem(
                                    text = label + speedSuffix,
                                    icon = MiuixSymbols.link,
                                    selected = sameBase(activeBase, url),
                                    onClick = { selectNode(url) },
                                )
                            }
                        }
                    }

                    val nickname = homeData?.nickname.orEmpty()
                    if (nickname.isNotBlank()) {
                        Text(
                            text = "已登录 · $nickname",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    HgemeTopChip(label = "网页") { showWeb(activeBase) }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.surface)
                            .clickable {
                                when {
                                    inSearchMode -> runSearch()
                                    category == "home" || authRequired -> reloadKey += 1
                                    else -> loadCategory(category, force = true, targetPage = listPage)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            MiuixSymbols.refresh,
                            contentDescription = "刷新",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // 单一固定组合槽位：隐藏时保留 WebView 实例，复用已登录/已验证的浏览器会话执行同源 fetch()
                HgemeWebViewPane(
                    controller = sessionController,
                    startUrl = webStartUrl,
                    loadSeq = webLoadSeq,
                    visible = webVisible,
                    modifier = if (webVisible) {
                        Modifier
                            .fillMaxSize()
                            .padding(start = Space.xs, end = Space.xs, bottom = bottomClearance)
                            .clip(RoundedCornerShape(topStart = Radius.md, topEnd = Radius.md))
                            .background(MiuixTheme.colorScheme.surface)
                    } else {
                        Modifier.size(1.dp).alpha(0f)
                    },
                    onUrlChanged = { webCurrentUrl = it },
                    onTitleChanged = { webPageTitle = it },
                    onProgressChanged = { webProgress = it },
                    onNavStateChanged = { back, fwd ->
                        webCanGoBack = back
                        webCanGoForward = fwd
                    },
                    onPickItem = onPickItem,
                    onShowToast = onShowToast,
                )

                if (!webVisible) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background),
                        contentPadding = PaddingValues(top = 2.dp, bottom = bottomClearance + Space.xxl),
                    ) {
                    if (!navBase && !authRequired) {
                        item(key = "search_bar") {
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
                                    HgemeCompactSearchInput(
                                        value = query,
                                        placeholder = "搜索影视、剧集、动漫",
                                        onValueChange = { query = it },
                                        onSearch = { runSearch() },
                                        onClear = {
                                            query = ""
                                            if (inSearchMode) exitSearch()
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (inSearchMode) {
                                        Box(
                                            modifier = Modifier
                                                .height(36.dp)
                                                .clip(RoundedCornerShape(Radius.pill))
                                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                                                .clickable { exitSearch() }
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "返回",
                                                color = MiuixTheme.colorScheme.onSurface,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(Radius.pill))
                                            .background(
                                                if (!searching) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.primary.copy(alpha = 0.5f),
                                            )
                                            .clickable(enabled = !searching) { runSearch() }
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
                                if (!inSearchMode) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        listOf(
                                            "home" to "首页海报墙",
                                            "mv" to "电影",
                                            "tv" to "剧集",
                                            "ac" to "动漫",
                                        ).forEach { (key, label) ->
                                            HgemeFilterChip(label, category == key) {
                                                loadCategory(
                                                    dir = key,
                                                    targetPage = 1,
                                                    sort = if (key == category) listSort else "",
                                                    res = if (key == category) listResFilter else "",
                                                    quality = if (key == category) listQuality else "",
                                                    scrollToTop = true,
                                                )
                                            }
                                        }
                                    }
                                    if (category != "home") {
                                        val sortLabel = HgemeApi.SORT_OPTIONS.firstOrNull { it.value == listSort }?.label ?: "默认"
                                        val resLabel = HgemeApi.RES_FILTER_OPTIONS.firstOrNull { it.value == listResFilter }?.label ?: "全部资源"
                                        val qualityLabel = HgemeApi.QUALITY_OPTIONS.firstOrNull { it.value == listQuality }?.label ?: "全部画质"
                                        val hasFilter = listSort.isNotBlank() || listResFilter.isNotBlank() || listQuality.isNotBlank()
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box {
                                                HgemeDropdownChip(
                                                    label = if (listSort.isBlank()) "排序" else sortLabel,
                                                    active = listSort.isNotBlank(),
                                                    onClick = { sortMenuOpen = true },
                                                )
                                                AnchoredActionMenu(
                                                    expanded = sortMenuOpen,
                                                    onDismissRequest = { sortMenuOpen = false },
                                                    title = "排序方式",
                                                ) {
                                                    HgemeApi.SORT_OPTIONS.forEach { opt ->
                                                        AnchoredActionMenuItem(
                                                            text = opt.label,
                                                            icon = MiuixSymbols.sort1,
                                                            selected = listSort == opt.value,
                                                            onClick = {
                                                                sortMenuOpen = false
                                                                loadCategory(category, force = true, targetPage = 1, sort = opt.value, res = listResFilter, quality = listQuality, scrollToTop = true)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                            Box {
                                                HgemeDropdownChip(
                                                    label = if (listResFilter.isBlank()) "资源" else resLabel,
                                                    active = listResFilter.isNotBlank(),
                                                    onClick = { resMenuOpen = true },
                                                )
                                                AnchoredActionMenu(
                                                    expanded = resMenuOpen,
                                                    onDismissRequest = { resMenuOpen = false },
                                                    title = "资源类型",
                                                ) {
                                                    HgemeApi.RES_FILTER_OPTIONS.forEach { opt ->
                                                        AnchoredActionMenuItem(
                                                            text = opt.label,
                                                            icon = MiuixSymbols.link,
                                                            selected = listResFilter == opt.value,
                                                            onClick = {
                                                                resMenuOpen = false
                                                                loadCategory(category, force = true, targetPage = 1, sort = listSort, res = opt.value, quality = listQuality, scrollToTop = true)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                            Box {
                                                HgemeDropdownChip(
                                                    label = if (listQuality.isBlank()) "画质" else qualityLabel,
                                                    active = listQuality.isNotBlank(),
                                                    onClick = { qualityMenuOpen = true },
                                                )
                                                AnchoredActionMenu(
                                                    expanded = qualityMenuOpen,
                                                    onDismissRequest = { qualityMenuOpen = false },
                                                    title = "画质筛选",
                                                ) {
                                                    HgemeApi.QUALITY_OPTIONS.forEach { opt ->
                                                        AnchoredActionMenuItem(
                                                            text = opt.label,
                                                            icon = MiuixSymbols.movie,
                                                            selected = listQuality == opt.value,
                                                            onClick = {
                                                                qualityMenuOpen = false
                                                                loadCategory(category, force = true, targetPage = 1, sort = listSort, res = listResFilter, quality = opt.value, scrollToTop = true)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                            if (hasFilter) {
                                                HgemeFilterChip("重置", false) {
                                                    loadCategory(category, force = true, targetPage = 1, sort = "", res = "", quality = "", scrollToTop = true)
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        listOf(
                                            "" to "默认",
                                            "score" to "评分最高",
                                            "year" to "年份最新",
                                        ).forEach { (key, label) ->
                                            HgemeFilterChip(label, searchSort == key) { searchSort = key }
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "top_spacer") { Spacer(Modifier.height(4.dp)) }
                    }

                    when {
                        navBase -> {
                            item(key = "nav_intro") {
                                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                                    ) {
                                        Text(
                                            text = "观影导航 · 请选择镜像节点登录",
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "观影的海报墙、磁力与网盘资源现已原生呈现。首次使用或会话失效时，请先在应用内网页登录你的账号（登录态自动保存在本机 WebView），不会做任何验证绕过。",
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                            TextButton(
                                                text = "节点测速",
                                                colors = ButtonDefaults.textButtonColors(),
                                                onClick = {
                                                    showSpeedDialog = true
                                                    HgemeSpeedState.start(scope)
                                                },
                                            )
                                            TextButton(
                                                text = "打开网页登录",
                                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                                onClick = { openLoginWeb() },
                                            )
                                        }
                                        if (hasSavedCreds) {
                                            Text(
                                                text = "已保存账号，登录页会自动填入",
                                                color = MiuixTheme.colorScheme.primary,
                                                fontSize = 11.5.sp,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(Space.xs))
                            }
                            val nodes = ResourceSourcePrefs.HGEME_MIRRORS.filterNot { HgemeApi.isNavBase(it.second) }
                            itemsIndexed(
                                items = nodes,
                                key = { idx, pair -> "nav_node_${pair.first}_$idx" },
                            ) { _, (label, url) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md, vertical = 3.dp)
                                        .clip(RoundedCornerShape(Radius.md))
                                        .background(MiuixTheme.colorScheme.surface)
                                        .clickable {
                                            selectNode(url, autoLoginIfSaved = false)
                                            showWeb(if (hasSavedCreds) "${url.trimEnd('/')}/user/login" else url)
                                        }
                                        .padding(horizontal = Space.md, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = runCatching { Uri.parse(url).host }.getOrNull().orEmpty(),
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                        )
                                    }
                                    HgemeMetaPill(
                                        "去登录",
                                        MiuixTheme.colorScheme.primary,
                                        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    )
                                }
                            }
                        }
                        authRequired -> {
                            item(key = "auth_card") {
                                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                                    ) {
                                        Icon(
                                            MiuixSymbols.lock,
                                            contentDescription = null,
                                            tint = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier.size(34.dp),
                                        )
                                        Text(
                                            text = "需要登录观影账号",
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = homeError.ifBlank { "当前节点需要先在应用内网页完成登录，之后即可原生浏览与保存磁力。" },
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                        )
                                        Text(
                                            text = "当前节点：${runCatching { Uri.parse(activeBase).host }.getOrNull().orEmpty()}",
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "当前通道：${if (sessionController.isSameOriginReady(activeBase)) "WebView 会话" else "OkHttp 兜底"}",
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.78f),
                                            fontSize = 10.5.sp,
                                        )
                                        if (diagnosticText.isNotBlank()) {
                                            Text(
                                                text = diagnosticText,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.72f),
                                                fontSize = 10.sp,
                                                lineHeight = 14.sp,
                                            )
                                        }
                                        Text(
                                            text = if (hasSavedCreds) "已保存账号密码，打开登录页会自动填入" else "可在右上角设置保存账号密码与节点测速",
                                            color = if (hasSavedCreds) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 11.5.sp,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                            TextButton(
                                                text = "网页登录",
                                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                                onClick = { openLoginWeb() },
                                            )
                                            TextButton(
                                                text = "切换节点",
                                                colors = ButtonDefaults.textButtonColors(),
                                                onClick = { nodeMenuOpen = true },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        inSearchMode -> {
                            when {
                                searching -> item(key = "search_loading") { HgemeLoadingCard("正在搜索观影站点…") }
                                searchError.isNotBlank() -> item(key = "search_error") {
                                    HgemeErrorCard(
                                        error = searchError,
                                        onRetry = { runSearch() },
                                        onOpenBrowser = { openExternal("${activeBase.trimEnd('/')}/search?q=${Uri.encode(query.trim())}") },
                                    )
                                }
                                searchResults.isEmpty() -> item(key = "search_empty") {
                                    HgemeEmptyCard("未找到相关影视内容", "可尝试更简短的关键词或切换节点")
                                }
                                else -> {
                                    val displayedSearch = when (searchSort) {
                                        "score" -> searchResults.sortedByDescending { it.scoreText.toDoubleOrNull() ?: -1.0 }
                                        "year" -> searchResults.sortedByDescending { it.year.toIntOrNull() ?: 0 }
                                        else -> searchResults
                                    }
                                    item(key = "search_caption") {
                                        HgemeSectionCaption("搜索结果（${displayedSearch.size} 条 · 点击查看详情与资源）")
                                    }
                                    val rows = displayedSearch.chunked(3)
                                    itemsIndexed(
                                        items = rows,
                                        key = { idx, row -> "search_row_${row.first().id}_$idx" },
                                    ) { _, row ->
                                        HgemePosterGridRow(row = row, onOpenDetail = onOpenDetail)
                                    }
                                    item(key = "search_bottom_space") { Spacer(Modifier.height(Space.xs)) }
                                }
                            }
                        }
                        category == "home" -> {
                            when {
                                homeLoading && homeData == null -> item(key = "home_loading") {
                                    HgemeLoadingCard("正在加载观影海报墙…")
                                }
                                homeError.isNotBlank() -> item(key = "home_error") {
                                    val channel = if (sessionController.isSameOriginReady(activeBase)) "WebView 会话" else "OkHttp 兜底"
                                    HgemeErrorCard(
                                        error = "$homeError\n（当前通道：$channel）",
                                        onRetry = { reloadKey += 1 },
                                        onOpenBrowser = { openExternal(activeBase) },
                                    )
                                }
                                homeData == null -> item(key = "home_empty") {
                                    HgemeEmptyCard("暂无数据", "点击「网页」检查登录状态，或在右上角设置测速切换节点")
                                }
                                else -> {
                                    val data = homeData!!
                                    if (data.banners.isNotEmpty()) {
                                        item(key = "home_banners") {
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = Space.md),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                itemsIndexed(
                                                    items = data.banners,
                                                    key = { idx, b -> "banner_${b.id}_$idx" },
                                                ) { _, banner ->
                                                    HgemeBannerCard(banner = banner) {
                                                        onOpenDetail(
                                                            HgemeItem(
                                                                id = banner.id,
                                                                dir = banner.dir,
                                                                title = banner.title,
                                                                metaText = listOf(banner.region, banner.category).filter { it.isNotBlank() }.joinToString(" / "),
                                                                summary = banner.summary,
                                                                coverUrl = banner.coverUrl,
                                                                backdropUrl = banner.backdropUrl,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(Space.xs))
                                        }
                                    }
                                    if (data.sections.isEmpty()) {
                                        item(key = "home_sections_empty") {
                                            HgemeEmptyCard("暂无推荐板块", "可在网页中查看完整站点")
                                        }
                                    } else {
                                        data.sections.forEachIndexed { sectionIdx, section ->
                                            item(key = "section_title_${section.dir}_$sectionIdx") {
                                                val targetDir = section.dir.takeIf { it == "mv" || it == "tv" || it == "ac" }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .then(
                                                            if (targetDir != null) {
                                                                Modifier.clickable {
                                                                    loadCategory(
                                                                        dir = targetDir,
                                                                        force = true,
                                                                        targetPage = 1,
                                                                        sort = "",
                                                                        res = "",
                                                                        quality = "",
                                                                        scrollToTop = true,
                                                                    )
                                                                }
                                                            } else {
                                                                Modifier
                                                            },
                                                        )
                                                        .padding(horizontal = Space.md, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = section.title,
                                                        color = MiuixTheme.colorScheme.onSurface,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        text = if (targetDir != null) "更多 ›" else "${section.items.size} 部",
                                                        color = if (targetDir != null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (targetDir != null) FontWeight.Medium else FontWeight.Normal,
                                                    )
                                                }
                                            }
                                            val rows = section.items.chunked(3)
                                            itemsIndexed(
                                                items = rows,
                                                key = { idx, row -> "sec_${section.dir}_${sectionIdx}_${row.first().id}_$idx" },
                                            ) { _, row ->
                                                HgemePosterGridRow(row = row, onOpenDetail = onOpenDetail)
                                            }
                                            item(key = "section_space_$sectionIdx") { Spacer(Modifier.height(Space.xs)) }
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            when {
                                listLoading -> item(key = "list_loading") {
                                    HgemeLoadingCard("正在加载分类列表…")
                                }
                                listError.isNotBlank() -> item(key = "list_error") {
                                    HgemeErrorCard(
                                        error = listError,
                                        onRetry = { loadCategory(category, force = true) },
                                        onOpenBrowser = { openExternal("${activeBase.trimEnd('/')}/$category") },
                                    )
                                }
                                listItems.isEmpty() -> item(key = "list_empty") {
                                    HgemeEmptyCard("当前分类暂无内容", "可切换到其他分类或在网页中查看")
                                }
                                else -> {
                                    item(key = "list_caption") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = Space.md, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "共 $listTotalPages 页 · 本页 ${listItems.size} 部",
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (listTotalPages > 1) {
                                                HgemeCompactPagerButton(
                                                    text = "‹",
                                                    enabled = listPage > 1 && !listLoading,
                                                    onClick = { jumpToPage(listPage - 1) },
                                                )
                                                HgemeCompactPagerButton(
                                                    text = "$listPage/$listTotalPages ▾",
                                                    enabled = !listLoading,
                                                    onClick = { showJumpPageDialog = true },
                                                )
                                                HgemeCompactPagerButton(
                                                    text = "›",
                                                    enabled = listPage < listTotalPages && !listLoading,
                                                    onClick = { jumpToPage(listPage + 1) },
                                                )
                                            }
                                        }
                                    }
                                    val rows = listItems.chunked(3)
                                    itemsIndexed(
                                        items = rows,
                                        key = { idx, row -> "list_${category}_${listPage}_${row.first().id}_$idx" },
                                    ) { _, row ->
                                        HgemePosterGridRow(row = row, onOpenDetail = onOpenDetail)
                                    }
                                    item(key = "list_pager") {
                                        HgemePaginationBar(
                                            page = listPage,
                                            totalPages = listTotalPages,
                                            enabled = !listLoading,
                                            onPrev = { jumpToPage(listPage - 1) },
                                            onNext = { jumpToPage(listPage + 1) },
                                            onJumpClick = { showJumpPageDialog = true },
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

    if (isActive && showSpeedDialog) {
        HgemeSpeedTestDialog(
            activeBase = activeBase,
            speedTesting = speedTesting,
            speedResults = speedResults,
            onRetest = { HgemeSpeedState.start(scope) },
            onSelectNode = { url ->
                showSpeedDialog = false
                selectNode(url)
            },
            onDismiss = { showSpeedDialog = false },
        )
    }

    if (isActive && showJumpPageDialog && category != "home") {
        var pageInput by remember(showJumpPageDialog, listPage) { mutableStateOf(listPage.toString()) }
        val maxPage = listTotalPages.coerceAtLeast(1)
        val parsed = pageInput.trim().toIntOrNull()
        val valid = parsed != null && parsed in 1..maxPage
        OverlayDialog(
            show = true,
            title = "跳转页码（1 - $maxPage）",
            onDismissRequest = { showJumpPageDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextField(
                    value = pageInput,
                    onValueChange = { raw -> pageInput = raw.filter { it.isDigit() }.take(5) },
                    label = "输入页码",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            if (valid) {
                                showJumpPageDialog = false
                                jumpToPage(parsed!!)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(1, (maxPage / 2).coerceAtLeast(1), maxPage).distinct().forEach { preset ->
                        HgemeFilterChip("第${preset}页", listPage == preset) {
                            showJumpPageDialog = false
                            jumpToPage(preset)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        colors = ButtonDefaults.textButtonColors(),
                        onClick = { showJumpPageDialog = false },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "跳转",
                        enabled = valid,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            showJumpPageDialog = false
                            jumpToPage(parsed!!)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun isSameHgemeBase(a: String, b: String): Boolean =
    a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

@Composable
internal fun HgemeSpeedTestDialog(
    activeBase: String,
    speedTesting: Boolean,
    speedResults: Map<String, HgemePingResult>,
    onRetest: () -> Unit,
    onSelectNode: (String) -> Unit,
    onDismiss: () -> Unit,
    onCustomDomain: (() -> Unit)? = null,
) {
    val rawNodes = remember { ResourceSourcePrefs.HGEME_MIRRORS.filterNot { HgemeApi.isNavBase(it.second) } }
    val nodes = remember(rawNodes, speedResults) { sortHgemeSpeedNodes(rawNodes, speedResults) }
    val fastestNode = nodes.firstOrNull { speedResults[it.second]?.latencyMs != null }
    val alreadyOnFastest = fastestNode != null && isSameHgemeBase(activeBase, fastestNode.second)
    OverlayDialog(
        show = true,
        title = "观影节点测速",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "并发测试各镜像节点延迟并排序，点击节点即可切换。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCustomDomain != null) {
                        Text(
                            text = "自定义 ›",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .clickable(onClick = onCustomDomain)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                nodes.forEach { (label, url) ->
                    val result = speedResults[url]
                    val latency = result?.latencyMs
                    val statusText = when {
                        latency != null -> "$latency ms"
                        result != null -> result.error ?: "不可用"
                        speedTesting -> "测速中…"
                        else -> "未测速"
                    }
                    val statusColor = when {
                        latency != null && latency < 500 -> Color(0xFF16A34A)
                        latency != null && latency < 1500 -> Color(0xFFD97706)
                        latency != null -> Color(0xFFDC2626)
                        result != null -> MiuixTheme.colorScheme.error
                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.md))
                            .clickable { onSelectNode(url) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = runCatching { Uri.parse(url).host }.getOrNull().orEmpty(),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                            )
                        }
                        if (isSameHgemeBase(activeBase, url)) {
                            HgemeMetaPill("当前", MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                        } else if (fastestNode != null && isSameHgemeBase(fastestNode.second, url)) {
                            HgemeMetaPill("最快", Color(0xFF16A34A), Color(0xFF16A34A).copy(alpha = 0.12f))
                        }
                        Text(
                            text = statusText,
                            color = statusColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                TextButton(
                    text = if (alreadyOnFastest) "已最快" else "切到最快",
                    enabled = fastestNode != null && !alreadyOnFastest,
                    colors = if (fastestNode != null && !alreadyOnFastest) {
                        ButtonDefaults.textButtonColorsPrimary()
                    } else {
                        ButtonDefaults.textButtonColors()
                    },
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    onClick = { fastestNode?.let { onSelectNode(it.second) } },
                    modifier = Modifier.weight(1.2f),
                )
                TextButton(
                    text = if (speedTesting) "测速中" else "重测",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    onClick = onRetest,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "关闭",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.9f),
                )
            }
        }
    }
}

@Composable
internal fun HgemeAccountCredentialDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onCleared: () -> Unit,
    onError: (String) -> Unit,
) {
    val initialCreds = remember { HgemeCredentialStore.loadCredentials() }
    var editUser by remember {
        mutableStateOf(HgemeCredentialStore.loadUsername().ifBlank { initialCreds?.first.orEmpty() })
    }
    var editPass by remember { mutableStateOf(initialCreds?.second.orEmpty()) }
    OverlayDialog(
        show = true,
        title = "观影账号密码",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(
                text = "保存后切换节点或打开登录页会自动填入账号密码；仅保存在本机并加密，不上传不同步。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            )
            Text(
                text = "用户名 / 邮件地址",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.5.sp,
            )
            TextField(
                value = editUser,
                onValueChange = { editUser = it },
                label = "请输入用户名 / 邮件地址",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "密码",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.5.sp,
            )
            TextField(
                value = editPass,
                onValueChange = { editPass = it },
                label = "请输入密码",
                useLabelAsPlaceholder = true,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (HgemeCredentialStore.hasSaved()) {
                    TextButton(
                        text = "清除",
                        colors = ButtonDefaults.textButtonColors(),
                        onClick = {
                            HgemeCredentialStore.clear()
                            onCleared()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    text = "取消",
                    colors = ButtonDefaults.textButtonColors(),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "保存",
                    enabled = editUser.isNotBlank() && editPass.isNotBlank(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        if (HgemeCredentialStore.save(editUser.trim(), editPass)) {
                            onSaved()
                        } else {
                            onError("保存失败，请重试")
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HgemePosterGridRow(
    row: List<HgemeItem>,
    onOpenDetail: (HgemeItem) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        row.forEach { item ->
            HgemePosterCard(
                item = item,
                modifier = Modifier.weight(1f),
                onClick = { onOpenDetail(item) },
            )
        }
        repeat((3 - row.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun HgemeBannerCard(
    banner: HgemeBanner,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val imageUrl = banner.backdropUrl.ifBlank { banner.coverUrl }
    Box(
        modifier = Modifier
            .width(268.dp)
            .height(148.dp)
            .clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
    ) {
        if (imageUrl.isNotBlank()) {
            AsyncImage(
                model = remember(imageUrl) {
                    ImageRequest.Builder(context)
                        .data(imageUrl)
                        .setHeader("User-Agent", HGEME_IMAGE_UA)
                        .setHeader("Referer", "https://img.1234cdn.com/")
                        .crossfade(true)
                        .build()
                },
                contentDescription = banner.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Black.copy(alpha = 0.25f),
                        1f to Color.Black.copy(alpha = 0.82f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = banner.title,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOf(banner.name, banner.category, banner.region)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (banner.summary.isNotBlank()) {
                Text(
                    text = banner.summary,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HgemeTopChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = MiuixTheme.colorScheme.primary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
internal fun HgemeCompactSearchInput(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            MiuixSymbols.search,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(15.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                ),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (focusRequester != null) it.focusRequester(focusRequester) else it },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    MiuixSymbols.close1,
                    contentDescription = "清除",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun HgemeDropdownChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(
                if (active) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MiuixTheme.colorScheme.surface,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            fontSize = 11.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            text = "▾",
            color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 9.5.sp,
        )
    }
}

@Composable
private fun HgemeCompactPagerButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun HgemePaginationBar(
    page: Int,
    totalPages: Int,
    enabled: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpClick: () -> Unit,
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val canPrev = enabled && page > 1
        val canNext = enabled && page < safeTotal
        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(topStart = Radius.pill, bottomStart = Radius.pill))
                .background(MiuixTheme.colorScheme.surface)
                .clickable(enabled = canPrev, onClick = onPrev)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "‹ 上一页",
                color = if (canPrev) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.width(1.dp))
        Box(
            modifier = Modifier
                .height(34.dp)
                .background(MiuixTheme.colorScheme.surface)
                .clickable(enabled = enabled && safeTotal > 1, onClick = onJumpClick)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$page / $safeTotal 页",
                color = MiuixTheme.colorScheme.primary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(1.dp))
        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(topEnd = Radius.pill, bottomEnd = Radius.pill))
                .background(MiuixTheme.colorScheme.surface)
                .clickable(enabled = canNext, onClick = onNext)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "下一页 ›",
                color = if (canNext) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
