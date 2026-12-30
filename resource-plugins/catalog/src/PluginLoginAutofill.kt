package com.cloud123.app.ui.resource

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

/** 仅在用户从账号页主动打开登录时使用。没有网页到应用的桥接，不读取表单内容，不提交。 */
internal suspend fun fillPluginLogin(
    view: WebView,
    target: PluginLoginTarget,
    stillCurrent: () -> Boolean,
    status: (String) -> Unit,
) {
    if (!stillCurrent() || !target.matches(view.url.orEmpty())) return
    val context = view.context.applicationContext
    val saved = withContext(Dispatchers.IO) { runCatching { PluginLoginStore.read(context, target) } }
    if (!stillCurrent()) return
    if (saved.isFailure) {
        status("无法读取本机密码，请在账号管理中重新保存")
        return
    }
    val login = saved.getOrNull() ?: return
    // 登录表单有时在页面加载后才创建。仅在尚未生成表单时重试，不覆盖手动输入。
    for (pause in listOf(0L, 350L, 800L, 1600L, 2400L)) {
        delay(pause)
        if (!stillCurrent() || !view.isAttachedToWindow || !target.matches(view.url.orEmpty())) return
        val result = suspendCancellableCoroutine<String> { continuation ->
            view.evaluateJavascript(pluginLoginScript(target, login)) { reply ->
                if (continuation.isActive) continuation.resume(reply.orEmpty().trim('"'))
            }
        }
        if (!stillCurrent()) return
        when (result) {
            "filled" -> { status("已填入本机账号和密码，请确认登录"); return }
            "waiting" -> continue
            else -> return
        }
    }
}

internal fun pluginLoginScript(target: PluginLoginTarget, entry: PluginLogin): String {
    fun quote(value: String) = JSONObject.quote(value).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    return """(function(){
        if (window.top !== window || location.origin !== ${quote(target.origin)} ||
            location.pathname.replace(/\/+$/, '') !== ${quote(target.path)}) return 'skip';
        const visible = input => !input.disabled && !input.readOnly && input.getClientRects().length > 0 &&
            getComputedStyle(input).visibility === 'visible';
        const fields = Array.from(document.querySelectorAll('form input[type=password]')).filter(visible);
        if (!fields.length) return 'waiting';
        if (fields.length !== 1) return 'skip';
        const pass = fields[0], form = pass.form;
        if (!form || form.method.toLowerCase() !== 'post' || new URL(form.action,location.href).origin !== location.origin ||
            /register|signup|sign_up|reset|recover/i.test(form.action) || form.querySelector('[autocomplete="new-password"]') ||
            Array.from(form.querySelectorAll('[formaction]')).some(b => new URL(b.formAction,location.href).origin !== location.origin)) return 'skip';
        const names = Array.from(form.querySelectorAll('input:not([type]),input[type=text],input[type=email],input[type=tel]')).filter(visible);
        const user = names.find(n => n.autocomplete === 'username' || /user|login|email|account/i.test(n.name)) || (names.length === 1 ? names[0] : null);
        if (!user) return 'waiting';
        if (pass.value || user.value && user.value !== ${quote(entry.username)}) return 'skip';
        const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
        set.call(user, ${quote(entry.username)});
        set.call(pass, ${quote(entry.password)});
        for (const field of [user,pass]) {
            field.dispatchEvent(new Event('input',{bubbles:true}));
            field.dispatchEvent(new Event('change',{bubbles:true}));
        }
        return 'filled';
    })()""".trimIndent()
}
