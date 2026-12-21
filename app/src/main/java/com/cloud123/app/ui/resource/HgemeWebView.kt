package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.HgemeCredentialStore
import com.cloud123.app.core.buildHgemeAutofillScript
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URLDecoder

/**
 * 挂了站点的网页浮层：
 * - 用于首次/失效后的账号登录与网页回退浏览（保留 WebView 会话 Cookie，不做验证绕过）；
 * - 点击页面里的 `magnet:` / `ed2k://` / `thunder://` 链接时拦截并交给云盘保存面板。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun HgemeWebPageOverlay(
    startUrl: String,
    bottomClearance: Dp,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
    onEnterNative: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var lastAutofillUrl by remember { mutableStateOf("") }

    fun tryAutofillLogin(view: WebView?, pageUrl: String?) {
        val creds = HgemeCredentialStore.loadCredentials() ?: return
        val target = pageUrl.orEmpty()
        if (view == null || target.isBlank()) return
        val script = buildHgemeAutofillScript(creds.first, creds.second)
        listOf(300L, 1200L).forEach { delayMs ->
            view.postDelayed({
                if (lastAutofillUrl == target) return@postDelayed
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

    fun openExternal(url: String) {
        if (!url.startsWith("http", ignoreCase = true)) return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { onShowToast("未找到可用浏览器") }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) wv.goBack() else onClose()
    }

    LaunchedEffect(startUrl) {
        currentUrl = startUrl
        pageTitle = ""
        lastAutofillUrl = ""
    }

    LaunchedEffect(startUrl, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (wv.url != startUrl) wv.loadUrl(startUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
            .padding(bottom = bottomClearance),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WebToolbarIcon(MiuixSymbols.close1, "关闭网页", enabled = true) { onClose() }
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
            if (onEnterNative != null) {
                Text(
                    text = "进入原生",
                    color = MiuixTheme.colorScheme.onPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.primary)
                        .clickable { onEnterNative(currentUrl) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            WebToolbarIcon(MiuixSymbols.chevronBackward, "后退", enabled = canGoBack) { webViewRef?.goBack() }
            WebToolbarIcon(MiuixSymbols.chevronForward, "前进", enabled = canGoForward) { webViewRef?.goForward() }
            WebToolbarIcon(MiuixSymbols.refresh, "刷新", enabled = true) { webViewRef?.reload() }
            WebToolbarIcon(MiuixSymbols.link, "外部浏览器打开", enabled = currentUrl.startsWith("http", ignoreCase = true)) {
                openExternal(currentUrl)
            }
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

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = Space.xs)
                .clip(RoundedCornerShape(topStart = Radius.md, topEnd = Radius.md))
                .background(MiuixTheme.colorScheme.surface),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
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
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                pageTitle = title.orEmpty()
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
                                // 阻止危险协议或第三方 App 强制拉起
                                return true
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                                runCatching { CookieManager.getInstance().flush() }
                                tryAutofillLogin(view, url)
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
                },
            )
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
