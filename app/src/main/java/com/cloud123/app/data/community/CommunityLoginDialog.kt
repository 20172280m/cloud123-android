package com.cloud123.app.data.community

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView

/** User completes the forum's own captcha flow; no password field or password persistence exists here. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CommunityLoginDialog(
    domain: String,
    onDismiss: () -> Unit,
    onLoggedIn: (CommunityCredentials) -> Unit,
) {
    CommunitySite.requireDomain(domain)
    var webView by remember(domain) { mutableStateOf<WebView?>(null) }
    var hint by remember(domain) { mutableStateOf("请在网页中自行完成验证码和登录") }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val scope = rememberCoroutineScope()
    var checking by remember(domain) { mutableStateOf(false) }
    val verifyCookies: () -> Unit = {
        if (!checking) scope.launch {
            checking = true
            hint = "正在向社区服务器验证登录状态…"
            val cookieHeader = runCatching {
                CookieManager.getInstance().getCookie(CommunitySite.baseUrl(domain)).orEmpty()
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
                .background(MiuixTheme.colorScheme.surface).imePadding().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("社区登录 · $domain", Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface)
                Button(onClick = onDismiss) { Text("关闭") }
            }
            Text(hint, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)),
                factory = { viewContext ->
                    CookieManager.getInstance().setAcceptCookie(true)
                    WebView(viewContext).apply {
                        webView = this
                        isFocusable = true
                        isFocusableInTouchMode = true
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // 与臻影一致按手机宽度排版；不设宽视口时社区登录页会按
                        // 桌面宽度排，左侧装饰图占满、登录表单被挤到看不见。
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val host = request.url.host.orEmpty().lowercase()
                                return host !in CommunitySite.domains && CommunitySite.domains.none { host == "www.$it" }
                            }
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                hint = "请在网页中自行完成验证码和登录"
                            }
                            override fun onPageFinished(view: WebView, url: String?) {
                                super.onPageFinished(view, url)
                                // 登录页左侧是装饰图、右侧才是表单，手机上把装饰图
                                // 藏掉、表单撑满并滚到表单处，和臻影修弹窗同理。
                                view.evaluateJavascript(LOGIN_PAGE_FIX_SCRIPT, null)
                                CookieManager.getInstance().flush()
                                handler.postDelayed({ verifyCookies() }, 350)
                            }
                        }
                        loadUrl("${CommunitySite.baseUrl(domain)}/?user-login.htm")
                    }
                },
                update = { webView = it },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { webView?.reload() }, modifier = Modifier.weight(1f), enabled = !checking) { Text("刷新") }
                Button(onClick = verifyCookies, modifier = Modifier.weight(1f), enabled = !checking) { Text(if (checking) "验证中" else "检查登录") }
            }
            Text("仅保存此域名的社区会话 Cookie，不保存密码。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
    DisposableEffect(domain) {
        onDispose {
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

private const val LOGIN_PAGE_FIX_SCRIPT =
    "(function(){var f=document.getElementById('form');if(!f)return false;" +
        "var card=f.closest('.card');if(card){card.style.width='100%';card.style.margin='0';}" +
        "document.querySelectorAll('.background,.login-card-right-bg').forEach(function(e){e.style.display='none';});" +
        "var right=document.querySelector('.login-card-right');" +
        "if(right){right.style.flex='0 0 100%';right.style.maxWidth='100%';right.style.width='100%';}" +
        "setTimeout(function(){f.scrollIntoView({block:'start'});},300);return true;})()"
