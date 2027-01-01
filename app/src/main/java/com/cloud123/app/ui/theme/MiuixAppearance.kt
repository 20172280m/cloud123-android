package com.cloud123.app.ui.theme

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

internal enum class HeaderStyle(val label: String) { STANDARD("经典"), GLASS("玻璃") }
internal enum class DockStyle(val label: String) { STANDARD("经典"), LIQUID("液态玻璃"), OS4("OS4 玻璃") }
internal enum class TouchFeedback(val label: String) { STANDARD("标准"), LIGHT("轻"), OFF("关闭") }

/** Only visual preferences live here. The system/light/dark choice still belongs to AppearanceStore. */
@Stable
internal class MiuixAppearance(context: Context?) {
    // The IDE preview uses the same defaults, with no preference file.
    private val prefs = context?.applicationContext?.getSharedPreferences("miuix_ui", Context.MODE_PRIVATE)
    private val legacyHome = context?.applicationContext?.getSharedPreferences("yunhe_storage_home", Context.MODE_PRIVATE)
    private var saved: Map<String, *> = prefs?.all ?: emptyMap<String, Any>()
    private fun readPreset() = ThemePreset.restore(saved["preset"], legacyHome?.getBoolean("warm", false) == true)
    private inline fun <reified T : Enum<T>> read(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == saved[key] } ?: fallback

    var header by mutableStateOf(read("header", HeaderStyle.GLASS))
        private set
    var dock by mutableStateOf(read("dock", DockStyle.LIQUID))
        private set
    var feedback by mutableStateOf(read("feedback", TouchFeedback.STANDARD))
        private set
    var blur by mutableStateOf(saved["blur"] as? Boolean ?: true)
        private set
    var landscapeRail by mutableStateOf(saved["landscape_rail"] as? Boolean ?: false)
        private set
    var pureBlack by mutableStateOf(saved["pure_black"] as? Boolean ?: false)
        private set
    var monet by mutableStateOf(saved["monet"] as? Boolean ?: false)
        private set
    var preset by mutableStateOf(readPreset())
        private set
    var palette by mutableStateOf(ThemePaletteStyle.entries.firstOrNull { it.name == saved["palette"] })
        private set
    var spec by mutableStateOf(read("spec", ThemeColorSpec.Spec2021))
        private set
    var scale by mutableStateOf((saved["scale"] as? Int ?: 100).coerceIn(80, 120))
        private set

    fun selectHeader(value: HeaderStyle) {
        header = value
        prefs?.edit()?.putString("header", value.name)?.apply()
    }
    fun selectDock(value: DockStyle) {
        dock = value
        prefs?.edit()?.putString("dock", value.name)?.apply()
    }
    fun selectFeedback(value: TouchFeedback) {
        feedback = value
        prefs?.edit()?.putString("feedback", value.name)?.apply()
    }
    fun enableBlur(value: Boolean) {
        blur = value
        prefs?.edit()?.putBoolean("blur", value)?.apply()
    }
    fun enableLandscapeRail(value: Boolean) {
        landscapeRail = value
        prefs?.edit()?.putBoolean("landscape_rail", value)?.apply()
    }
    fun enablePureBlack(value: Boolean) {
        pureBlack = value
        prefs?.edit()?.putBoolean("pure_black", value)?.apply()
    }
    fun enableMonet(value: Boolean) {
        monet = value
        prefs?.edit()?.putBoolean("monet", value)?.apply()
    }
    fun selectPreset(value: ThemePreset) {
        preset = value
        monet = false
        prefs?.edit()?.putString("preset", value.name)?.putBoolean("monet", false)?.apply()
    }
    fun selectPalette(value: ThemePaletteStyle?) {
        palette = value
        prefs?.edit()?.putString("palette", value?.name)?.apply()
    }
    fun selectSpec(value: ThemeColorSpec) {
        spec = value
        prefs?.edit()?.putString("spec", value.name)?.apply()
    }
    fun selectScale(value: Int) {
        scale = value.coerceIn(80, 120)
        prefs?.edit()?.putInt("scale", scale)?.apply()
    }

    fun reload() {
        saved = prefs?.all ?: emptyMap<String, Any>()
        header = read("header", HeaderStyle.GLASS)
        dock = read("dock", DockStyle.LIQUID)
        feedback = read("feedback", TouchFeedback.STANDARD)
        blur = saved["blur"] as? Boolean ?: true
        landscapeRail = saved["landscape_rail"] as? Boolean ?: false
        pureBlack = saved["pure_black"] as? Boolean ?: false
        monet = saved["monet"] as? Boolean ?: false
        preset = readPreset()
        palette = ThemePaletteStyle.entries.firstOrNull { it.name == saved["palette"] }
        spec = read("spec", ThemeColorSpec.Spec2021)
        scale = (saved["scale"] as? Int ?: 100).coerceIn(80, 120)
    }

    companion object {
        var revision by mutableIntStateOf(0)
            private set

        fun notifyReload() {
            revision += 1
        }
    }
}

internal val LocalAppearance = staticCompositionLocalOf<MiuixAppearance> { error("Missing Cloud123Theme") }
