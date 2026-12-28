package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.ThemeMode
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.DockStyle
import com.cloud123.app.ui.theme.HeaderStyle
import com.cloud123.app.ui.theme.LocalAppearance
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.theme.TouchFeedback
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Composable
internal fun ThemeSettingsScreen(
    onClose: () -> Unit,
    onOpenHomeNav: (() -> Unit)? = null,
) {
    BackHandler(onBack = onClose)
    ThemeSettingsContent(onClose, AppearanceStore.mode, AppearanceStore::select, onOpenHomeNav)
}

@Composable
internal fun ThemeSettingsContent(
    onClose: () -> Unit,
    mode: ThemeMode,
    onMode: (ThemeMode) -> Unit,
    onOpenHomeNav: (() -> Unit)? = null,
) {
    val appearance = LocalAppearance.current
    PageScaffold(
        title = "主题设置",
        onBack = onClose,
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
    ) {
        PreferenceGroup("显示") {
            OverlayDropdownPreference(
                title = "主题模式",
                items = ThemeMode.entries.map { it.label },
                selectedIndex = mode.ordinal,
                onSelectedIndexChange = { onMode(ThemeMode.entries[it]) },
            )
            SwitchPreference(
                title = "深色使用纯黑背景",
                checked = appearance.pureBlack,
                onCheckedChange = appearance::enablePureBlack,
            )
            var scale by remember(appearance.scale) { mutableFloatStateOf(appearance.scale.toFloat()) }
            SliderPreference(
                title = "界面缩放",
                value = scale,
                valueText = "${scale.roundToInt()}%",
                valueRange = 80f..120f,
                steps = 7,
                onValueChange = { scale = it },
                onValueChangeFinished = { appearance.selectScale(scale.roundToInt()) },
            )
        }
        PreferenceGroup("色彩") {
            SwitchPreference(
                title = "使用 Monet 取色",
                checked = appearance.monet,
                onCheckedChange = appearance::enableMonet,
            )
            if (appearance.monet) {
                val palette = appearance.palette
                OverlayDropdownPreference(
                    title = "色彩风格",
                    items = listOf("跟随系统") + ThemePaletteStyle.entries.map { it.displayName() },
                    selectedIndex = (palette?.ordinal ?: -1) + 1,
                    onSelectedIndexChange = { appearance.selectPalette(ThemePaletteStyle.entries.getOrNull(it - 1)) },
                )
                // Miuix automatically selects the platform spec, 2021 or CMF 2026 for other styles.
                if (palette == ThemePaletteStyle.TonalSpot || palette == ThemePaletteStyle.Neutral ||
                    palette == ThemePaletteStyle.Vibrant || palette == ThemePaletteStyle.Expressive
                ) {
                    OverlayDropdownPreference(
                        title = "色彩标准",
                        items = listOf("Material 3 2021", "Material 3 Expressive 2025"),
                        selectedIndex = appearance.spec.ordinal,
                        onSelectedIndexChange = { appearance.selectSpec(ThemeColorSpec.entries[it]) },
                    )
                }
            }
        }
        PreferenceGroup("导航") {
            val supported = isRuntimeShaderSupported()
            SwitchPreference(
                title = "模糊效果",
                summary = if (supported) null else "实时玻璃效果需要 Android 13 或更高版本，当前使用兼容背景",
                checked = appearance.blur && supported,
                enabled = supported,
                onCheckedChange = appearance::enableBlur,
            )
            OverlayDropdownPreference(
                title = "顶栏样式",
                items = HeaderStyle.entries.map { it.label },
                selectedIndex = appearance.header.ordinal,
                onSelectedIndexChange = { appearance.selectHeader(HeaderStyle.entries[it]) },
            )
            OverlayDropdownPreference(
                title = "底栏样式",
                items = DockStyle.entries.map { it.label },
                selectedIndex = appearance.dock.ordinal,
                onSelectedIndexChange = { appearance.selectDock(DockStyle.entries[it]) },
            )
            if (appearance.dock == DockStyle.OS4) {
                SwitchPreference(
                    title = "横屏玻璃导航",
                    summary = "横屏且宽度足够时，在侧边显示导航栏",
                    checked = appearance.landscapeRail,
                    onCheckedChange = appearance::enableLandscapeRail,
                )
            }
            if (onOpenHomeNav != null) {
                val context = LocalContext.current
                val navRevision = DisplayPrefs.homeNavRevision
                val visibleTabs = remember(navRevision) { DisplayPrefs.visibleTabs(context) }
                ArrowPreference(
                    title = "底栏显示标签",
                    summary = visibleTabs.joinToString(" · ") { it.label },
                    onClick = onOpenHomeNav,
                )
            }
        }
        PreferenceGroup("交互") {
            OverlayDropdownPreference(
                title = "触觉反馈",
                items = TouchFeedback.entries.map { it.label },
                selectedIndex = appearance.feedback.ordinal,
                onSelectedIndexChange = { appearance.selectFeedback(TouchFeedback.entries[it]) },
            )
        }
    }
}

private fun ThemePaletteStyle.displayName(): String = when (this) {
    ThemePaletteStyle.TonalSpot -> "Tonal Spot"
    ThemePaletteStyle.Neutral -> "中性"
    ThemePaletteStyle.Vibrant -> "鲜艳"
    ThemePaletteStyle.Expressive -> "表现力"
    ThemePaletteStyle.FruitSalad -> "Fruit Salad"
    ThemePaletteStyle.Cmf -> "CMF"
    else -> name
}
