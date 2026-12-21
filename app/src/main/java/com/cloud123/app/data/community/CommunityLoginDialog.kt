package com.cloud123.app.data.community

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

internal fun shouldInterceptCommunityMainFrameRequest(isMainFrame: Boolean, url: String?): Boolean =
    isMainFrame && !isAllowedCommunityWebViewUrl(url)

/** User completes the forum's own captcha flow; no password field or password persistence exists here. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CommunityLoginDialog(
    domain: String,
    onDismiss: () -> Unit,
    onLoggedIn: (CommunityCredentials) -> Unit,
) {
    CommunitySite.requireDomain(domain)
    val colors = MiuixTheme.colorScheme
    var webView by remember(domain) { mutableStateOf<WebView?>(null) }
    var hint by remember(domain) { mutableStateOf("请在网页中自行完成验证码和登录") }
    var canGoBack by remember(domain) { mutableStateOf(false) }
    var canGoForward by remember(domain) { mutableStateOf(false) }
    var loading by remember(domain) { mutableStateOf(true) }
    var loadProgress by remember(domain) { mutableIntStateOf(0) }
    var zoomPercent by remember(domain) { mutableIntStateOf(100) }
    var pageLoadFailed by remember(domain) { mutableStateOf(false) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    var pendingVerify by remember(domain) { mutableStateOf<Runnable?>(null) }
    val cancelPendingVerify: () -> Unit = {
        pendingVerify?.let(handler::removeCallbacks)
        pendingVerify = null
    }
    val scope = rememberCoroutineScope()
    var checking by remember(domain) { mutableStateOf(false) }
    val verifyCookies: () -> Unit = {
        if (!checking) scope.launch {
            checking = true
            hint = "正在向社区服务器验证登录状态…"
            val cookieHeader = runCatching {
                CommunitySessionStore.readWebViewCookieHeader(domain)
            }.getOrDefault("")
            val candidate = CommunitySessionStore.webViewCredentialsFromCookieHeader(cookieHeader)
            when (val result = verifyAndSaveCommunityLogin(
                candidate = candidate,
                verify = { CommunityApi.isLoggedIn(domain, it) },
                save = { CommunitySessionStore.saveWebViewCookies(domain, cookieHeader) },
            )) {
                is CommunityLoginCaptureResult.Saved -> {
                    hint = "登录状态已验证并保存"
                    onLoggedIn(result.credentials)
                }
                CommunityLoginCaptureResult.MissingCookies ->
                    hint = "尚未检测到有效社区 Cookie，请完成登录后再检查。已有登录状态保持不变"
                CommunityLoginCaptureResult.ServerRejected ->
                    hint = "服务器暂未确认登录，请完成登录后重试。已有登录状态保持不变"
                CommunityLoginCaptureResult.SaveFailed ->
                    hint = "登录状态保存失败，请重试。已有登录状态保持不变"
            }
            checking = false
        }
    }

    // 与臻影登录一致：全屏弹窗，键盘弹出时页面上移，不用小窗挤网页。
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true,
        ),
    ) {
        val dialogView = LocalView.current
        val window = (dialogView.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
        }
        Column(
            Modifier.fillMaxSize()
                .background(colors.background)
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(MiuixSymbols.close1, "关闭社区登录", tint = colors.onSurfaceVariantSummary)
                }
                Column(Modifier.weight(1f)) {
                    Text("社区官网登录", fontSize = 15.sp, color = colors.onSurfaceVariantSummary)
                    Text("仅在社区官网登录 · $domain", fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                }
                IconButton(
                    onClick = {
                        webView?.let { view ->
                            view.zoomOut()
                            val scale = view.scale
                            if (scale.isFinite() && scale > 0f) {
                                zoomPercent = (scale * 100f).roundToInt().coerceIn(25, 500)
                            }
                        }
                    },
                    enabled = zoomPercent > 25,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.remove1, "缩小网页", tint = colors.onSurfaceVariantSummary)
                }
                TextButton(
                    text = "$zoomPercent%",
                    onClick = {
                        webView?.let { view ->
                            view.settings.textZoom = 100
                            val scale = view.scale
                            if (scale.isFinite() && scale > 0f) view.zoomBy(1f / scale)
                        }
                        zoomPercent = 100
                    },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = colors.primary,
                    ),
                    insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    minWidth = 48.dp,
                )
                IconButton(
                    onClick = {
                        webView?.let { view ->
                            view.zoomIn()
                            val scale = view.scale
                            if (scale.isFinite() && scale > 0f) {
                                zoomPercent = (scale * 100f).roundToInt().coerceIn(25, 500)
                            }
                        }
                    },
                    enabled = zoomPercent < 500,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.add, "放大网页", tint = colors.onSurfaceVariantSummary)
                }
            }
            Row(
                Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { webView?.goBack() },
                    enabled = canGoBack,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.chevronBackward, "网页后退", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(
                    onClick = { webView?.goForward() },
                    enabled = canGoForward,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.chevronForward, "网页前进", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(
                    onClick = { webView?.reload() },
                    enabled = !loading && !checking,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.refresh, "刷新网页", tint = colors.onSurfaceVariantSummary)
                }
                Text(
                    hint,
                    Modifier.weight(1f).padding(start = 8.dp),
                    color = if (checking) colors.primary else colors.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
                TextButton(
                    text = if (checking) "检查中…" else "检查登录",
                    onClick = verifyCookies,
                    enabled = !checking,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = colors.primary,
                    ),
                    insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            if (loading || checking) {
                LinearProgressIndicator(
                    progress = if (loading) (loadProgress / 100f).coerceIn(0f, 1f) else 1f,
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
            } else {
                Spacer(Modifier.fillMaxWidth().height(2.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(viewContext).apply {
                            webView = this
                            isFocusable = true
                            isFocusableInTouchMode = true
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = false
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    return shouldBlockCommunityWebViewNavigation(
                                        request.isForMainFrame,
                                        request.url.toString(),
                                    )
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? {
                                    if (!shouldInterceptCommunityMainFrameRequest(request.isForMainFrame, request.url.toString())) {
                                        return null
                                    }
                                    handler.post {
                                        if (webView === view) {
                                            loading = false
                                            loadProgress = 0
                                            pageLoadFailed = true
                                            hint = "已拦截非社区域名跳转"
                                        }
                                    }
                                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    if (webView !== view) return
                                    cancelPendingVerify()
                                    if (shouldBlockCommunityWebViewNavigation(isMainFrame = true, url = url)) {
                                        loading = false
                                        loadProgress = 0
                                        pageLoadFailed = true
                                        hint = "已拦截非社区域名跳转"
                                        view.stopLoading()
                                        if (!url.equals("about:blank", ignoreCase = true)) {
                                            view.loadUrl("about:blank")
                                        }
                                        return
                                    }
                                    loading = true
                                    loadProgress = 0
                                    pageLoadFailed = false
                                    hint = "请在网页中自行完成验证码和登录"
                                    canGoBack = view.canGoBack()
                                    canGoForward = view.canGoForward()
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (webView !== view) return
                                    loading = false
                                    loadProgress = 100
                                    canGoBack = view.canGoBack()
                                    canGoForward = view.canGoForward()
                                    if (!isAllowedCommunityWebViewUrl(url)) {
                                        cancelPendingVerify()
                                        hint = "已拦截非社区域名跳转"
                                        return
                                    }
                                    CookieManager.getInstance().flush()
                                    val isLoginUrl = url.orEmpty().contains("user-login", ignoreCase = true)
                                    if (!pageLoadFailed) {
                                        view.evaluateJavascript(COMMUNITY_FORM_NAVIGATION_GUARD_SCRIPT, null)
                                        if (isLoginUrl) {
                                            // 登录页左侧是装饰图、右侧才是表单，手机上把装饰图藏掉并铺满表单。
                                            view.evaluateJavascript(LOGIN_PAGE_FIX_SCRIPT, null)
                                            hint = "请在网页中自行完成验证码和登录"
                                        } else {
                                            hint = "检测到登录跳转，正在验证登录状态…"
                                            cancelPendingVerify()
                                            val task = Runnable {
                                                pendingVerify = null
                                                verifyCookies()
                                            }
                                            pendingVerify = task
                                            handler.postDelayed(task, 350)
                                        }
                                    }
                                }

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                    if (webView !== view) return
                                    canGoBack = view.canGoBack()
                                    canGoForward = view.canGoForward()
                                }

                                override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                                    if (webView === view && newScale.isFinite() && newScale > 0f) {
                                        zoomPercent = (newScale * 100f).roundToInt().coerceIn(25, 500)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    if (webView === view && request.isForMainFrame) {
                                        cancelPendingVerify()
                                        pageLoadFailed = true
                                        loading = false
                                        loadProgress = 0
                                        hint = "网页加载失败，请检查网络后重试"
                                    }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    if (webView !== view) return
                                    loadProgress = newProgress.coerceIn(0, 100)
                                    loading = newProgress < 100
                                }
                            }
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                WebViewCompat.addDocumentStartJavaScript(
                                    this,
                                    COMMUNITY_FORM_NAVIGATION_GUARD_SCRIPT,
                                    communityWebViewAllowedOriginRules(),
                                )
                                loadUrl("${CommunitySite.baseUrl(domain)}/?user-login.htm")
                            } else {
                                loading = false
                                pageLoadFailed = true
                                hint = "系统 WebView 版本过旧，请更新 Android System WebView 后再登录"
                            }
                        }
                    },
                    update = { webView = it },
                )
            }
            Text(
                "仅保存此域名的社区会话 Cookie，不保存密码。",
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                color = colors.onSurfaceVariantSummary,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
    DisposableEffect(domain) {
        onDispose {
            cancelPendingVerify()
            handler.removeCallbacksAndMessages(null)
            webView?.let { view ->
                runCatching { CookieManager.getInstance().flush() }
                (view.parent as? ViewGroup)?.removeView(view)
                view.stopLoading()
                view.webChromeClient = null
                view.webViewClient = WebViewClient()
                view.destroy()
            }
            webView = null
        }
    }
}

private val COMMUNITY_FORM_NAVIGATION_GUARD_SCRIPT = run {
    val allowedHosts = CommunitySite.domains
        .flatMap { listOf(it, "www.$it") }
        .joinToString(",") { "\"$it\"" }
    """
        (function(){
            if(window.__cloud123CommunityFormGuard)return true;
            window.__cloud123CommunityFormGuard=true;
            var allowedHosts=[$allowedHosts];
            function isAllowedFormAction(form,submitter){
                try{
                    var target=new URL((submitter&&submitter.formAction)||form.action||window.location.href,window.location.href);
                    return target.protocol==='https:'&&(!target.port||target.port==='443')&&allowedHosts.indexOf(target.hostname.toLowerCase())>=0&&!target.username&&!target.password;
                }catch(error){return false;}
            }
            document.addEventListener('submit',function(event){
                if(!isAllowedFormAction(event.target,event.submitter)){
                    event.preventDefault();
                    event.stopImmediatePropagation();
                }
            },true);
            var originalSubmit=HTMLFormElement.prototype.submit;
            HTMLFormElement.prototype.submit=function(){
                if(!isAllowedFormAction(this,null))return;
                return originalSubmit.apply(this,arguments);
            };
            return true;
        })();
    """.trimIndent()
}

private const val LOGIN_PAGE_FIX_SCRIPT =
    "(function(){var f=document.getElementById('form')||document.querySelector('form[name=\"user-login\"]')||document.querySelector('form[action*=\"user-login.htm\"]');if(!f)return false;" +
        "if(!f.id)f.id='form';" +
        "var viewports=document.querySelectorAll('meta[name=\"viewport\"]');" +
        "if(!viewports.length){var created=document.createElement('meta');created.name='viewport';document.head.appendChild(created);viewports=[created];}" +
        "viewports.forEach(function(viewport){viewport.content='width=device-width, initial-scale=1, maximum-scale=5, user-scalable=yes';});" +
        "var styleId='community-login-mobile-fix';" +
        "if(!document.getElementById(styleId)){" +
        "var style=document.createElement('style');style.id=styleId;" +
        "style.textContent='html,body{height:auto!important;overflow-y:auto!important;padding:0!important;margin:0!important}' + " +
        "'header,.navbar,#footer,.bottom-nav,.background,.login-card-right-bg{display:none!important}' + " +
        "'.container,.col-lg-8{max-width:100%!important;width:100%!important;padding:0!important;margin:0!important}' + " +
        "'.row{margin:0!important}' + " +
        "'.card{overflow:visible!important;border:0!important;box-shadow:none!important}' + " +
        "'.login-card-right{height:auto!important;min-height:0!important;flex:0 0 100%!important;max-width:100%!important;width:100%!important;padding:1rem!important}' + " +
        "'.login-card-right .mt-5{margin-top:0!important}' + " +
        "'.login-card-right .my-5{margin-top:1rem!important;margin-bottom:1rem!important}' + " +
        "'#form .form-group{margin-bottom:.75rem!important}' + " +
        "'#captcha{min-height:44px}';" +
        "(document.head||document.documentElement).appendChild(style);}" +
        "setTimeout(function(){window.scrollTo(0,0);},300);return true;})()"
