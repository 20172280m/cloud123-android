package com.cloud123.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.cloud123.app.core.HomeTab
import com.cloud123.app.ui.theme.DockStyle
import com.cloud123.app.ui.theme.LocalAppearance
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush

/** Fade the scrolling text behind the controls, including the system navigation inset. */
@Composable
internal fun Modifier.dockScrim(): Modifier {
    val surface = MiuixTheme.colorScheme.surface
    return drawWithCache {
        val fade = Brush.verticalGradient(0f to surface.copy(alpha = 0f), 0.32f to surface.copy(alpha = 0.90f), 0.55f to surface)
        onDrawBehind { drawRect(fade) }
    }
}

internal fun HomeTab.navIcon(): ImageVector = when (this) {
    HomeTab.FILES -> MiuixSymbols.folder
    HomeTab.MEDIA_LIBRARY -> MiuixSymbols.movie
    HomeTab.TRANSFER -> MiuixSymbols.transfer
    HomeTab.SHARES -> MiuixSymbols.share
    HomeTab.RESOURCES -> MiuixSymbols.search
    HomeTab.MINE -> MiuixSymbols.profile
}

@Composable
internal fun HomeNavigationBar(
    tabs: List<HomeTab>,
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    onLongPressFiles: () -> Unit,
    backdrop: Backdrop?,
    railWidth: Dp = 0.dp,
) {
    if (tabs.isEmpty()) return
    val items = remember(tabs) {
        tabs.map { GlassNavigationItem(it.navIcon(), it.label, it.label) }
    }
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0)
    val filesSlot = tabs.indexOf(HomeTab.FILES)
    val selectByIndex: (Int) -> Unit = { idx ->
        tabs.getOrNull(idx)?.let(onSelect)
    }
    val toggleFiles by rememberUpdatedState(onLongPressFiles)
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val style = LocalAppearance.current.dock
    val railScroll = rememberScrollState()
    val gestures = Modifier
        .semantics {
            if (filesSlot >= 0) {
                customActions = listOf(CustomAccessibilityAction("显示或隐藏保险箱入口") {
                    toggleFiles()
                    true
                })
            }
        }
        .pointerInput(items.size, filesSlot, rtl, haptics, style, railWidth, railScroll) {
            if (filesSlot < 0) return@pointerInput
            // Let Miuix handle taps, swipes, and animation. Intercept only a stationary
            // long press on the 「文件」 slot, before the bar can select it on release.
            val inset = if (style == DockStyle.STANDARD) 0f else GlassNavigationBarDefaults.ContentPaddingHorizontal.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val x = if (rtl) size.width - down.position.x else down.position.x
                if (railWidth > 0.dp) {
                    // Match the expanded rc06 rail's 64 dp header and the scrolled slot row.
                    val top = GlassNavigationRailDefaults.CollapsedTop.toPx()
                    val y = down.position.y - top
                    val rowY = y + railScroll.value - 64.dp.toPx()
                    val rowHeight = GlassNavigationRailDefaults.CollapsedHeight -
                        GlassNavigationBarDefaults.IndicatorPaddingVertical * 2 + 4.dp
                    val margin = GlassNavigationRailDefaults.Margin.toPx()
                    val rowTop = filesSlot * rowHeight.toPx()
                    if (x < margin || x > size.width - margin || y < 60.dp.toPx() ||
                        rowY < rowTop || rowY >= rowTop + rowHeight.toPx()
                    ) return@awaitEachGesture
                } else {
                    val slotWidth = (size.width - 2 * inset) / items.size
                    val slotLeft = inset + filesSlot * slotWidth
                    val slotRight = slotLeft + slotWidth
                    if (x < slotLeft || x >= slotRight) return@awaitEachGesture
                }
                val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val point = event.changes.singleOrNull() ?: break
                        if (point.id != down.id || point.isConsumed || !point.pressed ||
                            (point.position - down.position).getDistance() > viewConfiguration.touchSlop
                        ) break
                    }
                    true
                }
                if (cancelled == null) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    toggleFiles()
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        }
    if (railWidth > 0.dp) {
        GlassNavigationRail(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = selectByIndex,
            backdrop = backdrop,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                .width(railWidth + GlassNavigationRailDefaults.Margin * 2)
                .then(gestures),
            showToggle = false,
            expandedWidth = railWidth,
            scrollState = railScroll,
            defaultWindowInsetsPadding = false,
        )
        return
    }
    if (style == DockStyle.STANDARD) {
        NavigationBar(modifier = gestures) {
            items.forEachIndexed { index, item ->
                NavigationBarItem(
                    selected = index == selectedIndex,
                    onClick = { selectByIndex(index) },
                    icon = item.icon,
                    label = item.label.orEmpty(),
                )
            }
        }
        return
    }

    val shape = remember { GlassShape(CornerSize(50), CornerSize(50), CornerSize(50), CornerSize(50)) }
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val material = GlassNavigationBarDefaults.material()
    // Keep the inset outside both siblings so their silhouettes line up even with large labels.
    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .widthIn(max = 540.dp)
            .padding(horizontal = if (tabs.size >= 5) 14.dp else 24.dp, vertical = 8.dp),
    ) {
        // rc06 renders the standard bar with shading disabled. For the liquid variant,
        // record the refracted page in a sibling and let the bar sample that exact layer.
        // The indicator, text and icons stay sharp and never feed back into the recording.
        val liquid = style == DockStyle.LIQUID && backdrop != null
        val source = if (backdrop != null && liquid) {
            val lens = rememberLayerBackdrop()
            Box(
                Modifier.matchParentSize()
                    .layerBackdrop(lens)
                    .glass(
                        backdrop = backdrop,
                        shape = shape,
                        style = GlassDefaults.style(isDark = dark),
                        shading = true,
                    ),
            )
            lens
        } else backdrop
        GlassNavigationBar(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = selectByIndex,
            backdrop = source,
            modifier = gestures,
            defaultWindowInsetsPadding = false,
            shape = shape,
            // The lens already applies the style's blur. Keep the theme's contrast layers.
            material = if (liquid) material.copy(blurRadius = 0.dp) else material,
        )
    }
}
