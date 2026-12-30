package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

data class OnlineSubtitleConfig(
    val thunderEnabled: Boolean = true,
    val assrtEnabled: Boolean = true,
    val assrtApiToken: String = "",
    val subhdEnabled: Boolean = true,
    val subhdDomain: String = DEFAULT_SUBHD_DOMAIN,
    val subhdCookie: String = "",
) {
    val isAssrtConfigured: Boolean
        get() = assrtApiToken.isNotBlank()

    val isSubhdVerified: Boolean
        get() = subhdCookie.isNotBlank()

    companion object {
        val SUBHD_DOMAINS: List<String> = listOf("subhd.me", "subhdtw.com", "subhd.one")
        const val DEFAULT_SUBHD_DOMAIN: String = "subhd.me"
    }
}

/**
 * 在线字幕搜索配置（迅雷 / 伪射手 / SubHD）。
 * Assrt API Token 与 SubHD 会话 Cookie 独立保存，不随常规播放设置备份 JSON 导出。
 */
object OnlineSubtitlePrefs {
    private const val PREFS = "cloud123_online_subtitle"
    private const val KEY_THUNDER_ENABLED = "thunder_enabled"
    private const val KEY_ASSRT_ENABLED = "assrt_enabled"
    private const val KEY_ASSRT_TOKEN = "assrt_api_token"
    private const val KEY_SUBHD_ENABLED = "subhd_enabled"
    private const val KEY_SUBHD_DOMAIN = "subhd_domain"
    private const val KEY_SUBHD_COOKIE = "subhd_cookie"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun notifyChanged() {
        revision += 1
    }

    fun load(): OnlineSubtitleConfig {
        if (!::prefs.isInitialized) return OnlineSubtitleConfig()
        val rawDomain = prefs.getString(KEY_SUBHD_DOMAIN, OnlineSubtitleConfig.DEFAULT_SUBHD_DOMAIN).orEmpty()
        val domain = rawDomain.trim().lowercase().takeIf { it in OnlineSubtitleConfig.SUBHD_DOMAINS }
            ?: OnlineSubtitleConfig.DEFAULT_SUBHD_DOMAIN
        return OnlineSubtitleConfig(
            thunderEnabled = prefs.getBoolean(KEY_THUNDER_ENABLED, true),
            assrtEnabled = prefs.getBoolean(KEY_ASSRT_ENABLED, true),
            assrtApiToken = prefs.getString(KEY_ASSRT_TOKEN, "").orEmpty().trim(),
            subhdEnabled = prefs.getBoolean(KEY_SUBHD_ENABLED, true),
            subhdDomain = domain,
            subhdCookie = prefs.getString(KEY_SUBHD_COOKIE, "").orEmpty().trim(),
        )
    }

    fun save(config: OnlineSubtitleConfig) {
        if (!::prefs.isInitialized) return
        val domain = config.subhdDomain.trim().lowercase().takeIf { it in OnlineSubtitleConfig.SUBHD_DOMAINS }
            ?: OnlineSubtitleConfig.DEFAULT_SUBHD_DOMAIN
        prefs.edit()
            .putBoolean(KEY_THUNDER_ENABLED, config.thunderEnabled)
            .putBoolean(KEY_ASSRT_ENABLED, config.assrtEnabled)
            .putString(KEY_ASSRT_TOKEN, config.assrtApiToken.trim())
            .putBoolean(KEY_SUBHD_ENABLED, config.subhdEnabled)
            .putString(KEY_SUBHD_DOMAIN, domain)
            .putString(KEY_SUBHD_COOKIE, config.subhdCookie.trim())
            .apply()
        revision += 1
    }

    fun updateSubhdDomain(domain: String) {
        if (!::prefs.isInitialized) return
        val normalized = domain.trim().lowercase().takeIf { it in OnlineSubtitleConfig.SUBHD_DOMAINS }
            ?: OnlineSubtitleConfig.DEFAULT_SUBHD_DOMAIN
        prefs.edit().putString(KEY_SUBHD_DOMAIN, normalized).apply()
        revision += 1
    }

    fun updateSubhdCookie(domain: String, cookie: String) {
        if (!::prefs.isInitialized) return
        val normalized = domain.trim().lowercase().takeIf { it in OnlineSubtitleConfig.SUBHD_DOMAINS }
            ?: load().subhdDomain
        prefs.edit()
            .putString(KEY_SUBHD_DOMAIN, normalized)
            .putString(KEY_SUBHD_COOKIE, cookie.trim())
            .apply()
        revision += 1
    }

    fun clearSubhdCookie() {
        if (!::prefs.isInitialized) return
        prefs.edit().remove(KEY_SUBHD_COOKIE).apply()
        revision += 1
    }

    fun maskToken(token: String): String {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 8) return "***"
        return "${trimmed.take(4)}***${trimmed.takeLast(4)}"
    }
}
