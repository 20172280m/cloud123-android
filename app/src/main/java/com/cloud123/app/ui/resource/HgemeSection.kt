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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.Job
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
    var query: String = ""
    var inSearchMode: Boolean = false
    var searchResults: List<HgemeItem> = emptyList()
    var speedResults: Map<String, HgemePingResult> = emptyMap()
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
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf("") }
    var listLoadingMore by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf(if (cacheHit) HgemeTabCache.query else "") }
    var inSearchMode by remember { mutableStateOf(if (cacheHit) HgemeTabCache.inSearchMode else false) }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf(if (cacheHit) HgemeTabCache.searchResults else emptyList()) }
    var searchError by remember { mutableStateOf("") }

    var requestSeq by remember { mutableIntStateOf(0) }
    var searchSeq by remember { mutableIntStateOf(0) }
    var speedTestSeq by remember { mutableIntStateOf(0) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var speedTestJob by remember { mutableStateOf<Job?>(null) }

    var showSpeedDialog by remember { mutableStateOf(false) }
    var speedTesting by remember { mutableStateOf(false) }
    var speedResults by remember { mutableStateOf(HgemeTabCache.speedResults) }
    var showCredDialog by remember { mutableStateOf(false) }
    var credRevision by remember { mutableIntStateOf(0) }
    val savedCreds = remember(credRevision) { HgemeCredentialStore.loadCredentials() }
    val hasSavedCreds = savedCreds != null

    LaunchedEffect(activeBase, homeData, category, listItems, listPage, listTotalPages, query, inSearchMode, searchResults, speedResults) {
        HgemeTabCache.baseUrl = activeBase
        HgemeTabCache.homeData = homeData
        HgemeTabCache.category = category
        HgemeTabCache.listItems = listItems
        HgemeTabCache.listPage = listPage
        HgemeTabCache.listTotalPages = listTotalPages
        HgemeTabCache.query = query
        HgemeTabCache.inSearchMode = inSearchMode
        HgemeTabCache.searchResults = searchResults
        HgemeTabCache.speedResults = speedResults
    }

    DisposableEffect(sessionController) {
        val fetcher = HgemeSessionFetcher { url, referer, maxBytes ->
            sessionController.fetchSameOrigin(url, referer, maxBytes)
        }
        HgemeApi.sessionFetcher = fetcher
        onDispose {
            loadJob?.cancel()
            searchJob?.cancel()
            speedTestJob?.cancel()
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

    LaunchedEffect(initialUrl) {
        if (!sameBase(initialUrl, activeBase)) {
            loadJob?.cancel()
            searchJob?.cancel()
            requestSeq += 1
            searchSeq += 1
            activeBase = initialUrl
            openWebOnAuth = true
            reloadKey += 1
        }
    }

    fun resetContentStates() {
        homeData = null
        homeLoading = false
        homeError = ""
        authRequired = false
        category = "home"
        listItems = emptyList()
        listPage = 1
        listTotalPages = 1
        listError = ""
        listLoading = false
        listLoadingMore = false
        query = ""
        inSearchMode = false
        searching = false
        searchResults = emptyList()
        searchError = ""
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

    fun runSpeedTest() {
        speedTestJob?.cancel()
        val nodes = ResourceSourcePrefs.HGEME_MIRRORS.filterNot { HgemeApi.isNavBase(it.second) }
        if (nodes.isEmpty()) {
            speedTesting = false
            return
        }
        val seq = ++speedTestSeq
        speedTesting = true
        speedResults = emptyMap()
        val remaining = AtomicInteger(nodes.size)
        speedTestJob = scope.launch {
            nodes.forEach { (_, url) ->
                launch {
                    try {
                        val res = HgemeApi.ping(url)
                        if (seq == speedTestSeq) {
                            speedResults = speedResults + (url to res)
                        }
                    } finally {
                        if (seq == speedTestSeq && remaining.decrementAndGet() == 0) {
                            speedTesting = false
                        }
                    }
                }
            }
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
                homeError = err.message ?: "请先在网页登录挂了账号"
            }
        } catch (err: Exception) {
            if (req == requestSeq) {
                homeError = err.message ?: "加载挂了站点失败"
            }
        } finally {
            if (req == requestSeq) homeLoading = false
        }
    }

    LaunchedEffect(authRequired, activeBase, credRevision, openWebOnAuth) {
        if (authRequired && openWebOnAuth && !HgemeApi.isNavBase(activeBase) &&
            HgemeCredentialStore.loadCredentials() != null
        ) {
            openWebOnAuth = false
            showWeb(loginPageUrl(activeBase))
        }
    }

    fun loadCategory(dir: String, force: Boolean = false) {
        if (dir == "home") {
            category = "home"
            inSearchMode = false
            if (homeData == null) reloadKey += 1
            return
        }
        if (!force && category == dir && listItems.isNotEmpty() && listError.isBlank()) return
        loadJob?.cancel()
        val req = ++requestSeq
        val base = activeBase
        category = dir
        inSearchMode = false
        listItems = emptyList()
        listPage = 1
        listTotalPages = 1
        listError = ""
        listLoading = true
        authRequired = false
        loadJob = scope.launch {
            try {
                val page = HgemeApi.fetchList(base, dir)
                if (req != requestSeq) return@launch
                listItems = page.items
                listPage = page.page
                listTotalPages = page.totalPages
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: HgemeAuthRequiredException) {
                if (req == requestSeq) {
                    authRequired = true
                    homeError = err.message ?: "请先在网页登录挂了账号"
                }
            } catch (err: Exception) {
                if (req == requestSeq) listError = err.message ?: "加载分类列表失败"
            } finally {
                if (req == requestSeq) listLoading = false
            }
        }
    }

    fun loadMore() {
        if (listLoadingMore || category == "home" || listPage >= listTotalPages) return
        val base = activeBase
        val dir = category
        val next = listPage + 1
        val req = requestSeq
        listLoadingMore = true
        scope.launch {
            try {
                val more = HgemeApi.fetchMore(base, dir, next)
                if (req == requestSeq) {
                    listItems = listItems + more.items
                    listPage = next
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: HgemeAuthRequiredException) {
                if (req == requestSeq) {
                    authRequired = true
                    homeError = err.message ?: "请先在网页登录挂了账号"
                }
            } catch (err: Exception) {
                if (req == requestSeq) onShowToast(err.message ?: "加载更多失败")
            } finally {
                if (req == requestSeq) listLoadingMore = false
            }
        }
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
                    homeError = err.message ?: "请先在网页登录挂了账号"
                }
            } catch (err: Exception) {
                if (req == searchSeq) searchError = err.message ?: "搜索挂了站点失败"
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
            onShowToast("当前页面不是挂了镜像节点，请先点击节点并完成登录")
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
        ?: runCatching { Uri.parse(activeBase).host }.getOrNull().orEmpty().ifBlank { "挂了站点" }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().padding(bottom = bottomClearance)) {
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
                // 节点切换 / 登录状态 / 网页入口 / 刷新
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .height(32.dp)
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
                            title = "切换挂了节点",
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

                    Text(
                        text = "测速",
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable {
                                showSpeedDialog = true
                                runSpeedTest()
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Text(
                        text = "账号",
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable { showCredDialog = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Text(
                        text = "网页",
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable { showWeb(activeBase) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.surface)
                            .clickable {
                                when {
                                    inSearchMode -> runSearch()
                                    category == "home" || authRequired -> reloadKey += 1
                                    else -> loadCategory(category, force = true)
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
                            .padding(horizontal = Space.xs)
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
                        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background),
                        contentPadding = PaddingValues(top = Space.xxs, bottom = Space.xxl),
                    ) {
                    if (!navBase && !authRequired) {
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
                                            onValueChange = { query = it },
                                            label = "搜索挂了站点影视、剧集、动漫",
                                            useLabelAsPlaceholder = true,
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (inSearchMode) {
                                            TextButton(
                                                text = "返回",
                                                colors = ButtonDefaults.textButtonColors(),
                                                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                                onClick = { exitSearch() },
                                            )
                                        }
                                        TextButton(
                                            text = if (searching) "搜…" else "搜索",
                                            enabled = !searching,
                                            colors = ButtonDefaults.textButtonColorsPrimary(),
                                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                            onClick = { runSearch() },
                                        )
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
                                                    loadCategory(key)
                                                }
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = "挂了搜索 · 原生展示封面与详情资源",
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 11.5.sp,
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "top_spacer") { Spacer(Modifier.height(Space.sm)) }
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
                                            text = "挂了导航 · 请选择镜像节点登录",
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "挂了站点的海报墙、磁力与网盘资源现已原生呈现。首次使用或会话失效时，请先在应用内网页登录你的账号（登录态自动保存在本机 WebView），不会做任何验证绕过。",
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
                                                    runSpeedTest()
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
                                            text = "需要登录挂了账号",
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
                                            text = if (hasSavedCreds) "已保存账号密码，打开登录页会自动填入" else "可在顶部「账号」保存账号密码，换节点自动填入",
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
                                searching -> item(key = "search_loading") { HgemeLoadingCard("正在搜索挂了站点…") }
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
                                    item(key = "search_caption") {
                                        HgemeSectionCaption("搜索结果（${searchResults.size} 条 · 点击查看详情与资源）")
                                    }
                                    val rows = searchResults.chunked(3)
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
                                    HgemeLoadingCard("正在加载挂了海报墙…")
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
                                    HgemeEmptyCard("暂无数据", "点击右上角「网页」检查登录状态或切换节点")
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
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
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
                                                        text = "${section.items.size} 部",
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                        fontSize = 12.sp,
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
                                        HgemeSectionCaption("已加载 ${listItems.size} 部 · 第 $listPage / $listTotalPages 页")
                                    }
                                    val rows = listItems.chunked(3)
                                    itemsIndexed(
                                        items = rows,
                                        key = { idx, row -> "list_${category}_${row.first().id}_$idx" },
                                    ) { _, row ->
                                        HgemePosterGridRow(row = row, onOpenDetail = onOpenDetail)
                                    }
                                    item(key = "list_more") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (listPage < listTotalPages) {
                                                TextButton(
                                                    text = if (listLoadingMore) "加载中…" else "加载更多",
                                                    enabled = !listLoadingMore,
                                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                                    onClick = { loadMore() },
                                                )
                                            } else {
                                                Text(
                                                    text = "已加载全部分类内容",
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    fontSize = 12.sp,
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
    }
    }

    if (isActive && showSpeedDialog) {
        val rawNodes = remember { ResourceSourcePrefs.HGEME_MIRRORS.filterNot { HgemeApi.isNavBase(it.second) } }
        val nodes = remember(rawNodes, speedResults) { sortHgemeSpeedNodes(rawNodes, speedResults) }
        val fastestNode = nodes.firstOrNull { speedResults[it.second]?.latencyMs != null }
        val alreadyOnFastest = fastestNode != null && sameBase(activeBase, fastestNode.second)
        OverlayDialog(
            show = true,
            title = "站点测速",
            onDismissRequest = { showSpeedDialog = false },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 430.dp),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "并发测试各镜像节点 /ping/ 并实时按延迟排序；点击节点可切换，已保存账号会自动打开登录页并填入。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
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
                                .clickable {
                                    showSpeedDialog = false
                                    selectNode(url)
                                }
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
                            if (sameBase(activeBase, url)) {
                                HgemeMetaPill("当前", MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            } else if (fastestNode != null && sameBase(fastestNode.second, url)) {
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
                        onClick = {
                            fastestNode?.let {
                                showSpeedDialog = false
                                selectNode(it.second)
                            }
                        },
                        modifier = Modifier.weight(1.2f),
                    )
                    TextButton(
                        text = if (speedTesting) "测速中" else "重测",
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        onClick = { runSpeedTest() },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "关闭",
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        onClick = { showSpeedDialog = false },
                        modifier = Modifier.weight(0.9f),
                    )
                }
            }
        }
    }

    if (isActive && showCredDialog) {
        val initialCreds = remember(showCredDialog) { HgemeCredentialStore.loadCredentials() }
        var editUser by remember(showCredDialog) {
            mutableStateOf(HgemeCredentialStore.loadUsername().ifBlank { initialCreds?.first.orEmpty() })
        }
        var editPass by remember(showCredDialog) { mutableStateOf(initialCreds?.second.orEmpty()) }
        OverlayDialog(
            show = true,
            title = "挂了账号密码",
            onDismissRequest = { showCredDialog = false },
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
                                credRevision += 1
                                showCredDialog = false
                                onShowToast("已清除保存的账号密码")
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TextButton(
                        text = "取消",
                        colors = ButtonDefaults.textButtonColors(),
                        onClick = { showCredDialog = false },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "保存",
                        enabled = editUser.isNotBlank() && editPass.isNotBlank(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            if (HgemeCredentialStore.save(editUser.trim(), editPass)) {
                                credRevision += 1
                                openWebOnAuth = true
                                showCredDialog = false
                                onShowToast("已保存账号密码，登录页将自动填入")
                            } else {
                                onShowToast("保存失败，请重试")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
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
