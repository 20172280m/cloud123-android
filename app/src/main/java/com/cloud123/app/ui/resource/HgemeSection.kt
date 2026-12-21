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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URLDecoder

/**
 * hgeme（www.xn--ykq321c.com / 挂了导航）独立板块：
 * - 以可见内嵌 WebView 呈现，用户可亲自登录账号并浏览站点封面/详情（会话 Cookie 自动持久化，不做任何反爬或 PoW 绕过）；
 * - 点击页面中的 `magnet:` / `ed2k://` 链接时自动拦截并弹出「保存到 123 / 光鸭云盘」面板；
 * - 提供镜像节点快速切换、前进/后退/刷新、粘贴磁力与外链浏览器打开。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun HgemeSection(
    initialUrl: String,
    bottomClearance: Dp,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var mirrorMenuOpen by remember { mutableStateOf(false) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showTip by remember { mutableStateOf(true) }

    fun handleOfflineLink(rawLink: String) {
        val link = rawLink.trim()
        if (link.isBlank()) return
        val title = extractLinkDisplayName(link).ifBlank { pageTitle.ifBlank { "来自 hgeme 的资源" } }
        onPickItem(
            ResourceSearchItem(
                id = "hgeme_${link.hashCode()}",
                sourceId = "hgeme",
                sourceName = "hgeme",
                title = title,
                magnet = link,
                detailUrl = currentUrl,
            ),
        )
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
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
            .padding(bottom = bottomClearance),
    ) {
        // 紧凑浏览工具栏：节点切换 + 后退/前进/刷新 + 粘贴磁力 + 浏览器
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                val activeLabel = ResourceSourcePrefs.HGEME_MIRRORS
                    .firstOrNull { currentUrl.startsWith(it.second.trimEnd('/'), ignoreCase = true) }
                    ?.first
                    ?.substringBefore(" (")
                    ?: "切换节点"
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.surface)
                        .clickable { mirrorMenuOpen = true }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = activeLabel,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("▾", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 10.sp)
                }
                AnchoredActionMenu(
                    expanded = mirrorMenuOpen,
                    onDismissRequest = { mirrorMenuOpen = false },
                    title = "切换站点节点",
                ) {
                    ResourceSourcePrefs.HGEME_MIRRORS.forEach { (label, url) ->
                        AnchoredActionMenuItem(
                            text = label,
                            icon = MiuixSymbols.link,
                            selected = currentUrl.startsWith(url.trimEnd('/'), ignoreCase = true),
                            onClick = {
                                mirrorMenuOpen = false
                                ResourceSourcePrefs.saveHgemeBaseUrl(url)
                                currentUrl = url
                                webViewRef?.loadUrl(url)
                            },
                        )
                    }
                }
            }

            ToolbarIcon(MiuixSymbols.chevronBackward, "后退", enabled = canGoBack) { webViewRef?.goBack() }
            ToolbarIcon(MiuixSymbols.chevronForward, "前进", enabled = canGoForward) { webViewRef?.goForward() }
            ToolbarIcon(MiuixSymbols.refresh, "刷新", enabled = true) { webViewRef?.reload() }
            Spacer(Modifier.weight(1f))
            Text(
                text = "保存磁力",
                color = MiuixTheme.colorScheme.primary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                    .clickable {
                        val clip = clipboard.getText()?.text?.trim().orEmpty()
                        if (isOfflineProtocolLink(clip)) {
                            handleOfflineLink(clip)
                        } else {
                            showPasteDialog = true
                        }
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
            ToolbarIcon(MiuixSymbols.link, "外部浏览器打开", enabled = currentUrl.startsWith("http", ignoreCase = true)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))) }
                    .onFailure { onShowToast("未找到可用浏览器") }
            }
        }

        if (showTip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = 2.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "登录后记住会话；点磁力自动保存到 123 / 光鸭",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    MiuixSymbols.close1,
                    contentDescription = "关闭提示",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { showTip = false },
                )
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
            Spacer(Modifier.height(2.dp))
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
                            userAgentString = settings.userAgentString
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
                                return handleWebNavigation(raw)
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
                            }

                            private fun handleWebNavigation(raw: String): Boolean {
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
                        }
                        setDownloadListener { url, _, _, _, _ ->
                            when {
                                isOfflineProtocolLink(url) -> handleOfflineLink(url)
                                url.startsWith("http", ignoreCase = true) -> {
                                    onShowToast("已拦截文件下载，可在外部浏览器打开")
                                }
                            }
                        }
                        loadUrl(initialUrl)
                        webViewRef = this
                    }
                },
                update = { view ->
                    webViewRef = view
                },
            )
        }
    }

    if (showPasteDialog) {
        var manualLink by remember { mutableStateOf("") }
        OverlayDialog(
            show = true,
            title = "粘贴磁力或离线链接",
            onDismissRequest = { showPasteDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextField(
                    value = manualLink,
                    onValueChange = { manualLink = it },
                    label = "magnet:?xt=urn:btih:... 或 ed2k://...",
                    useLabelAsPlaceholder = true,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { showPasteDialog = false }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "去保存",
                        enabled = manualLink.isNotBlank(),
                        onClick = {
                            val link = manualLink.trim()
                            showPasteDialog = false
                            handleOfflineLink(link)
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarIcon(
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
