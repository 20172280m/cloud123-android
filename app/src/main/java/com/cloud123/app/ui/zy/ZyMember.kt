package com.cloud123.app.ui.zy

import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cloud123.app.data.zy.ZySite
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.FontSize
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.coroutines.resume

/** 登录、表单和站点的登录状态都只在官网页面中使用。没有原生 JS 接口，不读取 Cookie。 */
internal class ZyMember {
    internal var page: WebView? = null
    var ready by mutableStateOf(false)
    var visible by mutableStateOf(false)
    var status by mutableStateOf("正在连接臻影…")
    var busy by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var checking by mutableStateOf(false)
    var cookieBlocked by mutableStateOf(false)
    var loadProgress by mutableIntStateOf(0)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var zoomPercent by mutableIntStateOf(100)

    private var checkSerial = 0L
    private var memberReloadAt = 0L
    private var openAuthAfterLoad = false
    internal var verifyAfterLoad = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var checkTimeoutRunnable: Runnable? = null

    /**
     * 站点 WordPress 表单登录（/zy-admin）实测是坏的：账号密码正确也只 302
     * 跳回、不下发 wordpress_logged_in Cookie，登录后仍判未登录。站点自己的
     * 登录弹窗走 admin-ajax 的 zy_auth_login，实测可正常下发 Cookie 且
     * ZY_THEME.loggedIn 变为 '1'。所以凡是跳 /zy-admin 的登录入口，一律
     * 拦下改到会员页并自动打开站内登录弹窗。
     */
    internal fun interceptAdminLogin(view: WebView, url: String): Boolean {
        val path = runCatching { android.net.Uri.parse(url).path.orEmpty() }.getOrDefault("")
        if (path != "/zy-admin" && !path.startsWith("/zy-admin/")) return false
        openAuthAfterLoad = true
        status = "请在弹窗中登录臻影"
        if (view.url.orEmpty().contains("/member/")) {
            openAuthModal(view)
            openAuthAfterLoad = false
        } else {
            view.loadUrl(ZySite.MEMBER)
        }
        return true
    }

    internal fun openAuthModal(view: WebView) {
        // WebView 预加载时只有 1dp，页面 vh 按小视口算，弹窗盒 max-height:min(86vh,900px)
        // 会被压成一条横线（遮罩正常、弹窗本体不显示）。打开后强制按当前窗口
        // 像素尺寸给弹窗盒定宽高，并重试几次等站点 JS 就绪。
        view.evaluateJavascript(OPEN_AUTH_MODAL_SCRIPT, null)
    }

    internal fun syncNavigation(view: WebView? = page) {
        if (view == null) return
        canGoBack = view.canGoBack()
        canGoForward = view.canGoForward()
    }

    internal fun pageStarted(view: WebView) {
        if (page !== view) return
        checkSerial++
        checking = false
        cookieBlocked = false
        ready = false
        loading = true
        loadProgress = 0
        if (!verifyAfterLoad) status = "正在加载臻影…"
        syncNavigation(view)
    }

    internal fun pageFailed(view: WebView) {
        if (page !== view) return
        checkSerial++
        verifyAfterLoad = false
        checking = false
        cookieBlocked = false
        loading = false
        ready = false
        status = "页面加载失败，请检查网络后重试"
    }

    internal fun pageFinished(view: WebView) {
        if (page !== view || !ZySite.sameSite(view.url.orEmpty())) return
        // 直接落到 /zy-admin（重定向/历史后退）同样改走站内登录弹窗。
        val path = runCatching { android.net.Uri.parse(view.url.orEmpty()).path.orEmpty() }.getOrDefault("")
        if (path == "/zy-admin" || path.startsWith("/zy-admin/")) {
            interceptAdminLogin(view, view.url.orEmpty())
            return
        }
        loading = false
        loadProgress = 100
        syncNavigation(view)
        // 手动点页面登录按钮时同样修正弹窗盒尺寸（见 openAuthModal 注释）。
        view.evaluateJavascript(AUTH_MODAL_FIX_OBSERVER_SCRIPT, null)
        runCatching { CookieManager.getInstance().flush() }
        view.evaluateJavascript(WORDPRESS_COOKIE_ERROR_SCRIPT) { result ->
            if (page !== view) return@evaluateJavascript
            cookieBlocked = result == "true"
            if (cookieBlocked) {
                verifyAfterLoad = false
                checkSerial++
                checking = false
                ready = false
                status = "WordPress 未读到测试 Cookie；应用已开启 Cookie，请刷新重试或用系统浏览器对比。"
            } else {
                val verify = verifyAfterLoad
                verifyAfterLoad = false
                checkLogin(view, force = verify)
                if (openAuthAfterLoad) {
                    openAuthAfterLoad = false
                    if (!ready) openAuthModal(view)
                }
            }
        }
    }

    fun goBack() {
        page?.takeIf { it.canGoBack() }?.goBack()
        page?.let(::syncNavigation)
    }

    fun goForward() {
        page?.takeIf { it.canGoForward() }?.goForward()
        page?.let(::syncNavigation)
    }

    fun zoomIn() {
        page?.zoomIn()
        page?.let { zoomPercent = (it.scale * 100f).roundToInt().coerceIn(25, 500) }
    }

    fun zoomOut() {
        page?.zoomOut()
        page?.let { zoomPercent = (it.scale * 100f).roundToInt().coerceIn(25, 500) }
    }

    fun resetZoom() {
        page?.let { browser ->
            browser.settings.textZoom = 100
            val scale = browser.scale
            if (scale.isFinite() && scale > 0f) browser.zoomBy(1f / scale)
        }
        zoomPercent = 100
    }

    internal fun disposePage() {
        val browser = page ?: return
        checkTimeoutRunnable?.let(mainHandler::removeCallbacks)
        checkTimeoutRunnable = null
        checkSerial++
        // Flush the WebView-managed site session before the screen drops this instance.
        runCatching { CookieManager.getInstance().flush() }
        page = null
        browser.stopLoading()
        browser.webViewClient = WebViewClient()
        browser.loadUrl("about:blank")
        (browser.parent as? ViewGroup)?.removeView(browser)
        browser.destroy()
    }

    /** Revalidate on the site itself so login changes made in the page reach the server. */
    fun refresh() {
        val browser = page
        if (browser == null) {
            status = "正在打开臻影…"
            return
        }
        ready = false
        checking = false
        cookieBlocked = false
        loading = true
        verifyAfterLoad = true
        status = "正在刷新并检查登录状态…"
        plantWordPressTestCookie()
        if (!ZySite.sameSite(browser.url.orEmpty())) {
            browser.loadUrl(ZySite.MEMBER)
        } else {
            browser.reload()
        }
    }

    fun reloadPage() {
        val browser = page
        if (browser == null) {
            status = "正在打开臻影…"
            return
        }
        ready = false
        plantWordPressTestCookie()
        browser.reload()
    }

    /**
     * 臻影登录页响应不下发 WordPress 测试 Cookie（实测 www/裸域名 GET /zy-admin
     * 均无 Set-Cookie，页面还带 public 缓存头），WebView 开了 Cookie 也无从保存，
     * 提交时 WordPress 就报「Cookies 被阻止」。按 WordPress 自己的格式预先种下
     * wordpress_test_cookie，提交时随表单一起带上即可通过检查。
     */
    internal fun plantWordPressTestCookie() {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        for (host in listOf("https://www.zy4k.com", "https://zy4k.com")) {
            cookies.setCookie(host, "wordpress_test_cookie=WP+Cookie+check; path=/; secure")
        }
        cookies.flush()
    }

    internal fun checkLogin(view: WebView? = page, silent: Boolean = false, force: Boolean = false) {
        if (view == null || page !== view || loading || !ZySite.sameSite(view.url.orEmpty()) || (checking && !force)) return
        val serial = ++checkSerial
        if (!silent) status = "正在确认登录状态…"
        checking = true
        checkTimeoutRunnable?.let(mainHandler::removeCallbacks)
        val timeout = Runnable {
            checkTimeoutRunnable = null
            if (page === view && serial == checkSerial) {
                checkSerial++
                checking = false
                ready = false
                status = "检查超时，请刷新官网后重试"
            }
        }
        checkTimeoutRunnable = timeout
        mainHandler.postDelayed(timeout, LOGIN_CHECK_TIMEOUT_MS)
        try {
            view.evaluateJavascript(LOGIN_CHECK_SCRIPT) { result ->
                mainHandler.removeCallbacks(timeout)
                if (checkTimeoutRunnable === timeout) checkTimeoutRunnable = null
                if (page !== view || serial != checkSerial) return@evaluateJavascript
                checking = false
                when (result) {
                    // 主题状态对象已确认登录且带 ajax nonce，可直接继续操作。
                    "\"theme\"" -> {
                        ready = true
                        status = "登录成功，可继续操作"
                        runCatching { CookieManager.getInstance().flush() }
                    }
                    // 页面已是登录态（body.logged-in/管理栏）但当前页没有主题状态对象
                    // （如登录后落在首页/后台，或拿到缓存的未登录 HTML）：去会员页
                    // 重新确认一次，拿到 nonce 后才算就绪。15 秒内只自动跳一次防循环。
                    "\"page\"" -> {
                        ready = false
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - memberReloadAt > 15_000L) {
                            memberReloadAt = now
                            status = "已登录，正在确认会员状态…"
                            verifyAfterLoad = true
                            runCatching { CookieManager.getInstance().flush() }
                            view.loadUrl(ZySite.MEMBER)
                        } else {
                            status = "已登录，请点检查登录确认"
                        }
                    }
                    else -> {
                        ready = false
                        status = "请在网页中完成登录"
                    }
                }
            }
        } catch (_: Exception) {
            mainHandler.removeCallbacks(timeout)
            if (checkTimeoutRunnable === timeout) checkTimeoutRunnable = null
            if (page === view && serial == checkSerial) {
                checking = false
                ready = false
                status = "检查失败，请刷新官网后重试"
            }
        }
    }

    private suspend fun WebView.evaluate(code: String): String = suspendCancellableCoroutine { task ->
        evaluateJavascript(code) { if (task.isActive) task.resume(it ?: "null") }
    }

    suspend fun request(action: String, fields: List<Pair<String, String>>): JSONObject = withContext(Dispatchers.Main.immediate) {
        val browser = page ?: error("请打开臻影登录")
        check(ready && ZySite.sameSite(browser.url.orEmpty())) { "请先登录臻影并检查登录状态" }
        require(action in setOf("film_search", "member_submit_probe", "member_submit", "pan_unlock"))
        check(!busy) { "站点正在处理上一个请求" }
        busy = true
        try {
            val rid = UUID.randomUUID().toString()
            val pairs = JSONArray().apply {
                fields.forEach { (key, value) -> put(JSONArray().put(key).put(value)) }
            }
            // 仅调用页面自己的同源表单。页面离开官网后不再发送请求。
            val script = """
                (function(){
                  if (!['https://www.zy4k.com','https://zy4k.com'].includes(location.origin)) return false;
                  const theme = window.ZY_THEME;
                  if(!theme || !theme.loggedIn || !theme.ajaxUrl || !theme.nonce) return false;
                  const target = new URL(theme.ajaxUrl, location.href);
                  if(target.origin !== location.origin) return false;
                  const body = new URLSearchParams();
                  body.append('action','$action'); body.append('nonce',theme.nonce);
                  JSON.parse(${JSONObject.quote(pairs.toString())}).forEach(function(p){body.append(p[0],p[1])});
                  const key = '$rid';
                  window[key] = null;
                  fetch(target.href, {method:'POST',body:body,credentials:'same-origin',redirect:'error'})
                    .then(r=>r.json()).then(r=>{window[key]=JSON.stringify(r)})
                    .catch(()=>{window[key]=JSON.stringify({success:false,data:{message:'请检查登录或站点网络'}})});
                  return true;
                })()
            """.trimIndent()
            check(browser.evaluate(script) == "true") { "站点表单未就绪，请重新检查登录" }
            val expires = android.os.SystemClock.elapsedRealtime() + 30_000L
            while (android.os.SystemClock.elapsedRealtime() < expires) {
                delay(200)
                check(page === browser && ZySite.sameSite(browser.url.orEmpty())) { "页面已关闭" }
                val value = browser.evaluate("(function(){const v=window['$rid'];if(v)delete window['$rid'];return v||null;})()")
                if (value == "null") continue
                val root = JSONObject(JSONTokener(value).nextValue() as? String ?: error("臻影返回异常"))
                val data = root.optJSONObject("data") ?: JSONObject()
                check(root.optBoolean("success")) {
                    data.optString("message").ifBlank { root.optString("message") }.take(140).ifBlank { "站点未完成操作，请检查登录或权限" }
                }
                return@withContext data
            }
            error("站点响应超时，请先在官网确认结果")
        } finally { busy = false }
    }

    private companion object {
        const val LOGIN_CHECK_TIMEOUT_MS = 10_000L
        // Read only whether WordPress rendered its known failure notice. Never inspect cookie values.
        const val WORDPRESS_COOKIE_ERROR_SCRIPT =
            "(function(){const t=(document.body&&document.body.innerText||'').toLowerCase();return t.includes('cookies are blocked')||t.includes('cookies are not supported')||t.includes('cookies 被阻止')||t.includes('您必须启用 cookies')||t.includes('必须启用cookies');})()"
        // 只读取站点公开注入的状态对象和 WordPress 登录态页面标志；
        // 不读取 document.cookie、不建立 JS bridge。
        // loggedIn 未登录时是空字符串，登录后可能是 true/1/'1' 或用户标识，
        // 故按“非空且非 0/false”判断；主题对象缺失时用 body.logged-in 兜底。
        const val OPEN_AUTH_MODAL_SCRIPT =
            "(function(){var n=0;function fix(){var m=document.getElementById('zy-auth-modal');" +
                "if(!m)return false;if(m.hidden){var t=document.querySelector('[data-zy-auth=\"login\"]');" +
                "if(t)t.click();}if(m.hidden)return false;" +
                "var b=m.querySelector('.zy-modal-box');if(!b)return false;" +
                "m.style.display='flex';m.style.alignItems='center';m.style.justifyContent='center';" +
                "b.style.animation='none';b.style.opacity='1';b.style.transform='none';" +
                "b.style.width=Math.min(420,window.innerWidth-28)+'px';" +
                "b.style.maxHeight=Math.round(window.innerHeight*0.92)+'px';" +
                "b.style.height='auto';return b.getBoundingClientRect().height>120;}" +
                "function go(){if(fix())return;if(++n<12)setTimeout(go,400);}go();return true;})()"
        const val AUTH_MODAL_FIX_OBSERVER_SCRIPT =
            "(function(){if(window.__zyAuthFix)return true;window.__zyAuthFix=1;" +
                "function fix(){var m=document.getElementById('zy-auth-modal');if(!m||m.hidden)return;" +
                "var b=m.querySelector('.zy-modal-box');if(!b)return;" +
                "m.style.display='flex';m.style.alignItems='center';m.style.justifyContent='center';" +
                "b.style.animation='none';b.style.opacity='1';b.style.transform='none';" +
                "b.style.width=Math.min(420,window.innerWidth-28)+'px';" +
                "b.style.maxHeight=Math.round(window.innerHeight*0.92)+'px';b.style.height='auto';}" +
                "new MutationObserver(fix).observe(document.documentElement,{attributes:true,subtree:true,attributeFilter:['hidden']});" +
                "window.addEventListener('resize',fix);fix();return true;})()"
        const val LOGIN_CHECK_SCRIPT =
            "(function(){var t=window.ZY_THEME;var v=t&&t.loggedIn;" +
                "if(t&&v&&v!=='0'&&v!=='false'&&t.ajaxUrl&&t.nonce)return 'theme';" +
                "if(document.body&&(document.body.classList.contains('logged-in')||document.getElementById('wpadminbar')))return 'page';" +
                "return 'none';})()"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MemberPane(member: ZyMember, showActions: Boolean = true) {
    val colors = MiuixTheme.colorScheme
    DisposableEffect(member) {
        onDispose { member.disposePage() }
    }
    LaunchedEffect(member.visible, member.ready, member.loading, member.cookieBlocked) {
        // 登录完成后站点通常会通过页面脚本更新状态而不跳转；低频轮询只在
        // 浏览器打开且尚未登录时运行，用于给用户即时反馈，不触碰登录凭据。
        if (!member.visible || member.ready || member.cookieBlocked) return@LaunchedEffect
        while (isActive && member.visible && !member.ready && !member.cookieBlocked) {
            delay(1200)
            member.checkLogin(silent = true)
        }
    }
    if (!member.visible) {
        if (showActions) {
            MemberActions(
                status = member.status, ready = member.ready, visible = false,
                busy = member.busy || member.checking || member.loading,
                onToggle = { member.visible = true },
                onRefresh = { member.refresh() },
            )
        }
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx -> obtainMemberPage(ctx, member) },
            onRelease = { /* Keep the same WebView when the immersive dialog is closed. */ },
        )
    } else {
        ZyMemberLoginDialog(member)
    }
}

@Composable
private fun ZyMemberLoginDialog(member: ZyMember) {
    val colors = MiuixTheme.colorScheme
    Dialog(
        onDismissRequest = { member.visible = false },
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
                IconButton(
                    onClick = { member.visible = false },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(MiuixSymbols.close1, "关闭臻影登录", tint = colors.onSurfaceVariantSummary)
                }
                Column(Modifier.weight(1f)) {
                    Text("臻影官网登录", fontSize = FontSize.callout, color = colors.onSurfaceVariantSummary)
                    Text("仅在臻影官网登录", fontSize = FontSize.micro, color = colors.onSurfaceVariantSummary)
                }
                IconButton(
                    onClick = member::zoomOut,
                    enabled = member.zoomPercent > 50,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.minus, "缩小网页", tint = colors.onSurfaceVariantSummary)
                }
                TextButton(
                    text = "${member.zoomPercent}%",
                    onClick = member::resetZoom,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                    ),
                    insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    minWidth = 48.dp,
                )
                IconButton(
                    onClick = member::zoomIn,
                    enabled = member.zoomPercent < 300,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(MiuixSymbols.add, "放大网页", tint = colors.onSurfaceVariantSummary)
                }
            }
            Row(
                Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = member::goBack, enabled = member.canGoBack, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.chevronBackward, "网页后退", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(onClick = member::goForward, enabled = member.canGoForward, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.chevronForward, "网页前进", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(onClick = member::reloadPage, enabled = !member.busy, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.refresh, "刷新网页", tint = colors.onSurfaceVariantSummary)
                }
                Text(
                    member.status,
                    Modifier.weight(1f).padding(start = 8.dp),
                    color = if (member.ready) colors.primary else colors.onSurfaceVariantSummary,
                    fontSize = FontSize.caption,
                    maxLines = 1,
                )
                TextButton(
                    text = if (member.checking) "检查中…" else "检查登录",
                    onClick = member::refresh,
                    enabled = !member.busy && !member.checking && !member.loading,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                    ),
                    insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            if (member.loading || member.checking) {
                LinearProgressIndicator(
                    progress = (member.loadProgress / 100f).coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
            } else {
                Spacer(Modifier.fillMaxWidth().height(2.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> obtainMemberPage(ctx, member) },
                    onRelease = { /* Retain page and form state across open/close. */ },
                )
            }
            Text(
                if (member.cookieBlocked) {
                    "WordPress 没读到测试 Cookie；可点刷新重试，或先在系统浏览器对比。"
                } else {
                    "登录状态使用官网站点会话 Cookie；不保存账号密码。"
                },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                color = colors.onSurfaceVariantSummary,
                fontSize = FontSize.micro,
                maxLines = 1,
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun obtainMemberPage(context: Context, member: ZyMember): WebView {
    member.page?.let { existing ->
        (existing.parent as? ViewGroup)?.removeView(existing)
        return existing
    }
    val cookies = CookieManager.getInstance().apply { setAcceptCookie(true) }
    return WebView(context).apply {
        member.page = this
        isFocusable = true
        isFocusableInTouchMode = true
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // 站点 HTML 带 Cache-Control: public, max-age=600，WebView 会缓存未登录版
        // 页面，登录后仍读到 loggedIn 为空的旧 HTML。登录 WebView 禁用缓存，
        // 每次都拿服务器按 Cookie 生成的最新页面。
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        // WordPress may use an embedded login/captcha flow; scope third-party cookie access to this site WebView.
        cookies.setAcceptThirdPartyCookies(this, true)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                if (!ZySite.sameSite(url)) return true
                return member.interceptAdminLogin(view, url)
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                member.pageStarted(view)
            }
            override fun onPageFinished(view: WebView, url: String?) {
                member.pageFinished(view)
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                member.syncNavigation(view)
            }
            override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                if (member.page === view && newScale.isFinite() && newScale > 0f) {
                    member.zoomPercent = (newScale * 100f).roundToInt().coerceIn(25, 500)
                }
            }
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (request.isForMainFrame) member.pageFailed(view)
            }
        }
        webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (member.page !== view) return
                member.loadProgress = newProgress.coerceIn(0, 100)
                if (newProgress < 100) member.loading = true
            }
        }
        member.plantWordPressTestCookie()
        loadUrl(ZySite.MEMBER)
    }
}

@Composable
internal fun MemberActions(
    status: String,
    ready: Boolean,
    visible: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onReload: () -> Unit = {},
    onBack: () -> Unit = {},
    onForward: () -> Unit = {},
    canGoBack: Boolean = false,
    canGoForward: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(status, Modifier.weight(1f), fontSize = FontSize.sub, color = if (ready) colors.primary else colors.onSurfaceVariantSummary)
            TextButton(
                text = when { visible -> "收起"; ready -> "官网"; else -> "登录" },
                onClick = onToggle,
                enabled = !busy && status != "正在刷新并检查登录状态…",
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        if (visible) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, enabled = canGoBack && !busy, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.chevronBackward, "网页后退", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(onClick = onForward, enabled = canGoForward && !busy, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.chevronForward, "网页前进", tint = colors.onSurfaceVariantSummary)
                }
                IconButton(onClick = onReload, enabled = !busy, modifier = Modifier.size(40.dp)) {
                    Icon(MiuixSymbols.refresh, "刷新网页", tint = colors.onSurfaceVariantSummary)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    text = if (busy) "正在检查…" else "检查登录",
                    onClick = onRefresh,
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}
