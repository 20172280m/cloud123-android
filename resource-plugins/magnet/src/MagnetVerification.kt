package com.cloud123.app.ui.resource

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.components.PageScaffold
import top.yukonga.miuix.kmp.basic.TextButton

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ResourceVerifyWebViewOverlay(source: ResourceSource, verifyUrl: String, onDismiss: () -> Unit, onVerified: (Boolean) -> Unit) {
    var browser by remember { mutableStateOf<WebView?>(null) }
    val target = verifyUrl.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: source.baseUrl
    BackHandler { onDismiss() }
    PageScaffold(title = source.name, compact = true, onBack = onDismiss, actions = {
        TextButton(text = "完成并重试", onClick = {
            val cookies = CookieManager.getInstance().getCookie(target).orEmpty()
            if (cookies.isNotBlank()) ResourceSourcePrefs.saveSiteVerification(target, cookies, browser?.settings?.userAgentString.orEmpty())
            onDismiss()
            onVerified(cookies.isNotBlank())
        })
    }) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
            WebView(context).apply {
                browser = this
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = WebViewClient()
                loadUrl(target)
            }
        }, onRelease = { it.stopLoading(); it.destroy() })
    }
}
