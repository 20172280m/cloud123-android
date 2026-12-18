package com.cloud123.app.data.community

import android.content.Context
import android.webkit.CookieManager
import com.cloud123.app.AppGraph

/** Stores only the forum's two session cookies and the chosen host; never stores credentials/passwords. */
object CommunitySessionStore {
    private const val PREFS = "cloud123_community_session"
    private const val DOMAIN_KEY = "domain"
    private const val DEAD_LINK_SHARING_ENABLED_KEY = "dead_link_sharing_enabled"
    private val lock = Any()
    private val prefs get() = AppGraph.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun currentDomain(): String = CommunitySite.domains.firstOrNull { it == prefs.getString(DOMAIN_KEY, null) }
        ?: CommunitySite.DEFAULT_DOMAIN

    fun selectDomain(domain: String) {
        CommunitySite.requireDomain(domain)
        check(prefs.edit().putString(DOMAIN_KEY, domain).commit()) { "社区域名保存失败" }
    }

    fun deadLinkSharingEnabled(): Boolean = prefs.getBoolean(DEAD_LINK_SHARING_ENABLED_KEY, true)

    fun setDeadLinkSharingEnabled(enabled: Boolean) {
        check(prefs.edit().putBoolean(DEAD_LINK_SHARING_ENABLED_KEY, enabled).commit()) { "失效标记设置保存失败" }
    }

    fun credentials(domain: String): CommunityCredentials? {
        CommunitySite.requireDomain(domain)
        val sid = prefs.getString("sid:$domain", null).orEmpty()
        val token = prefs.getString("token:$domain", null).orEmpty()
        return CommunityCredentials(sid, token).takeIf { it.isValid }
    }

    /** Reads WebView CookieManager output but persists exactly bbs_sid and bbs_token. */
    fun saveWebViewCookies(domain: String, cookieHeader: String): CommunityCredentials? {
        CommunitySite.requireDomain(domain)
        val parsed = parseCookieHeader(cookieHeader)
        val sid = parsed["bbs_sid"].orEmpty()
        val token = parsed["bbs_token"].orEmpty()
        if (!validCookieValue(sid) || !validCookieValue(token)) return null
        val credentials = CommunityCredentials(sid, token)
        check(prefs.edit().putString("sid:$domain", sid).putString("token:$domain", token).commit()) {
            "社区登录状态保存失败"
        }
        return credentials
    }

    fun captureWebViewCookies(domain: String): CommunityCredentials? {
        CommunitySite.requireDomain(domain)
        val cookie = CookieManager.getInstance().getCookie(CommunitySite.baseUrl(domain)).orEmpty()
        return saveWebViewCookies(domain, cookie)
    }

    fun clear(domain: String) {
        CommunitySite.requireDomain(domain)
        check(prefs.edit().remove("sid:$domain").remove("token:$domain").commit()) { "清除社区登录状态失败" }
        // Also remove only the two forum session cookies from WebView storage for this host.
        val manager = CookieManager.getInstance()
        listOf("bbs_sid", "bbs_token").forEach { name ->
            manager.setCookie(CommunitySite.baseUrl(domain), "$name=; Max-Age=0; path=/")
            manager.setCookie(CommunitySite.baseUrl(domain), "$name=; Max-Age=0; path=/; domain=.$domain")
        }
        manager.flush()
    }

    /** Fail closed if preferences cannot durably reserve an automatic reply. */
    fun markReplyAttempt(domain: String, tid: String): Boolean {
        CommunitySite.requireDomain(domain)
        require(tid.matches(Regex("[0-9]{1,20}")))
        synchronized(lock) {
            // Both hosts serve the same forum data, so a thread can only receive one POST total.
            val key = "reply_attempts"
            val attempted = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
            if (tid in attempted || attempted.size >= 10_000) return false
            attempted += tid
            if (!prefs.edit().putStringSet(key, attempted).commit()) return false
            return true
        }
    }

    private fun validCookieValue(value: String): Boolean = value.matches(Regex("[A-Za-z0-9._~%+\-/=]{1,2048}"))

    internal fun parseCookieHeader(cookieHeader: String): Map<String, String> =
        cookieHeader.split(';').mapNotNull { part ->
            val pair = part.trim().split('=', limit = 2)
            if (pair.size != 2 || pair[0] !in setOf("bbs_sid", "bbs_token") || pair[1].isBlank()) null
            else pair[0] to pair[1]
        }.toMap()
}
