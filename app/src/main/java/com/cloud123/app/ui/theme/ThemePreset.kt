package com.cloud123.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.platformDynamicColors

/** Stable names are used in preferences and backups. File types and alerts keep semantic colors. */
internal enum class ThemePreset(
    val label: String,
    val swatch: Color,
    val day: Color,
    val night: Color,
    private val paper: Color,
    private val canvas: Color,
) {
    BLUE("云合蓝", Color(0xFF397EFF), Color(0xFF175DCC), Color(0xFF82B3FF), Color(0xFFF4F6FA), Color(0xFF10141B)),
    GOLD("暖金", Color(0xFFBE8635), Color(0xFF895609), Color(0xFFF5C473), Color(0xFFF9F5EC), Color(0xFF1D1811)),
    JADE("青瓷", Color(0xFF12997F), Color(0xFF006C59), Color(0xFF65DBC1), Color(0xFFEBF5F1), Color(0xFF0A1B19)),
    LAGOON("海盐", Color(0xFF108BC1), Color(0xFF006891), Color(0xFF65D4F6), Color(0xFFEAF5FB), Color(0xFF091923)),
    IRIS("藤紫", Color(0xFF8B69E6), Color(0xFF7040C5), Color(0xFFC5A5FF), Color(0xFFF3EFFC), Color(0xFF191528)),
    APRICOT("蜜橘", Color(0xFFEF783A), Color(0xFFAA440F), Color(0xFFFFAD79), Color(0xFFFFF2E8), Color(0xFF211610)),
    ROSE("蔷薇", Color(0xFFDC5A80), Color(0xFFB12C5A), Color(0xFFFF9FBD), Color(0xFFFCEDF2), Color(0xFF24141C)),
    GRAPHITE("石墨", Color(0xFF536072), Color(0xFF394553), Color(0xFFCBD5E2), Color(0xFFEFF1F4), Color(0xFF101113));

    fun colors(base: Colors, dark: Boolean): Colors {
        val accent = if (dark) night else day
        val background = if (dark) canvas else paper
        val panel = if (dark) lerp(canvas, Color.White, .075f) else Color.White
        val text = if (dark) paper else canvas
        val secondaryText = lerp(text, panel, if (dark) .31f else .36f)
        val soft = lerp(panel, accent, if (dark) .16f else .1f)
        val contrast = if (dark) canvas else Color.White
        return base.copy(
            primary = accent, onPrimary = contrast, primaryVariant = accent,
            onPrimaryVariant = soft, primaryContainer = soft, onPrimaryContainer = accent,
            disabledPrimary = lerp(panel, accent, .4f), disabledPrimaryButton = lerp(panel, accent, .4f),
            disabledPrimarySlider = lerp(panel, accent, .35f),
            background = background, onBackground = text, onBackgroundVariant = secondaryText,
            surface = background, onSurface = text, onSurfaceSecondary = secondaryText,
            onSurfaceVariantSummary = secondaryText, onSurfaceVariantActions = secondaryText,
            surfaceContainer = panel, onSurfaceContainer = text,
            secondaryContainer = soft, onSecondaryContainer = text,
            secondaryContainerVariant = soft, onSecondaryContainerVariant = text,
            tertiaryContainer = soft, onTertiaryContainer = accent, tertiaryContainerVariant = soft,
            dividerLine = text.copy(alpha = .1f),
        )
    }

    companion object {
        fun restore(name: Any?, legacyWarm: Boolean): ThemePreset =
            entries.firstOrNull { it.name == name } ?: if (legacyWarm) GOLD else BLUE
    }
}

/** Artwork and media controls can have a fixed light or dark background in either app mode. */
@Composable
internal fun fixedSurfaceAccent(dark: Boolean): Color {
    val appearance = LocalAppearance.current
    return when {
        appearance.monet -> platformDynamicColors(dark).primary
        dark -> appearance.preset.night
        else -> appearance.preset.day
    }
}
