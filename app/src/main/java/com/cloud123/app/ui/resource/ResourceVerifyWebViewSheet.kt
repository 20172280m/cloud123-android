package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
 * - 不自动点击、不注入脚本、不绕过 CAPTCHA 或 Cloudflare / JS 验证；
 * - 用户在网页中亲自完成验证并看到正常结果后，将当前域名 Cookie 与 User-Agent 写回
 *   [ResourceSourcePrefs]，并触发返回后自动重试检索。
 */
private fun mergeCookieHeaders(existing: String, incoming: String): String {
    val map = LinkedHashMap<String, String>()
    listOf(existing, incoming).forEach { raw ->
        raw.split(';').forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ResourceVerifyWebViewOverlay(
    source: ResourceSource,
    verifyUrl: String,
    onDismiss: () -> Unit,
    onVerified: (savedCookie: Boolean) -> Unit,
) {
    val cleanUrl = remember(verifyUrl, source.baseUrl) {
        verifyUrl.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: source.baseUrl.trim()
    }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("请亲自完成页面验证，看到搜索结果后点右上角「完成并重试」") }
    var currentPageUrl by remember { mutableStateOf(cleanUrl) }
    var savedAnyCookie by remember { mutableStateOf(false) }

    fun persistCookies(urlHint: String = currentPageUrl): Boolean {
        val cm = CookieManager.getInstance()
        cm.flush()
        val ua = webView?.settings?.userAgentString.orEmpty().trim()
        val baseHost = ResourceSourcePrefs.verificationHostOf(source.baseUrl)
        val currentHost = ResourceSourcePrefs.verificationHostOf(urlHint)
        val cookieForCurrent = cm.getCookie(urlHint).orEmpty().trim()
        val cookieForBase = cm.getCookie(source.baseUrl).orEmpty().trim()

        // 1) 始终按当前网页实际所在域名保存（确保用户登录/验证的是哪个域，哪个域立即可读）
        if (cookieForCurrent.isNotEmpty() && currentHost.isNotEmpty()) {
            val existingCur = ResourceSourcePrefs.loadSiteVerification(urlHint)?.cookie.orEmpty()
            val mergedCur = mergeCookieHeaders(existingCur, cookieForCurrent)
            ResourceSourcePrefs.saveSiteVerification(urlHint, mergedCur, ua)
            savedAnyCookie = true
        }
        // 2) baseUrl 域名若与当前不同，也保存一份（保留旧行为兼容）
        if (cookieForBase.isNotEmpty() && baseHost.isNotEmpty() && baseHost != currentHost) {
            val existingBase = ResourceSourcePrefs.loadSiteVerification(source.baseUrl)?.cookie.orEmpty()
            val mergedBase = mergeCookieHeaders(existingBase, cookieForBase)
            ResourceSourcePrefs.saveSiteVerification(source.baseUrl, mergedBase, ua)
            savedAnyCookie = true
        }
        // 3) 若 source.baseUrl 为扩展片库默认空值或不同，但 urlHint 与 baseHost 相同则已覆盖
        return savedAnyCookie
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { persistCookies() }
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }

    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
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
                    text = "${source.name} 网页验证",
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
                    .clickable {
                        val saved = persistCookies()
                        onVerified(saved)
                        onDismiss()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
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
                        cm.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (!request.isForMainFrame) return false
                                return uri.scheme?.lowercase() !in setOf("https", "http")
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                loading = true
                                if (!url.isNullOrBlank()) currentPageUrl = url
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                val targetUrl = url.orEmpty().ifBlank { currentPageUrl }
                                currentPageUrl = targetUrl
                                if (persistCookies(targetUrl)) {
                                    statusText = "已检测到验证状态，若页面已正常显示可点击「完成并重试」"
                                }
                            }
                        }
                        loadUrl(cleanUrl)
                    }
                },
            )
        }
    }
}
