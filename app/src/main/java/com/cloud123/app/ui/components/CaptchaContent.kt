package com.cloud123.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val CAPTCHA_ORIGIN = "https://yun.123pan.cn"
private const val CAPTCHA_URL = "$CAPTCHA_ORIGIN/captcha.html"

internal data class CaptchaResolve(val key: String, val ok: Boolean)

internal enum class CaptchaProvider(val protocol: String, val hosts: List<String>) {
    NETEASE("netease", listOf("126.net", "dun.163.com", "c.dun.163yun.com", "netease.com")),
    ALIYUN("aliyun", listOf("alicdn.com", "aliyuncs.com", "aliyun.com", "mmstat.com")),
    ;

    fun permits(url: Uri): Boolean {
        val host = url.host?.lowercase() ?: return false
        return url.scheme == "https" && url.userInfo == null && url.port in listOf(-1, 443) &&
            hosts.any { host == it || host.endsWith(".$it") }
    }

    fun policy(): String {
        val sources = hosts.joinToString(" ") { "https://$it https://*.$it" }
        return "default-src 'none'; base-uri 'none'; form-action 'none'; " +
            "script-src 'unsafe-inline' $sources; style-src 'unsafe-inline' $sources; " +
            "connect-src $sources; img-src data: blob: $sources; font-src data: $sources; " +
            "media-src blob: $sources; worker-src blob: $sources"
    }
}

/** 一个窗口只装入一次本地文档。SDK 启动前把消息端口交给该顶层文档的闭包。 */
private class CaptchaClient(
    private val provider: CaptchaProvider,
    private val onReady: () -> Unit,
    private val onResult: (String, String) -> Unit,
    private val onError: (String) -> Unit,
) : WebViewClient() {
    private val served = AtomicBoolean()
    private var channel: WebMessagePort? = null
    private var pending: String? = null
    @Volatile private var closed = false

    fun close() {
        closed = true
        channel?.let { port ->
            runCatching { port.setWebMessageCallback(null) }
            runCatching { port.close() }
        }
        channel = null
    }

    fun fail(message: String) {
        if (closed) return
        close()
        onError(message)
    }

    fun resolve(result: CaptchaResolve) {
        if (closed || pending != result.key) return
        pending = null
        val reply = JSONObject().put("key", result.key).put("ok", result.ok)
        channel?.postMessage(WebMessage(reply.toString()))
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (!request.isForMainFrame && provider.permits(request.url)) return null
        if (request.isForMainFrame && request.url.toString() == CAPTCHA_URL && served.compareAndSet(false, true)) {
            val local = runCatching { view.context.assets.open("captcha.html") }.getOrNull()
            if (local != null) {
                return WebResourceResponse(
                    "text/html", "utf-8", 200, "OK",
                    mapOf("Content-Security-Policy" to provider.policy(), "Cache-Control" to "no-store"), local,
                )
            }
            view.post { fail("无法读取本地验证码页面") }
        }
        return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) fail("验证码页面加载失败，请重试")
    }

    override fun onPageFinished(view: WebView, url: String?) {
        if (closed || channel != null) return
        if (url != CAPTCHA_URL || view.url != CAPTCHA_URL || !served.get()) return fail("无法加载验证码页面")
        val ports = view.createWebMessageChannel()
        channel = ports[0]
        ports[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                if (closed || channel == null || view.url != CAPTCHA_URL) return
                val raw = message.data?.takeIf { it.length <= 65536 } ?: return
                val event = runCatching { JSONObject(raw) }.getOrNull() ?: return
                when (event.optString("type")) {
                    "show" -> onReady()
                    "error" -> fail(event.optString("message").take(160).ifBlank { "验证失败，请重试" })
                    "netease" -> if (provider == CaptchaProvider.NETEASE) {
                        val value = event.optString("validate")
                        if (value.isBlank()) return fail("验证结果为空，请重试")
                        close()
                        onResult(value, "")
                    }
                    "captcha" -> if (provider == CaptchaProvider.ALIYUN && pending == null) {
                        val key = event.optString("key")
                        val param = event.optString("param")
                        if (!key.matches(Regex("req-[0-9]+-[0-9]+")) || param.isBlank()) return fail("验证结果无效，请重试")
                        pending = key
                        onReady()
                        onResult(param, key)
                    }
                }
            }
        })
        view.postWebMessage(WebMessage(provider.protocol, arrayOf(ports[1])), Uri.parse(CAPTCHA_ORIGIN))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CaptchaContent(
    provider: CaptchaProvider,
    resolve: CaptchaResolve? = null,
    onError: (String) -> Unit,
    onResult: (String, String) -> Unit,
) {
    var loading by remember(provider) { mutableStateOf(true) }
    val result by rememberUpdatedState(onResult)
    val failure by rememberUpdatedState(onError)
    val client = remember(provider) {
        CaptchaClient(provider, { loading = false }, { param, key -> result(param, key) }, { failure(it) })
    }
    LaunchedEffect(client, resolve) { resolve?.let(client::resolve) }
    LaunchedEffect(client, loading) {
        if (loading) {
            delay(20_000)
            client.fail("验证码加载超时，请检查网络后重试")
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        key(provider) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        webViewClient = client
                        loadUrl(CAPTCHA_URL)
                    }
                },
                onReset = null,
                onRelease = { view ->
                    client.close()
                    view.stopLoading()
                    view.webViewClient = WebViewClient()
                    view.loadUrl("about:blank")
                    view.removeAllViews()
                    view.destroy()
                },
            )
        }
        if (loading) {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    strokeWidth = 3.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = 36.dp,
                )
            }
        }
    }
}
