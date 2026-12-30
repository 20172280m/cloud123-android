package com.cloud123.app.ui.theme

import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.ThemeMode
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import top.yukonga.miuix.kmp.theme.platformDynamicColors

@Composable
fun Cloud123Theme(
    darkTheme: Boolean = when (AppearanceStore.mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    },
    content: @Composable () -> Unit,
) {
    val context = if (LocalInspectionMode.current) null else LocalContext.current
    val appearance = remember(context) { MiuixAppearance(context) }
    val appearanceRevision = MiuixAppearance.revision
    androidx.compose.runtime.LaunchedEffect(appearance, appearanceRevision) {
        if (appearanceRevision > 0) appearance.reload()
    }
    val density = LocalDensity.current
    val scale = appearance.scale / 100f
    val scaledDensity = remember(density, scale) { Density(density.density * scale, density.fontScale) }
    val deviceConfig = LocalViewConfiguration.current
    val touchConfig = remember(deviceConfig, scale) {
        // 保留界面缩放和系统字号；小于 100% 时补偿 Compose 命中范围的物理尺寸。
        object : ViewConfiguration by deviceConfig {
            override val minimumTouchTargetSize: DpSize = deviceConfig.minimumTouchTargetSize.let { size ->
                val factor = scale.coerceAtMost(1f)
                DpSize(size.width / factor, size.height / factor)
            }
        }
    }
    val deviceFeedback = LocalHapticFeedback.current
    val feedback = remember(deviceFeedback, appearance) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                when (appearance.feedback) {
                    TouchFeedback.STANDARD -> deviceFeedback.performHapticFeedback(hapticFeedbackType)
                    TouchFeedback.LIGHT -> deviceFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    TouchFeedback.OFF -> Unit
                }
            }
        }
    }
    val palette = appearance.palette
    // A null seed delegates to Miuix's live Android palette (including its pre-Android 12 fallback).
    val seed = if (appearance.monet && palette != null) platformDynamicColors(darkTheme).primary else null
    val light = remember { lightColorScheme() }
    val dark = remember { darkColorScheme() }
    val controller = remember(appearance.monet, darkTheme, seed, palette, appearance.spec) {
        ThemeController(
            colorSchemeMode = when {
                appearance.monet && darkTheme -> ColorSchemeMode.MonetDark
                appearance.monet -> ColorSchemeMode.MonetLight
                darkTheme -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.Light
            },
            lightColors = light,
            darkColors = dark,
            keyColor = seed,
            paletteStyle = palette ?: ThemePaletteStyle.TonalSpot,
            colorSpec = appearance.spec,
        )
    }
    CompositionLocalProvider(
        LocalAppearance provides appearance,
        LocalDensity provides scaledDensity,
        LocalViewConfiguration provides touchConfig,
        LocalHapticFeedback provides feedback,
    ) {
        MiuixTheme(controller = controller) {
            // Keep the controller's dynamic-color mode for the glass materials. Only change the
            // canvas, never the elevated card or input surfaces. Read live colors on every change.
            val scheme = MiuixTheme.colorScheme
            val colors = when {
                !darkTheme -> scheme
                appearance.pureBlack -> scheme.copy(background = dark.surface, surface = dark.surface)
                !appearance.monet -> scheme.copy(surface = lerp(dark.surface, dark.background, 0.45f))
                else -> scheme
            }
            MiuixTheme(colors = colors) {
                // Keep the popup host mounted across every appearance change.
                Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) { content() }
            }
        }
    }
}
