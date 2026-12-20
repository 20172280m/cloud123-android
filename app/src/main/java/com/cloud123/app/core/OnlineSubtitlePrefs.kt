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
) {
    val isAssrtConfigured: Boolean
        get() = assrtApiToken.isNotBlank()
}

/**
 * 在线字幕搜索配置（基于 MeiamSubtitles 的迅雷 / 伪射手双源）。
 * Assrt API Token 独立保存，不随常规播放设置备份 JSON 导出。
 */
object OnlineSubtitlePrefs {
    private const val PREFS = "cloud123_online_subtitle"
    private const val KEY_THUNDER_ENABLED = "thunder_enabled"
    private const val KEY_ASSRT_ENABLED = "assrt_enabled"
    private const val KEY_ASSRT_TOKEN = "assrt_api_token"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun load(): OnlineSubtitleConfig {
        if (!::prefs.isInitialized) return OnlineSubtitleConfig()
        return OnlineSubtitleConfig(
            thunderEnabled = prefs.getBoolean(KEY_THUNDER_ENABLED, true),
            assrtEnabled = prefs.getBoolean(KEY_ASSRT_ENABLED, true),
            assrtApiToken = prefs.getString(KEY_ASSRT_TOKEN, "").orEmpty().trim(),
        )
    }

    fun save(config: OnlineSubtitleConfig) {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putBoolean(KEY_THUNDER_ENABLED, config.thunderEnabled)
            .putBoolean(KEY_ASSRT_ENABLED, config.assrtEnabled)
            .putString(KEY_ASSRT_TOKEN, config.assrtApiToken.trim())
            .apply()
        revision += 1
    }

    fun maskToken(token: String): String {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 8) return "***"
        return "${trimmed.take(4)}***${trimmed.takeLast(4)}"
    }
}
