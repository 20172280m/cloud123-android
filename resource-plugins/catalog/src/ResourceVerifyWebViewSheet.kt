package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可见的磁力站点人工验证页：
 * - 由用户完成登录与验证。仅从账号管理打开的同站登录页可使用用户已保存的本机账号；
 * - 用户在网页中亲自完成验证并看到正常结果后，将当前域名 Cookie 与 User-Agent 写回
 *   [ResourceSourcePrefs]，并触发返回后自动重试检索。
 */
@Composable
internal fun ResourceVerifyWebViewOverlay(
    source: ResourceSource,
    verifyUrl: String,
    loginTarget: PluginLoginTarget? = null,
    onDismiss: () -> Unit,
    onVerified: (savedCookie: Boolean) -> Unit,
) {
    val cleanUrl = remember(verifyUrl, source.baseUrl) {
        verifyUrl.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: source.baseUrl.trim()
    }
    var attempt by remember(cleanUrl) { mutableIntStateOf(0) }
    key(cleanUrl, attempt) {
        VerifyBrowser(source, cleanUrl, loginTarget, attempt > 0, { attempt++ }, onDismiss, onVerified)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VerifyBrowser(
    source: ResourceSource,
    cleanUrl: String,
    loginTarget: PluginLoginTarget?,
    compatibility: Boolean,
    retry: () -> Unit,
    onDismiss: () -> Unit,
    onVerified: (Boolean) -> Unit,
) {
    val approved = loginTarget?.takeIf { source.id == "ext_catalog" && it.matches(cleanUrl) && it.origin == pluginOrigin(source.baseUrl) }
    val initialIsLogin = remember(cleanUrl) { approved != null || ExtSourcePluginEngine.isLoginRedirectUrl(cleanUrl) }
    val scope = rememberCoroutineScope()
    var fillJob by remember { mutableStateOf<Job?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var page by remember { mutableStateOf(VerifyNavigation(cleanUrl)) }
    var committed by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    val isPlugin = source.id == "ext_catalog"
    val origin = pluginOrigin(source.baseUrl)
    var progress by remember { mutableIntStateOf(0) }
    var accountConfirmed by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var hadLoginForm by remember { mutableStateOf(initialIsLogin) }
    fun begin(next: VerifyNavigation) {
        if (finished || page.error.isNotEmpty() || page === next) return
        fillJob?.cancel()
        committed = false
        page = next
        accountConfirmed = false
        progress = 0
    }
    fun finish() {
        if (finished || !page.ready) return
        val target = page.url
        if (isPlugin && (origin.isBlank() || pluginOrigin(target) != origin)) {
            statusText = "请返回原站点完成登录"
            return
        }
        if (isPlugin && ExtSourcePluginEngine.isLoginRedirectUrl(target) && !accountConfirmed) {
            statusText = "尚未登录，请先在下方网页完成登录"
            return
        }
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie(target).orEmpty()
        if (cookie.isBlank()) {
            statusText = "尚未收到站点确认，请在网页内完成后重试"
            return
        }
        // 只使用浏览器为当前站点提供的状态。关闭、返回或跳转到其它网站时不写入。
        ResourceSourcePrefs.saveSiteVerification(target, cookie, webView?.settings?.userAgentString.orEmpty())
        if (isPlugin && accountConfirmed) PluginAccountStatus.confirm(target)
        finished = true
        onVerified(true)
        onDismiss()
    }
    BackHandler {
        val view = webView
        if (page.error.isEmpty() && view != null && view.canGoBack()) view.goBack() else onDismiss()
    }
    DisposableEffect(Unit) {
        onDispose {
            finished = true
            fillJob?.cancel()
        }
    }
    LaunchedEffect(page.id, page.loading) {
        if (page.loading) {
            delay(18_000)
            page = page.timedOut()
        }
    }
    // 首帧可能只是背景。给异步表单留出时间，切页、关闭或出错时取消旧文档的检查。
    LaunchedEffect(page.id, committed, page.error) {
        if (!committed || !page.loading) return@LaunchedEffect
        val view = webView ?: return@LaunchedEffect
        val id = page.id
        val target = page.url
        fun current() = !finished && page.id == id && page.error.isEmpty() && view === webView && view.url == target
        for (pause in listOf(0L, 250L, 500L, 1_000L, 1_500L, 2_000L)) {
            delay(pause)
            if (!current()) return@LaunchedEffect
            val marker = view.documentMarker()
            if (!current()) return@LaunchedEffect
            page = page.inspected(id, marker != null && marker != "empty")
            if (!page.ready) continue
            view.redrawLogin(id, ::current)
            if (!isPlugin) {
                statusText = "验证后点右上角「完成」"
                return@LaunchedEffect
            }
            if (pluginOrigin(target) != origin) {
                statusText = "正在其它站点，请返回原站完成登录"
                return@LaunchedEffect
            }
            if (canAdjustLoginLayout(origin, target, marker)) {
                view.evaluateJavascript(loginLayoutScript(origin)) { if (current()) view.redrawLogin(id, ::current) }
            }
            if (ExtSourcePluginEngine.isLoginRedirectUrl(target) || marker == "form") hadLoginForm = true
            accountConfirmed = marker == "signed"
            statusText = when {
                accountConfirmed -> "已确认网页登录"
                hadLoginForm -> "请在下方网页完成登录"
                else -> "验证后点右上角「完成」"
            }
            if (accountConfirmed && hadLoginForm) finish()
            else if (!accountConfirmed && approved != null && approved.matches(target)) {
                fillJob = scope.launch {
                    fillPluginLogin(view, approved, { current() && !accountConfirmed }) {
                        statusText = it
                        view.redrawLogin(id, ::current)
                    }
                }
            }
            return@LaunchedEffect
        }
        page = page.timedOut()
    }

    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 3.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ExtHeaderIconBtn(MiuixSymbols.close1, "关闭", colors.onSurface, onClick = onDismiss, boxSize = 48.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = verifyHeading(source.name, isPlugin),
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        page.loading -> "正在打开网页…"
                        page.error.isNotEmpty() -> "网页未加载"
                        else -> statusText
                    },
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (page.ready) {
                ExtHeaderIconBtn(MiuixSymbols.refresh, "刷新", colors.onSurface, boxSize = 48.dp, iconSize = 21.dp,
                    onClick = {
                        webView?.apply {
                            begin(page.started(page.url))
                            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            reload()
                        }
                    })
                Box(
                    Modifier.height(48.dp).widthIn(min = 64.dp).clip(CircleShape).clickable { finish() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("完成", color = colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(colors.primary, CircleShape).padding(horizontal = 18.dp, vertical = 7.dp))
                }
            }
        }
        HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
        if (page.loading) Box(Modifier.fillMaxWidth().height(2.dp).background(colors.dividerLine)) {
            Box(Modifier.fillMaxWidth((progress / 100f).coerceIn(0.02f, 1f)).height(2.dp).background(colors.primary))
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (page.error.isEmpty()) AndroidView<View>(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val browser = try {
                        WebView(ctx)
                    } catch (_: RuntimeException) {
                        page = page.failed("无法启动网页，请更新系统 WebView")
                        return@AndroidView View(ctx)
                    }
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    browser.apply {
                        webView = this
                        setBackgroundColor(android.graphics.Color.WHITE)
                        if (compatibility) setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        cm.setAcceptThirdPartyCookies(this, !isPlugin)
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                if (view === webView && page.loading) progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val uri = request.url
                                if (uri.scheme?.lowercase() !in setOf("https", "http")) return true
                                val target = uri.toString()
                                if (view === webView && target.substringBefore('#') != page.url.substringBefore('#')) {
                                    begin(page.started(target))
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                if (view === webView && !url.isNullOrBlank()) begin(page.pageStarted(url))
                            }

                            private fun inspect(view: WebView, url: String?) {
                                if (view !== webView || url.isNullOrBlank() || view.url != url) return
                                if (page.url != url && page.loading) begin(page.started(url))
                                if (page.url == url) committed = true
                            }

                            override fun onPageCommitVisible(view: WebView, url: String?) = inspect(view, url)
                            override fun onPageFinished(view: WebView, url: String?) = inspect(view, url)

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (view === webView) page = page.httpError(request.url.toString(), response.statusCode, request.isForMainFrame)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (!request.isForMainFrame || view !== webView || request.url.toString() != page.url) return
                                page = page.failed(when (error.errorCode) {
                                    ERROR_FAILED_SSL_HANDSHAKE -> "无法建立安全连接"
                                    ERROR_TIMEOUT -> "网页加载超时，请检查网络后重试"
                                    ERROR_HOST_LOOKUP -> "找不到站点，请检查网络或站源地址"
                                    else -> "网页连接失败，请检查网络后重试"
                                })
                            }

                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                if (view === webView) {
                                    webView = null
                                    page = page.failed("网页显示中断")
                                }
                                return true
                            }
                        }
                        loadUrl(cleanUrl)
                    }
                },
                onRelease = { view ->
                    fillJob?.cancel()
                    webView = null
                    (view as? WebView)?.destroy()
                },
            )
            if (!page.ready) Column(
                Modifier.fillMaxSize().background(colors.background)
                    .then(if (page.loading) Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                    } else Modifier)
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                if (page.loading) {
                    CircularProgressIndicator(size = 26.dp, strokeWidth = 2.dp)
                    Text("正在加载网页…", color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
                } else {
                    Text(page.error, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    TextButton(text = "重新加载", onClick = retry, colors = ButtonDefaults.textButtonColorsPrimary())
                }
            }
        }
    }
}

/** 只传回文档标志，不传回正文、输入值或链接。 */
private suspend fun WebView.documentMarker(): String? = suspendCancellableCoroutine { result ->
    evaluateJavascript("""(function(){
        const body = document.body;
        if (!body || !body.getClientRects().length || getComputedStyle(body).visibility === 'hidden' ||
            getComputedStyle(body).opacity === '0') return 'empty';
        const visible = node => node.getClientRects().length && getComputedStyle(node).visibility === 'visible';
        if (!body.innerText.trim() && !Array.from(body.querySelectorAll('input,button,iframe,img,video,canvas,svg')).some(visible)) return 'empty';
        if (document.querySelector('form input[type=password]')) return 'form';
        if (document.querySelector('a[href*="/logout"],form[action*="/logout"],a[href*="/sign_out"],a[href*="/signout"],a[href*="/sign-out"]')) return 'signed';
        return 'content';
    })()""") { value ->
        if (result.isActive) result.resume(value?.trim('"')?.takeIf { it in setOf("form", "signed", "content", "empty") })
    }
}
