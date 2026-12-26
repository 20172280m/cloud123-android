package com.cloud123.app.ui.player

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.DownloadListener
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.OnlineSubtitlePrefs
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.data.OnlineSubtitleDownloadResult
import com.cloud123.app.data.SubhdSubtitleService
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可见的 SubHD 内置浏览/验证/下载页：
 * - 不自动点击、不注入脚本、不绕过人机验证或登录；
 * - 用户完成验证/登录或点击下载后，自动将当前域名的浏览器 Cookie 写回 [OnlineSubtitlePrefs]；
 * - 下载模式下通过 [DownloadListener] 接管用户点击触发的字幕文件或压缩包并回传播放器挂载。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SubhdWebViewOverlay(
    domain: String,
    candidate: OnlineSubtitleCandidate? = null,
    onDismiss: () -> Unit,
    onVerified: ((savedCookie: Boolean) -> Unit)? = null,
    onDownloaded: ((OnlineSubtitleDownloadResult) -> Unit)? = null,
) {
    val cleanDomain = remember(domain) { SubhdSubtitleService.normalizeDomain(domain) }
    val initialUrl = remember(cleanDomain, candidate) {
        if (candidate != null && candidate.subhdId.isNotBlank()) {
            SubhdSubtitleService.detailUrl(candidate.subhdId, cleanDomain)
        } else {
            "https://$cleanDomain/"
        }
    }
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var downloading by remember { mutableStateOf(false) }
    var statusText by remember {
        mutableStateOf(
            if (candidate != null) "请点击页面上的「下载字幕」，完成后自动挂载" else "请完成登录或页面验证，完成后自动保存状态",
        )
    }
    var errorText by remember { mutableStateOf("") }

    fun saveDomainCookies(): String {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie("https://$cleanDomain/").orEmpty().trim()
        if (cookie.isNotEmpty()) {
            OnlineSubtitlePrefs.updateSubhdCookie(cleanDomain, cookie)
        }
        return cookie
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { saveDomainCookies() }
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
        // 顶部简洁操作栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.sm, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MiuixSymbols.close1, "关闭", tint = colors.onSurface, modifier = Modifier.size(19.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (candidate != null) "SubHD 字幕下载" else "SubHD 验证与保存",
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = errorText.ifBlank { statusText },
                    color = if (errorText.isNotBlank()) colors.error else colors.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (downloading || loading) {
                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
            } else {
                Text(
                    text = "刷新",
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable {
                            errorText = ""
                            webView?.reload()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            if (candidate == null) {
                Text(
                    text = "保存并完成",
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            val saved = saveDomainCookies().isNotEmpty()
                            onVerified?.invoke(saved)
                            onDismiss()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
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
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                val saved = saveDomainCookies()
                                if (saved.isNotEmpty() && candidate == null && errorText.isEmpty()) {
                                    statusText = "已检测到会话并自动保存，可点击「保存并完成」返回"
                                }
                            }
                        }
                        setDownloadListener(
                            DownloadListener { url, userAgent, contentDisposition, _, _ ->
                                val target = candidate ?: return@DownloadListener
                                if (downloading) return@DownloadListener
                                if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                                    errorText = "暂不支持接管该下载协议，请刷新后重试"
                                    return@DownloadListener
                                }
                                downloading = true
                                errorText = ""
                                statusText = "正在获取字幕并自动保存验证状态…"
                                val cookieHeader = saveDomainCookies().ifBlank {
                                    cm.getCookie(url).orEmpty().trim()
                                }
                                scope.launch {
                                    try {
                                        val downloaded = SubhdSubtitleService.downloadFromUrl(
                                            downloadUrl = url,
                                            refererUrl = initialUrl,
                                            fallbackTitle = target.title,
                                            fallbackFormat = target.format,
                                            cookie = cookieHeader,
                                            userAgent = userAgent.orEmpty(),
                                            contentDisposition = contentDisposition,
                                        )
                                        onDownloaded?.invoke(downloaded)
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (err: Exception) {
                                        errorText = err.message ?: "下载字幕失败，请重试"
                                    } finally {
                                        downloading = false
                                    }
                                }
                            },
                        )
                        loadUrl(initialUrl)
                    }
                },
            )
            if (downloading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.background.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                        Spacer(Modifier.width(Space.xs))
                        Text("正在下载并校验字幕…", color = colors.onSurface, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
