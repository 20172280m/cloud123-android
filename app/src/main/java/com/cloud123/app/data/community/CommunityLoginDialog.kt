package com.cloud123.app.data.community

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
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
    onValidationFailed: () -> Unit,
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
            val candidate = runCatching { CommunitySessionStore.webViewCredentials(domain) }.getOrNull()
            val valid = candidate != null && runCatching { CommunityApi.isLoggedIn(domain, candidate) }.getOrDefault(false)
            if (valid && candidate != null) {
                // saveWebViewCookies returns null when the cookie pair is not
                // persistable; that is a failure, not a successful login.
                val saved = runCatching {
                    CommunitySessionStore.saveWebViewCookies(domain, CookieManager.getInstance().getCookie(CommunitySite.baseUrl(domain)).orEmpty())
                }.getOrNull()
                if (saved != null) {
                    hint = "登录状态已验证并保存"
                    onLoggedIn(saved)
                } else {
                    hint = "登录状态保存失败，请重试"
                }
            } else {
                // Auto-validation failure must not clear the stored session or
                // the WebView cookies; the user may just not have logged in yet.
                onValidationFailed()
                hint = if (candidate == null) "尚未检测到有效社区 Cookie，请完成登录后再检查" else "服务器未确认登录，原登录状态已保留，请在此页面重新登录后重试"
            }
            checking = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().height(660.dp).clip(RoundedCornerShape(24.dp))
                .background(MiuixTheme.colorScheme.surface).padding(14.dp),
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
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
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
