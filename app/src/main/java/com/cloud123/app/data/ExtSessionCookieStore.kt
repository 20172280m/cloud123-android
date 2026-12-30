package com.cloud123.app.data

import android.content.Context
import android.content.SharedPreferences
import com.cloud123.app.AppGraph
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 扩展片库 HTML 插件会话 Cookie 存储：
 * - 持久化访客会话 Cookie（例如站点自动签发的会话标识与偏好 Cookie），解锁搜索等需要会话的页面；
 * - 与用户通过 WebView「网页验证」保存的 Cookie 隔离存储、读取时合并，互不覆盖；
 * - 所有读写均不递增 ResourceSourcePrefs.revision，避免请求期间触发界面无限重组。
 */
object ExtSessionCookieStore {
    private const val PREFS_NAME = "ext_plugin_session_store"
    private const val KEY_COOKIES = "session_cookies_v1"
    private const val KEY_WARM_AT = "session_warm_at_v1"
    private const val KEY_UPDATED_AT = "session_updated_at_v1"

    private data class SessionEntry(
        val cookies: MutableMap<String, String>,
        val warmAtMs: Long,
        val updatedAtMs: Long = 0L,
    )

    private val memory = ConcurrentHashMap<String, SessionEntry>()
    @Volatile private var loaded = false
    private val lock = Any()

    private fun prefsOrNull(): SharedPreferences? {
        val ctx = runCatching { AppGraph.appContext }.getOrNull() ?: return null
        return runCatching { ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            runCatching {
                val prefs = prefsOrNull() ?: return@runCatching
                val raw = prefs.getString(KEY_COOKIES, "").orEmpty()
                if (raw.isBlank()) return@runCatching
                val obj = org.json.JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val origin = keys.next()
                    val inner = obj.optJSONObject(origin) ?: continue
                    val map = LinkedHashMap<String, String>()
                    val ik = inner.keys()
                    while (ik.hasNext()) {
                        val k = ik.next()
                        val v = inner.optString(k, "")
                        if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
                    }
                    val warmAt = prefs.getLong("$KEY_WARM_AT:$origin", 0L)
                    val updatedAt = prefs.getLong("$KEY_UPDATED_AT:$origin", warmAt)
                    if (map.isNotEmpty()) {
                        memory[origin] = SessionEntry(map, warmAt, updatedAt)
                    }
                }
            }
            loaded = true
        }
    }

    private fun writePersisted() {
        runCatching {
            val prefs = prefsOrNull() ?: return@runCatching
            val root = org.json.JSONObject()
            memory.forEach { (o, e) ->
                val inner = org.json.JSONObject()
                e.cookies.forEach { (k, v) -> inner.put(k, v) }
                root.put(o, inner)
            }
            val editor = prefs.edit().putString(KEY_COOKIES, root.toString())
            memory.forEach { (o, e) ->
                editor.putLong("$KEY_WARM_AT:$o", e.warmAtMs)
                editor.putLong("$KEY_UPDATED_AT:$o", e.updatedAtMs)
            }
            editor.apply()
        }
    }

    internal fun originOf(url: String): String {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return ""
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (scheme !in setOf("http", "https") || host.isBlank()) return ""
        val port = if (uri.port > 0 && uri.port != (if (scheme == "https") 443 else 80)) ":${uri.port}" else ""
        return "$scheme://$host$port"
    }

    fun cookieHeaderFor(url: String): String {
        val origin = originOf(url)
        if (origin.isEmpty()) return ""
        ensureLoaded()
        val entry = memory[origin] ?: return ""
        return entry.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun lastWarmAt(url: String): Long {
        val origin = originOf(url)
        if (origin.isEmpty()) return 0L
        ensureLoaded()
        return memory[origin]?.warmAtMs ?: 0L
    }

    fun lastUpdatedAt(url: String): Long {
        val origin = originOf(url)
        if (origin.isEmpty()) return 0L
        ensureLoaded()
        return memory[origin]?.updatedAtMs ?: 0L
    }

    fun mergeSetCookies(existingCookieHeader: String, setCookieHeaders: List<String>): String {
        val map = parseCookiePairs(existingCookieHeader)
        setCookieHeaders.forEach { raw ->
            val firstPair = raw.substringBefore(';').trim()
            val eq = firstPair.indexOf('=')
            if (eq <= 0) return@forEach
            val name = firstPair.substring(0, eq).trim()
            val value = firstPair.substring(eq + 1).trim()
            if (name.isEmpty()) return@forEach
            val lower = raw.lowercase(Locale.ROOT)
            val expired = lower.contains("max-age=0") || Regex("max-age=\\s*-").containsMatchIn(lower)
            if (expired || value.isEmpty()) {
                map.remove(name)
            } else {
                map[name] = value
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun updateFromResponse(
        requestUrl: String,
        existingCookieHeader: String,
        setCookieHeaders: List<String>,
        markWarm: Boolean = false,
    ): String {
        val merged = mergeSetCookies(existingCookieHeader, setCookieHeaders)
        if (setCookieHeaders.isEmpty() && !markWarm) return merged
        val origin = originOf(requestUrl)
        if (origin.isEmpty()) return merged
        ensureLoaded()
        val existing = memory[origin]
        // 持久化会话库只累积服务端 Set-Cookie，不把插件静态 Cookie（如 locale=zh）混入其中污染后续会话
        val storedBase = existing?.cookies?.entries?.joinToString("; ") { "${it.key}=${it.value}" }.orEmpty()
        val parsed = parseCookiePairs(mergeSetCookies(storedBase, setCookieHeaders)).toMutableMap()
        val now = System.currentTimeMillis()
        val entry = SessionEntry(
            cookies = parsed,
            warmAtMs = if (markWarm || setCookieHeaders.isNotEmpty()) now else (existing?.warmAtMs ?: 0L),
            updatedAtMs = if (setCookieHeaders.isNotEmpty()) now else (existing?.updatedAtMs ?: 0L),
        )
        memory[origin] = entry
        writePersisted()
        return merged
    }

    fun markWarm(url: String) {
        val origin = originOf(url)
        if (origin.isEmpty()) return
        ensureLoaded()
        val entry = memory[origin] ?: SessionEntry(mutableMapOf(), System.currentTimeMillis(), 0L)
        memory[origin] = entry.copy(warmAtMs = System.currentTimeMillis())
        writePersisted()
    }

    fun clear(url: String) {
        val origin = originOf(url)
        if (origin.isEmpty()) return
        ensureLoaded()
        memory.remove(origin)
        runCatching {
            prefsOrNull()?.edit()
                ?.remove("$KEY_WARM_AT:$origin")
                ?.remove("$KEY_UPDATED_AT:$origin")
                ?.apply()
        }
        writePersisted()
    }

    fun clearForUrls(urls: Collection<String>) {
        val origins = urls.map { originOf(it) }.filter { it.isNotEmpty() }.distinct()
        if (origins.isEmpty()) return
        ensureLoaded()
        origins.forEach { memory.remove(it) }
        runCatching {
            val prefs = prefsOrNull() ?: return@runCatching
            val editor = prefs.edit()
            origins.forEach { o ->
                editor.remove("$KEY_WARM_AT:$o")
                editor.remove("$KEY_UPDATED_AT:$o")
            }
            editor.apply()
        }
        writePersisted()
    }

    private fun parseCookiePairs(raw: String): MutableMap<String, String> {
        val out = LinkedHashMap<String, String>()
        raw.split(';').forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotEmpty()) out[k] = v
            }
        }
        return out
    }
}
