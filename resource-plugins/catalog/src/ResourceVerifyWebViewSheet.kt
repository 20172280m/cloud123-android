package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.webkit.CookieManager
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可见的磁力站点人工验证页：
 * - 由用户完成登录与验证。仅从账号管理打开的同站登录页可使用用户已保存的本机账号；
 * - 用户在网页中亲自完成验证并看到正常结果后，将当前域名 Cookie 与 User-Agent 写回
 *   [ResourceSourcePrefs]，并触发返回后自动重试检索。
 */
@SuppressLint("SetJavaScriptEnabled")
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
    val approved = loginTarget?.takeIf { source.id == "ext_catalog" && it.matches(cleanUrl) && it.origin == pluginOrigin(source.baseUrl) }
    val initialIsLogin = remember(cleanUrl) { approved != null || ExtSourcePluginEngine.isLoginRedirectUrl(cleanUrl) }
    val scope = rememberCoroutineScope()
    var fillJob by remember { mutableStateOf<Job?>(null) }
    var fillStarted by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var statusText by remember(cleanUrl) {
        mutableStateOf(
            if (initialIsLogin) {
                "请登录站点账号，登录完成后点右上角「完成并重试」"
            } else {
                "请亲自完成页面验证，看到正常内容后点右上角「完成并重试」"
            },
        )
    }
    var currentPageUrl by remember { mutableStateOf(cleanUrl) }
    val isPlugin = source.id == "ext_catalog"
    val origin = pluginOrigin(source.baseUrl)
    var progress by remember { mutableIntStateOf(0) }
    var accountConfirmed by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var hadLoginForm by remember { mutableStateOf(initialIsLogin) }
    fun finish() {
        if (finished) return
        val target = currentPageUrl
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
        if (view != null && view.canGoBack()) view.goBack() else onDismiss()
    }
    DisposableEffect(Unit) {
        onDispose {
            finished = true
            fillJob?.cancel()
            webView?.apply { stopLoading(); webChromeClient = null; destroy() }
            webView = null
        }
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
                .padding(horizontal = Space.sm, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MiuixSymbols.close1, "关闭", tint = colors.onSurface, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isPlugin) "${source.name} · 网页登录" else "${source.name} 网页验证",
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loading) {
                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
            } else {
                Text(
                    text = "刷新",
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable { webView?.reload() }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            Text(
                text = "完成并重试",
                color = colors.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(enabled = !loading) { finish() }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
        if (loading) Box(Modifier.fillMaxWidth().height(2.dp).background(colors.dividerLine)) {
            Box(Modifier.fillMaxWidth((progress / 100f).coerceIn(0.02f, 1f)).height(2.dp).background(colors.primary))
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    WebView(ctx).apply {
                        webView = this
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
                                progress = newProgress
                                if (newProgress >= 95) loading = false
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (!request.isForMainFrame) return false
                                return uri.scheme?.lowercase() !in setOf("https", "http")
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                fillJob?.cancel()
                                fillStarted = false
                                loading = true
                                accountConfirmed = false
                                progress = 0
                                if (!url.isNullOrBlank()) currentPageUrl = url
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                val targetUrl = url.orEmpty().ifBlank { currentPageUrl }
                                currentPageUrl = targetUrl
                                if (!isPlugin) {
                                    statusText = "完成页面验证后，请点右上角重试"
                                    return
                                }
                                if (pluginOrigin(targetUrl) != origin) {
                                    statusText = "正在其它站点，请返回原站完成登录"
                                    return
                                }
                                if (ExtSourcePluginEngine.isLoginRedirectUrl(targetUrl)) hadLoginForm = true
                                if (!finished && !fillStarted && approved != null && approved.matches(targetUrl) && view.url == targetUrl) {
                                    fillStarted = true
                                    fillJob = scope.launch {
                                        fillPluginLogin(view, approved, {
                                            !finished && !accountConfirmed && view === webView && currentPageUrl == targetUrl && view.url == targetUrl
                                        }) { statusText = it }
                                    }
                                }
                                // 仅读取网页的登录/退出标记，不读取表单、账号或密码。
                                view.evaluateJavascript(
                                    """(function(){
                                      if(document.querySelector('form input[type=password]')) return 'form';
                                      if(document.querySelector('a[href*="/logout"],form[action*="/logout"],a[href*="/sign_out"],a[href*="/signout"],a[href*="/sign-out"]')) return 'signed';
                                      return 'unknown';
                                    })()""", { answer ->
                                        if (!finished && view.url == targetUrl && currentPageUrl == targetUrl) {
                                            accountConfirmed = answer == "\"signed\""
                                            if (answer == "\"form\"") hadLoginForm = true
                                            statusText = when {
                                                accountConfirmed -> "已确认网页登录"
                                                statusText.startsWith("已填入") || statusText.startsWith("无法读取本机") -> statusText
                                                hadLoginForm -> "请在站点内完成登录，或点右上角重试"
                                                else -> "完成网页验证后，请点右上角重试"
                                            }
                                            if (accountConfirmed && hadLoginForm) finish()
                                        }
                                    },
                                )
                            }
                        }
                        loadUrl(cleanUrl)
                    }
                },
            )
        }
    }
}
