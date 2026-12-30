package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences

/** 播放模式，与鸿蒙端 model/PlayMode.ets 同口径。 */
enum class PlayMode(val key: String, val label: String) {
    SEQUENCE("sequence", "顺序播放"),
    OFF("off", "单个播放"),
    SINGLE("single", "单个循环"),
    LOOP("loop", "列表循环"),
    SHUFFLE("shuffle", "随机播放"),
}

enum class FillMode(val key: String, val label: String) {
    FIT("fit", "适应"),
    CROP("crop", "裁剪"),
    STRETCH("stretch", "填充"),
}

enum class PlayerLanguage(val key: String, val label: String) {
    AUTO("auto", "自动"),
    ZH("zh", "中文"),
    EN("en", "英语"),
    JA("ja", "日语"),
    KO("ko", "韩语"),
}

enum class PlayerOrientation(val key: String, val label: String) {
    AUTO("auto", "自动"),
    LANDSCAPE("landscape", "横屏"),
    PORTRAIT("portrait", "竖屏"),
}

enum class IntroSource(val key: String, val label: String) {
    AUTO("auto", "自动"),
    INTRODB("introdb", "IntroDB"),
    THEINTRODB("theintrodb", "TheIntroDB"),
}

enum class PlayerCacheLevel(val key: String, val label: String, val maxBytes: Long, val backBytes: Long, val readaheadSeconds: Int) {
    DISABLED("disabled", "禁用（内存缓存）", 64L * 1024 * 1024, 16L * 1024 * 1024, 15),
    MB300("mb300", "300 MB", 300L * 1024 * 1024, 75L * 1024 * 1024, 30),
    MB500("mb500", "500 MB", 500L * 1024 * 1024, 125L * 1024 * 1024, 60),
    GB1("gb1", "1 GB", 1024L * 1024 * 1024, 256L * 1024 * 1024, 120),
    GB2("gb2", "2 GB", 2048L * 1024 * 1024, 512L * 1024 * 1024, 300),
    GB4("gb4", "4 GB", 4096L * 1024 * 1024, 1024L * 1024 * 1024, 600),
    GB6("gb6", "6 GB", 6144L * 1024 * 1024, 1536L * 1024 * 1024, 600),
    GB10("gb10", "10 GB", 10240L * 1024 * 1024, 2560L * 1024 * 1024, 600),
    GB20("gb20", "20 GB", 20480L * 1024 * 1024, 5120L * 1024 * 1024, 600),
}

/**
 * 播放偏好，与鸿蒙端 core/PlayerSettingsStore.ets 的默认值与语义保持一致。
 * 播放页与「我的 → 播放设置」共用同一份存档，任何一项切换都即时生效。
 */
object PlayerSettings {
    private const val PREFS = "cloud123_player_settings"

    const val PLAYBACK_SPEEDS_LABEL = "0.5x ~ 8.0x"
    val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f, 4.0f, 8.0f)
    val SEEK_STEPS = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 240)
    val AUTO_HIDE_STEPS = listOf(0, 3, 5, 8, 10, 15, 20, 30, 45, 60)
    val PRELOAD_PERCENTS = listOf(0, 50, 60, 70, 75, 80, 85, 90, 95)
    val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)
    val COMPLETION_PERCENTS = (50..100 step 5).toList()

    private lateinit var prefs: SharedPreferences

    @OptIn(androidx.media3.common.util.UnstableApi::class)
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 同时覆盖设置页切换、备份还原以及升级前已选择仅内存的设备。
        prefs.registerOnSharedPreferenceChangeListener(com.cloud123.app.data.PlaybackCache)
        com.cloud123.app.data.PlaybackCache.requestCleanup()
    }

    private val store: SharedPreferences
        get() {
            check(::prefs.isInitialized) { "PlayerSettings 尚未初始化" }
            return prefs
        }

    /** 枚举按 key 存取（valueOf(name) 读 "portrait" 会抛异常，曾导致设置永远回落默认值）。 */
    private inline fun <reified T : Enum<T>> enumPref(key: String, fallback: T, keyOf: (T) -> String): T {
        val raw = store.getString(key, null) ?: return fallback
        return enumValues<T>().firstOrNull { keyOf(it) == raw } ?: fallback
    }

    /** 硬解码：关闭后走软件解码（兼容花屏 / 解码异常的片源）。 */
    var hwdec: Boolean
        get() = store.getBoolean("hwdec", true)
        set(value) = store.edit().putBoolean("hwdec", value).apply()

    /** 优先使用 FFmpeg 音频解码：解决 TrueHD / E-AC-3 / Atmos / AC-3 / DTS 等无声或直通异常。 */
    var ffmpegAudioPrefer: Boolean
        get() = store.getBoolean("ffmpegAudioPrefer", true)
        set(value) = store.edit().putBoolean("ffmpegAudioPrefer", value).apply()

    /** 将 5.1 / 7.1 等多声道音频下混为立体声 PCM 输出，避免多声道被吞音或直通失败。 */
    var stereoDownmix: Boolean
        get() = store.getBoolean("stereoDownmix", true)
        set(value) = store.edit().putBoolean("stereoDownmix", value).apply()

    var defaultSpeed: Float
        get() = store.getFloat("defaultSpeed", 1f).coerceIn(0.25f, 8f)
        set(value) = store.edit().putFloat("defaultSpeed", value.coerceIn(0.25f, 8f)).apply()

    var cacheLevel: PlayerCacheLevel
        get() = enumPref("cacheLevel", PlayerCacheLevel.GB1) { it.key }
        set(value) = store.edit().putString("cacheLevel", value.key).apply()

    var preciseSeek: Boolean
        get() = store.getBoolean("preciseSeek", false)
        set(value) = store.edit().putBoolean("preciseSeek", value).apply()

    var seekBackSeconds: Int
        get() = store.getInt("seekBack", 15)
        set(value) = store.edit().putInt("seekBack", value).apply()

    var seekForwardSeconds: Int
        get() = store.getInt("seekForward", 30)
        set(value) = store.edit().putInt("seekForward", value).apply()

    /** 是否在播放页中央显示快退 / 快进按钮（默认关闭，画面中央保持纯净；双击与横滑仍可使用）。 */
    var showCenterSeekButtons: Boolean
        get() = store.getBoolean("showCenterSeekButtons", false)
        set(value) = store.edit().putBoolean("showCenterSeekButtons", value).apply()

    /** 0 = 不自动隐藏。 */
    var controlsAutoHideSeconds: Int
        get() = store.getInt("autoHide", 3)
        set(value) = store.edit().putInt("autoHide", value).apply()

    var progressTimeRemaining: Boolean
        get() = store.getBoolean("timeRemaining", false)
        set(value) = store.edit().putBoolean("timeRemaining", value).apply()

    var audioBoost: Int
        get() = store.getInt("audioBoost", 100)
        set(value) = store.edit().putInt("audioBoost", value).apply()

    var subtitleBackdrop: Boolean
        get() = store.getBoolean("subBackdrop", false)
        set(value) = store.edit().putBoolean("subBackdrop", value).apply()

    var rememberAudioTrack: Boolean
        get() = store.getBoolean("rememberAudio", true)
        set(value) = store.edit().putBoolean("rememberAudio", value).apply()

    var rememberSubtitle: Boolean
        get() = store.getBoolean("rememberSubtitle", true)
        set(value) = store.edit().putBoolean("rememberSubtitle", value).apply()

    var audioLang: PlayerLanguage
        get() = enumPref("audioLang", PlayerLanguage.AUTO) { it.key }
        set(value) = store.edit().putString("audioLang", value.key).apply()

    var subtitleLang: PlayerLanguage
        get() = enumPref("subtitleLang", PlayerLanguage.AUTO) { it.key }
        set(value) = store.edit().putString("subtitleLang", value.key).apply()

    var fillMode: FillMode
        get() = enumPref("fillMode", FillMode.FIT) { it.key }
        set(value) = store.edit().putString("fillMode", value.key).apply()

    /** 画面比例锁定：空串 = 跟随片源，如 "16:9"、"2.39:1"。 */
    var aspectRatio: String
        get() = store.getString("aspectRatio", "") ?: ""
        set(value) = store.edit().putString("aspectRatio", value).apply()

    var playMode: PlayMode
        get() = enumPref("playMode", PlayMode.SEQUENCE) { it.key }
        set(value) = store.edit().putString("playMode", value.key).apply()

    var progressAlways: Boolean
        get() = store.getBoolean("progressAlways", false)
        set(value) = store.edit().putBoolean("progressAlways", value).apply()

    var orientation: PlayerOrientation
        get() = enumPref("orientation", PlayerOrientation.AUTO) { it.key }
        set(value) = store.edit().putString("orientation", value.key).apply()

    var preloadNextPercent: Int
        get() = store.getInt("preloadNext", 70)
        set(value) = store.edit().putInt("preloadNext", value).apply()

    var introSource: IntroSource
        get() = enumPref("introSource", IntroSource.AUTO) { it.key }
        set(value) = store.edit().putString("introSource", value.key).apply()

    var autoSkipIntro: Boolean
        get() = store.getBoolean("autoSkipIntro", true)
        set(value) = store.edit().putBoolean("autoSkipIntro", value).apply()

    var autoSkipOutro: Boolean
        get() = store.getBoolean("autoSkipOutro", true)
        set(value) = store.edit().putBoolean("autoSkipOutro", value).apply()

    var immediateSkipIntro: Boolean
        get() = store.getBoolean("immediateSkipIntro", true)
        set(value) = store.edit().putBoolean("immediateSkipIntro", value).apply()

    var immediateSkipOutro: Boolean
        get() = store.getBoolean("immediateSkipOutro", true)
        set(value) = store.edit().putBoolean("immediateSkipOutro", value).apply()

    var completionPercent: Int
        get() = store.getInt("completionPercent", 90)
        set(value) = store.edit().putInt("completionPercent", value.coerceIn(50, 100)).apply()

    /** 字幕样式（libass 口径的近似值）：字号、垂直位置、同步偏移。 */
    var subtitleFontSize: Int
        get() = store.getInt("subFontSize", 38)
        set(value) = store.edit().putInt("subFontSize", value.coerceIn(20, 72)).apply()

    var subtitlePosition: Int
        get() = store.getInt("subPosition", 10)
        set(value) = store.edit().putInt("subPosition", value.coerceIn(0, 100)).apply()

    var subtitleDelayMs: Int
        get() = store.getInt("subDelay", 0)
        set(value) = store.edit().putInt("subDelay", value.coerceIn(-60000, 60000)).apply()

    /** AI 字幕翻译开关与显示/清洗偏好（API Key 单独存在 AiSubtitlePrefs，不随常规设置备份）。 */
    var aiSubtitleEnabled: Boolean
        get() = store.getBoolean("aiSubtitleEnabled", false)
        set(value) = store.edit().putBoolean("aiSubtitleEnabled", value).apply()

    var aiSubtitleBilingual: Boolean
        get() = store.getBoolean("aiSubtitleBilingual", true)
        set(value) = store.edit().putBoolean("aiSubtitleBilingual", value).apply()

    var aiSubtitleRemoveFillers: Boolean
        get() = store.getBoolean("aiSubtitleRemoveFillers", true)
        set(value) = store.edit().putBoolean("aiSubtitleRemoveFillers", value).apply()

    var aiSubtitleRemoveSdh: Boolean
        get() = store.getBoolean("aiSubtitleRemoveSdh", true)
        set(value) = store.edit().putBoolean("aiSubtitleRemoveSdh", value).apply()

    var aiSubtitleTargetLang: PlayerLanguage
        get() = enumPref("aiSubtitleTargetLang", PlayerLanguage.ZH) { it.key }
        set(value) = store.edit().putString("aiSubtitleTargetLang", value.key).apply()
}
