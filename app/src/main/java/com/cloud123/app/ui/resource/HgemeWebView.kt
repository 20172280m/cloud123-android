package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.HgemeCredentialStore
import com.cloud123.app.core.buildHgemeAutofillScript
import com.cloud123.app.data.HgemeApi
import com.cloud123.app.data.HgemeFetchResult
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 保留的挂了站点 WebView 会话控制器：
 * - 切回原生界面时不销毁 WebView，而是通过同源 fetch() 复用用户已完成登录与验证的浏览器会话
 *   （共享 HttpOnly Cookie、真实 User-Agent、Client Hints 与 TLS/HTTP2 协议栈）；
 * - 不在后台 loadUrl，不执行、不破解、不绕过任何安全验证页面；fetch 收到验证页或未登录响应时直接交由上层提示网页登录。
 */
internal class HgemeWebSessionController {
    private data class FetchOutcome(
        val statusCode: Int,
        val body: String,
        val error: String? = null,
    )

    private var webView: WebView? = null
    private var attachedBridgeView: WebView? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<FetchOutcome>>()

    private val bridge = object {
        @JavascriptInterface
        fun onResult(id: String, status: Int, body: String) {
            pending.remove(id)?.complete(FetchOutcome(statusCode = status, body = body))
        }

        @JavascriptInterface
        fun onError(id: String, message: String) {
            pending.remove(id)?.complete(FetchOutcome(statusCode = 0, body = "", error = message))
        }
    }

    @SuppressLint("JavascriptInterface")
    fun attach(view: WebView) {
        webView = view
        runCatching { HgemeApi.setRuntimeUserAgent(view.settings.userAgentString) }
        if (attachedBridgeView !== view) {
            runCatching { view.addJavascriptInterface(bridge, BRIDGE_NAME) }
            attachedBridgeView = view
        }
    }

    fun currentUrl(): String = webView?.url.orEmpty()

    fun isSameOriginReady(baseUrl: String): Boolean {
        val target = HgemeApi.originOf(baseUrl)
        val current = HgemeApi.originOf(currentUrl())
        return webView != null && target.isNotBlank() && target.equals(current, ignoreCase = true)
    }

    fun goBack() { webView?.goBack() }
    fun goForward() { webView?.goForward() }
    fun reload() { webView?.reload() }

    /**
     * 读取 WebView 当前页面 JS 内存中的 `window._obj` 快照（不含 Cookie/密码等敏感信息），
     * 用于在用户点「进入原生」时直接解析，避免 outerHTML 正则脆弱与二次 fetch 被校验拦截。
     */
    suspend fun readLiveHomeSnapshot(expectedOrigin: String, maxBytes: Int): HgemeLiveSnapshot? {
        val cleanExpected = HgemeApi.originOf(expectedOrigin)
        if (cleanExpected.isBlank()) return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<FetchOutcome>()
        val started = withContext(Dispatchers.Main.immediate) {
            val wv = webView ?: return@withContext false
            val curOrigin = HgemeApi.originOf(wv.url.orEmpty())
            if (!curOrigin.equals(cleanExpected, ignoreCase = true)) return@withContext false
            pending[reqId] = deferred
            val idJson = JSONObject.quote(reqId)
            val js = "(function(){try{" +
                "var oLex=null;try{if(typeof _obj==='object'&&_obj)oLex=_obj;}catch(e){}" +
                "var oWin=(typeof window._obj==='object'&&window._obj)?window._obj:null;" +
                "var o=oLex||oWin;" +
                "var oSrc=oLex?'lexical':(oWin?'window':'none');" +
                "var h=(o&&o.header)?o.header:null;" +
                "var u=(h&&h.u!==undefined)?h.u:null;" +
                "var uDesc=u===null?'null':(Array.isArray(u)?'array('+u.length+')':(typeof u==='object'?'object('+Object.keys(u).length+')':typeof u));" +
                "var il=(o&&o.inlist!==undefined)?o.inlist:null;" +
                "var ilDesc=il===null?'null':(Array.isArray(il)?'array('+il.length+')':typeof il);" +
                "var payload={path:location.pathname||'/',title:document.title||'',hasObj:!!o,oSrc:oSrc," +
                "objKeys:o?Object.keys(o).slice(0,20):[],uDesc:uDesc,inlistDesc:ilDesc," +
                "header:h,banner:(o&&o.banner)?o.banner:null,inlist:il};" +
                "window.$BRIDGE_NAME.onResult($idJson,200,JSON.stringify(payload));" +
                "}catch(e){window.$BRIDGE_NAME.onError($idJson,String(e&&e.message||e));}})();"
            wv.evaluateJavascript(js, null)
            true
        }
        if (!started) return null
        return try {
            val outcome = withTimeoutOrNull(4_000L) { deferred.await() } ?: return null
            if (outcome.error != null || outcome.statusCode != 200) return null
            if (outcome.body.toByteArray(Charsets.UTF_8).size > maxBytes) return null
            val obj = runCatching { JSONObject(outcome.body) }.getOrNull() ?: return null
            val keysArr = obj.optJSONArray("objKeys")
            val keys = buildList {
                if (keysArr != null) for (i in 0 until keysArr.length()) {
                    keysArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            val src = obj.optString("oSrc").ifBlank { "none" }
            HgemeLiveSnapshot(
                path = obj.optString("path").ifBlank { "/" },
                title = obj.optString("title").take(40),
                hasObj = obj.optBoolean("hasObj", false),
                objKeys = keys,
                userDesc = obj.optString("uDesc").ifBlank { "null" },
                inlistDesc = obj.optString("inlistDesc").ifBlank { "null" },
                rawJson = outcome.body,
                extra = "src=$src",
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            pending.remove(reqId)
        }
    }

    /**
     * 若可见 WebView 当前正停留在目标站点的首页（`/`），直接读取当前页面 DOM HTML 作为快照，
     * 避免用户登录完毕点「进入原生」时再次发请求被拦截或闪回登录页。
     */
    suspend fun readCurrentHomeSnapshot(expectedOrigin: String, maxBytes: Int): String? {
        val cleanExpected = HgemeApi.originOf(expectedOrigin)
        if (cleanExpected.isBlank()) return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<FetchOutcome>()
        val started = withContext(Dispatchers.Main.immediate) {
            val wv = webView ?: return@withContext false
            val curUrl = wv.url.orEmpty()
            val curOrigin = HgemeApi.originOf(curUrl)
            val path = runCatching { URI(curUrl).path }.getOrNull().orEmpty()
            if (!curOrigin.equals(cleanExpected, ignoreCase = true)) return@withContext false
            if (path.isNotEmpty() && path != "/") return@withContext false
            pending[reqId] = deferred
            val idJson = JSONObject.quote(reqId)
            val js = "(function(){try{" +
                "var h=document.documentElement?document.documentElement.outerHTML:'';" +
                "window.$BRIDGE_NAME.onResult($idJson,200,h);" +
                "}catch(e){window.$BRIDGE_NAME.onError($idJson,String(e&&e.message||e));}})();"
            wv.evaluateJavascript(js, null)
            true
        }
        if (!started) return null
        return try {
            val outcome = withTimeoutOrNull(4_000L) { deferred.await() } ?: return null
            if (outcome.error != null || outcome.statusCode != 200) return null
            if (outcome.body.toByteArray(Charsets.UTF_8).size > maxBytes) return null
            outcome.body.takeIf { it.isNotBlank() }
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            pending.remove(reqId)
        }
    }

    /** 在已保留 WebView 内执行同源 GET fetch；若当前 WebView 不在目标同源则返 null 交由 OkHttp 回退。 */
    suspend fun fetchSameOrigin(url: String, referer: String, maxBytes: Int): HgemeFetchResult? {
        val targetOrigin = HgemeApi.originOf(url)
        if (targetOrigin.isBlank()) return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<FetchOutcome>()
        val started = withContext(Dispatchers.Main.immediate) {
            val wv = webView ?: return@withContext false
            val curOrigin = HgemeApi.originOf(wv.url.orEmpty())
            if (!curOrigin.equals(targetOrigin, ignoreCase = true)) return@withContext false
            pending[reqId] = deferred
            val script = buildSameOriginFetchScript(
                requestId = reqId,
                url = url,
                referer = referer,
                targetOrigin = targetOrigin,
            )
            wv.evaluateJavascript(script, null)
            true
        }
        if (!started) return null
        return try {
            val outcome = withTimeoutOrNull(20_000L) { deferred.await() }
                ?: throw IOException("挂了站点请求超时")
            if (outcome.error != null) {
                if (outcome.error == "CROSS_ORIGIN") return null
                throw IOException("挂了站点请求失败：${outcome.error}")
            }
            if (outcome.body.toByteArray(Charsets.UTF_8).size > maxBytes) {
                throw ApiException("挂了站点返回内容过大")
            }
            HgemeFetchResult(statusCode = outcome.statusCode, body = outcome.body)
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            pending.remove(reqId)
        }
    }

    fun dispose() {
        val err = FetchOutcome(statusCode = 0, body = "", error = "会话已关闭")
        pending.values.forEach { it.complete(err) }
        pending.clear()
        val wv = webView
        webView = null
        attachedBridgeView = null
        if (wv != null) {
            runCatching { CookieManager.getInstance().flush() }
            runCatching {
                wv.removeJavascriptInterface(BRIDGE_NAME)
                wv.stopLoading()
                wv.destroy()
            }
        }
    }

    companion object {
        const val BRIDGE_NAME = "__cloud123HgBridge"

        internal fun buildSameOriginFetchScript(
            requestId: String,
            url: String,
            referer: String,
            targetOrigin: String,
        ): String {
            val idJson = JSONObject.quote(requestId)
            val urlJson = JSONObject.quote(url)
            val originJson = JSONObject.quote(targetOrigin)
            val safeRef = referer.takeIf { HgemeApi.originOf(it).equals(targetOrigin, ignoreCase = true) }.orEmpty()
            val refJson = JSONObject.quote(safeRef)
            val accept = if ("/res/" in url) "application/json, text/plain, */*" else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            val acceptJson = JSONObject.quote(accept)
            return "(function(){" +
                "var id=$idJson,u=$urlJson,o=$originJson,ref=$refJson,acc=$acceptJson;" +
                "try{if(window.location.origin!==o){window.$BRIDGE_NAME.onError(id,'CROSS_ORIGIN');return;}}catch(e){window.$BRIDGE_NAME.onError(id,'CROSS_ORIGIN');return;}" +
                "var ac=(typeof AbortController!=='undefined')?new AbortController():null;" +
                "var tm=ac?setTimeout(function(){try{ac.abort();}catch(e){}},18000):null;" +
                "var opts={method:'GET',credentials:'same-origin',cache:'no-store',headers:{'Accept':acc}};" +
                "if(ac)opts.signal=ac.signal;" +
                "if(ref)opts.referrer=ref;" +
                "fetch(u,opts).then(function(r){" +
                "return r.text().then(function(txt){if(tm)clearTimeout(tm);window.$BRIDGE_NAME.onResult(id,r.status,txt);});" +
                "}).catch(function(e){if(tm)clearTimeout(tm);window.$BRIDGE_NAME.onError(id,String(e&&e.message||e||'fetch failed'));});" +
                "})();"
        }
    }
}

internal data class HgemeLiveSnapshot(
    val path: String,
    val title: String,
    val hasObj: Boolean,
    val objKeys: List<String>,
    val userDesc: String,
    val inlistDesc: String,
    val rawJson: String,
    val extra: String = "",
) {
    fun summary(): String = buildString {
        append("path=$path title=${title.ifBlank { "-" }} obj=${if (hasObj) objKeys.joinToString(",") else "none"} u=$userDesc inlist=$inlistDesc")
        if (extra.isNotBlank()) append(" [$extra]")
    }
}

/**
 * 挂了站点可保留 WebView 宿主：
 * - 始终挂载在同一组合槽位，隐藏时不会销毁，保留已完成登录与验证的浏览器上下文；
 * - 仅在 [visible] 为 true 时加载 [startUrl] 并执行登录自动填表；
 * - 点击页面里的 `magnet:` / `ed2k://` / `thunder://` 链接时拦截并交给云盘保存面板。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun HgemeWebViewPane(
    controller: HgemeWebSessionController,
    startUrl: String,
    loadSeq: Int,
    visible: Boolean,
    modifier: Modifier = Modifier,
    onUrlChanged: (String) -> Unit,
    onTitleChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onNavStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var lastAutofillUrl by remember { mutableStateOf("") }
    var lastLoadedSeq by remember { mutableIntStateOf(-1) }
    var lastLoginHintOrigin by remember { mutableStateOf("") }
    val visibleState = remember { mutableStateOf(visible) }
    visibleState.value = visible

    fun tryAutofillLogin(view: WebView?, pageUrl: String?) {
        if (!visibleState.value) return
        val creds = HgemeCredentialStore.loadCredentials() ?: return
        val target = pageUrl.orEmpty()
        if (view == null || target.isBlank()) return
        val script = buildHgemeAutofillScript(creds.first, creds.second)
        listOf(300L, 1200L).forEach { delayMs ->
            view.postDelayed({
                if (!visibleState.value || lastAutofillUrl == target) return@postDelayed
                view.evaluateJavascript(script) { raw ->
                    if (raw?.contains("filled") == true && lastAutofillUrl != target) {
                        lastAutofillUrl = target
                        onShowToast("已自动填入保存的账号密码")
                    }
                }
            }, delayMs)
        }
    }

    fun handleOfflineLink(rawLink: String) {
        val link = rawLink.trim()
        if (link.isBlank()) return
        val title = extractLinkDisplayName(link).ifBlank { pageTitle.ifBlank { "来自挂了站点的资源" } }
        onPickItem(
            ResourceSearchItem(
                id = "hgeme_${link.hashCode()}",
                sourceId = "hgeme",
                sourceName = "hgeme",
                title = title,
                magnet = link,
                dateText = "",
                detailUrl = currentUrl,
            ),
        )
    }

    LaunchedEffect(visible, loadSeq, startUrl, webViewRef) {
        if (!visible) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        if (lastLoadedSeq != loadSeq || (wv.url.isNullOrBlank() && startUrl.isNotBlank())) {
            lastLoadedSeq = loadSeq
            lastAutofillUrl = ""
            currentUrl = startUrl
            onUrlChanged(startUrl)
            onTitleChanged("")
            wv.loadUrl(startUrl)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
                controller.attach(this)
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        val t = title.orEmpty()
                        pageTitle = t
                        onTitleChanged(t)
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val raw = request?.url?.toString().orEmpty()
                        if (isOfflineProtocolLink(raw)) {
                            handleOfflineLink(raw)
                            return true
                        }
                        val lower = raw.lowercase()
                        if (lower.startsWith("http://") || lower.startsWith("https://")) {
                            return false
                        }
                        return true
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (!url.isNullOrBlank()) {
                            currentUrl = url
                            onUrlChanged(url)
                        }
                        onNavStateChanged(view?.canGoBack() == true, view?.canGoForward() == true)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (!url.isNullOrBlank()) {
                            currentUrl = url
                            onUrlChanged(url)
                        }
                        onNavStateChanged(view?.canGoBack() == true, view?.canGoForward() == true)
                        runCatching { CookieManager.getInstance().flush() }
                        tryAutofillLogin(view, url)
                        if (visibleState.value && view != null && !url.isNullOrBlank()) {
                            val origin = HgemeApi.originOf(url)
                            if (origin.isNotBlank() && origin != lastLoginHintOrigin && !HgemeApi.isNavBase(url)) {
                                view.evaluateJavascript(
                                    "(function(){var o=null;try{if(typeof _obj==='object'&&_obj)o=_obj;}catch(e){}if(!o)o=window._obj;if(!o)return '';var hasU=!!(o.header&&o.header.u&&typeof o.header.u==='object'&&Object.keys(o.header.u).length>0);if(hasU)return 'logged';var hasList=Array.isArray(o.inlist)&&o.inlist.length>0;var hasBanner=!!(o.banner&&Array.isArray(o.banner.i)&&o.banner.i.length>0);return (hasList||hasBanner)?'ready':'';})()",
                                ) { raw ->
                                    val clean = raw?.trim()?.trim('"').orEmpty()
                                    if ((clean == "logged" || clean == "ready") && visibleState.value && origin != lastLoginHintOrigin) {
                                        lastLoginHintOrigin = origin
                                        val msg = if (clean == "logged") {
                                            "已检测到登录，点上方「进入原生」即可切换原生界面"
                                        } else {
                                            "首页已就绪，点上方「进入原生」即可切换原生界面"
                                        }
                                        onShowToast(msg)
                                    }
                                }
                            }
                        }
                    }
                }
                setDownloadListener { url, _, _, _, _ ->
                    when {
                        isOfflineProtocolLink(url) -> handleOfflineLink(url)
                        url.startsWith("http", ignoreCase = true) -> onShowToast("已拦截文件下载，可在外部浏览器打开")
                    }
                }
                webViewRef = this
            }
        },
        update = { view ->
            webViewRef = view
            controller.attach(view)
        },
    )
}

@Composable
internal fun HgemeWebToolbar(
    pageTitle: String,
    currentUrl: String,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onClose: () -> Unit,
    onEnterNative: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WebToolbarIcon(MiuixSymbols.close1, "关闭网页", enabled = true, onClick = onClose)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageTitle.ifBlank { "挂了网页" },
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val host = runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty()
                if (host.isNotBlank()) {
                    Text(
                        text = host,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "进入原生",
                color = MiuixTheme.colorScheme.onPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.primary)
                    .clickable(onClick = onEnterNative)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
            WebToolbarIcon(MiuixSymbols.chevronBackward, "后退", enabled = canGoBack, onClick = onBack)
            WebToolbarIcon(MiuixSymbols.chevronForward, "前进", enabled = canGoForward, onClick = onForward)
            WebToolbarIcon(MiuixSymbols.refresh, "刷新", enabled = true, onClick = onRefresh)
            WebToolbarIcon(
                MiuixSymbols.link,
                "外部浏览器打开",
                enabled = currentUrl.startsWith("http", ignoreCase = true),
                onClick = onOpenExternal,
            )
        }

        if (progress in 1..99) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress / 100f)
                        .height(2.dp)
                        .background(MiuixTheme.colorScheme.primary),
                )
            }
        } else {
            Box(modifier = Modifier.height(2.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun WebToolbarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.surface)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
            modifier = Modifier.size(16.dp),
        )
    }
}

internal fun isOfflineProtocolLink(raw: String): Boolean {
    val lower = raw.trim().lowercase()
    return lower.startsWith("magnet:") || lower.startsWith("ed2k://") || lower.startsWith("thunder://")
}

internal fun extractLinkDisplayName(raw: String): String {
    if (!raw.startsWith("magnet:", ignoreCase = true)) return ""
    val match = Regex("[?&]dn=([^&]+)", RegexOption.IGNORE_CASE).find(raw) ?: return ""
    return runCatching { URLDecoder.decode(match.groupValues[1], Charsets.UTF_8.name()).trim() }
        .getOrDefault(match.groupValues[1].trim())
}
