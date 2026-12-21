package com.cloud123.app.data.community

import android.content.Context
import android.webkit.CookieManager
import com.cloud123.app.AppGraph

/** Stores only the forum's two session cookies and the chosen host; never stores credentials/passwords. */
object CommunitySessionStore {
    private const val PREFS = "cloud123_community_session"
    private const val DOMAIN_KEY = "domain"
    private const val DEAD_LINK_SHARING_ENABLED_KEY = "dead_link_sharing_enabled"
    private const val LAST_THREAD_CREATE_AT_KEY = "last_thread_create_at"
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

    internal data class ThreadCreateReservation(
        val waitMillis: Long,
        val reservedAt: Long = 0L,
        val previousAt: Long = 0L,
    )

    /** Atomically reserves the shared forum-wide post cooldown before a create-thread request. */
    fun reserveThreadCreate(nowMillis: Long = System.currentTimeMillis()): Long? =
        reserveThreadCreateWithRollback(nowMillis)?.waitMillis

    internal fun reserveThreadCreateWithRollback(nowMillis: Long = System.currentTimeMillis()): ThreadCreateReservation? =
        synchronized(lock) {
            val lastPostMillis = prefs.getLong(LAST_THREAD_CREATE_AT_KEY, 0L)
            val waitMillis = communityThreadCreateCooldownRemaining(lastPostMillis, nowMillis)
            if (waitMillis > 0L) return@synchronized ThreadCreateReservation(waitMillis = waitMillis)
            if (!prefs.edit().putLong(LAST_THREAD_CREATE_AT_KEY, nowMillis).commit()) return@synchronized null
            ThreadCreateReservation(waitMillis = 0L, reservedAt = nowMillis, previousAt = lastPostMillis)
        }

    internal fun rollbackThreadCreate(reservedAt: Long, previousAt: Long): Boolean = synchronized(lock) {
        if (prefs.getLong(LAST_THREAD_CREATE_AT_KEY, 0L) != reservedAt) return@synchronized true
        val editor = prefs.edit()
        if (previousAt > 0L) editor.putLong(LAST_THREAD_CREATE_AT_KEY, previousAt) else editor.remove(LAST_THREAD_CREATE_AT_KEY)
        editor.commit()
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

    internal fun readWebViewCookieHeader(domain: String): String {
        CommunitySite.requireDomain(domain)
        val manager = CookieManager.getInstance()
        val bare = manager.getCookie(CommunitySite.baseUrl(domain)).orEmpty()
        if (webViewCredentialsFromCookieHeader(bare) != null) return bare
        val www = manager.getCookie("https://www.$domain").orEmpty()
        if (webViewCredentialsFromCookieHeader(www) != null) return www
        return listOf(bare, www).filter { it.isNotBlank() }.joinToString("; ")
    }

    fun captureWebViewCookies(domain: String): CommunityCredentials? {
        CommunitySite.requireDomain(domain)
        return saveWebViewCookies(domain, readWebViewCookieHeader(domain))
    }

    fun webViewCredentials(domain: String): CommunityCredentials? {
        CommunitySite.requireDomain(domain)
        return webViewCredentialsFromCookieHeader(readWebViewCookieHeader(domain))
    }

    internal fun webViewCredentialsFromCookieHeader(cookieHeader: String): CommunityCredentials? {
        val parsed = parseCookieHeader(cookieHeader)
        val sid = parsed["bbs_sid"].orEmpty()
        val token = parsed["bbs_token"].orEmpty()
        return CommunityCredentials(sid, token).takeIf { it.isValid && validCookieValue(sid) && validCookieValue(token) }
    }

    fun clear(domain: String) {
        CommunitySite.requireDomain(domain)
        check(prefs.edit().remove("sid:$domain").remove("token:$domain").commit()) { "清除社区登录状态失败" }
        // Also remove only the two forum session cookies from WebView storage for this host and its www subdomain.
        val manager = CookieManager.getInstance()
        val origins = listOf(CommunitySite.baseUrl(domain), "https://www.$domain")
        listOf("bbs_sid", "bbs_token").forEach { name ->
            origins.forEach { origin ->
                manager.setCookie(origin, "$name=; Max-Age=0; path=/")
                manager.setCookie(origin, "$name=; Max-Age=0; path=/; domain=.$domain")
            }
            manager.setCookie("https://www.$domain", "$name=; Max-Age=0; path=/; domain=www.$domain")
        }
        manager.flush()
    }

    /** Atomically reserves a unique post reply and the global cooldown before its POST. */
    fun reserveReplyAttempt(domain: String, tid: String, nowMillis: Long = System.currentTimeMillis()): Long? {
        CommunitySite.requireDomain(domain)
        require(tid.matches(Regex("[0-9]{1,20}")))
        synchronized(lock) {
            // Both hosts serve the same forum data, so a thread can only receive one POST total.
            val key = "reply_attempts"
            val attempted = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
            if (tid in attempted) return -1L
            if (attempted.size >= 10_000) return -3L
            val timestampKey = "reply_timestamps"
            val timestamps = prefs.getStringSet(timestampKey, emptySet()).orEmpty()
                .mapNotNull { it.toLongOrNull()?.takeIf { time -> time > 0L } }.toSet()
            val recent = pruneCommunityReplyTimestamps(timestamps, nowMillis)
            if (recent.size >= COMMUNITY_REPLY_DAILY_CAP) return -2L
            val last = prefs.getLong("last_reply_at", 0L)
            val wait = REPLY_COOLDOWN_MILLIS - (nowMillis - last)
            if (wait > 0) return wait
            attempted += tid
            val nextTimestamps = recent + nowMillis
            if (!prefs.edit()
                    .putStringSet(key, attempted)
                    .putStringSet(timestampKey, nextTimestamps.map { it.toString() }.toSet())
                    .putLong("last_reply_at", nowMillis)
                    .commit()
            ) return null
            return 0L
        }
    }

    fun hasReplyAttempt(domain: String, tid: String): Boolean {
        CommunitySite.requireDomain(domain)
        require(tid.matches(Regex("[0-9]{1,20}")))
        return tid in prefs.getStringSet("reply_attempts", emptySet()).orEmpty()
    }

    /** Explicit user recovery clears one post reservation while preserving all daily timestamps. */
    fun resetReplyAttempt(domain: String, tid: String): Boolean {
        CommunitySite.requireDomain(domain)
        require(tid.matches(Regex("[0-9]{1,20}")))
        synchronized(lock) {
            val key = "reply_attempts"
            val attempted = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
            if (tid !in attempted) return true
            val reset = resetCommunityReplyAttempt(
                CommunityReplyLedger(attempted, prefs.getStringSet("reply_timestamps", emptySet()).orEmpty()
                    .mapNotNull { it.toLongOrNull() }.toSet()),
                tid,
            )
            return prefs.edit().putStringSet(key, reset.attempted).commit()
        }
    }

    /** Releases the per-thread reservation only after a confirmed business rejection. */
    fun releaseReplyAttempt(domain: String, tid: String): Boolean {
        CommunitySite.requireDomain(domain)
        require(tid.matches(Regex("[0-9]{1,20}")))
        synchronized(lock) {
            val key = "reply_attempts"
            val attempted = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
            if (tid !in attempted) return true
            val released = releaseCommunityReplyAttempt(
                CommunityReplyLedger(attempted, prefs.getStringSet("reply_timestamps", emptySet()).orEmpty()
                    .mapNotNull { it.toLongOrNull() }.toSet()),
                tid,
            )
            return prefs.edit().putStringSet(key, released.attempted).commit()
        }
    }

    private fun validCookieValue(value: String): Boolean = value.matches(Regex("[A-Za-z0-9._~%+/=-]{1,2048}"))

    private const val REPLY_COOLDOWN_MILLIS = 45_000L

    internal fun parseCookieHeader(cookieHeader: String): Map<String, String> =
        cookieHeader.split(';').mapNotNull { part ->
            val pair = part.trim().split('=', limit = 2)
            if (pair.size != 2 || pair[0] !in setOf("bbs_sid", "bbs_token") || pair[1].isBlank()) null
            else pair[0] to pair[1]
        }.toMap()
}
