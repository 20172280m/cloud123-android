package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

data class AiSubtitlePreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
)

data class AiSubtitleConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
) {
    val isLocalEndpoint: Boolean
        get() {
            val lower = baseUrl.trim().lowercase(java.util.Locale.ROOT)
            return "127.0.0.1" in lower ||
                "localhost" in lower ||
                "10.0.2.2" in lower ||
                Regex("https?://192\\.168\\.\\d+\\.\\d+").containsMatchIn(lower) ||
                Regex("https?://10\\.\\d+\\.\\d+\\.\\d+").containsMatchIn(lower)
        }

    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || isLocalEndpoint)
}

/**
 * AI 字幕翻译接口配置（独立存储，避免把 API Key 混入常规播放设置备份）。
 */
object AiSubtitlePrefs {
    private const val PREFS = "cloud123_ai_subtitle"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_MODEL = "model"

    val PRESETS = listOf(
        AiSubtitlePreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        AiSubtitlePreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct"),
        AiSubtitlePreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        AiSubtitlePreset("ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:7b"),
    )

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun load(): AiSubtitleConfig {
        if (!::prefs.isInitialized) return AiSubtitleConfig()
        return AiSubtitleConfig(
            baseUrl = prefs.getString(KEY_BASE_URL, "").orEmpty().trim(),
            apiKey = prefs.getString(KEY_API_KEY, "").orEmpty().trim(),
            model = prefs.getString(KEY_MODEL, "").orEmpty().trim(),
        )
    }

    fun save(config: AiSubtitleConfig) {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putString(KEY_BASE_URL, config.baseUrl.trim())
            .putString(KEY_API_KEY, config.apiKey.trim())
            .putString(KEY_MODEL, config.model.trim())
            .apply()
        revision += 1
    }

    fun clear() {
        if (!::prefs.isInitialized) return
        prefs.edit().clear().apply()
        revision += 1
    }
}
