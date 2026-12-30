package com.cloud123.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.HomeTab
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/** Retain initialized destinations while measuring and placing only the selected page. */
@Composable
internal fun RetainedHomePages(
    activePage: HomeTab,
    visibleTabs: List<HomeTab>,
    accountKey: String,
    modifier: Modifier = Modifier,
    page: @Composable (tab: HomeTab, active: Boolean) -> Unit,
) {
    val initialized = remember(accountKey) { mutableStateListOf(activePage) }
    var lastTab by remember(accountKey) { mutableStateOf(activePage) }
    var direction by remember(accountKey) { mutableIntStateOf(0) }
    val enterProgress = remember(accountKey) { Animatable(1f) }

    LaunchedEffect(activePage) {
        if (activePage == lastTab) return@LaunchedEffect
        val prevIndex = visibleTabs.indexOf(lastTab).takeIf { it >= 0 } ?: lastTab.ordinal
        val nextIndex = visibleTabs.indexOf(activePage).takeIf { it >= 0 } ?: activePage.ordinal
        direction = if (nextIndex >= prevIndex) 1 else -1
        lastTab = activePage
        enterProgress.snapTo(0f)
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        )
    }

    // Give the initial page its first frame before starting low-priority, staggered composition of visible tabs.
    LaunchedEffect(accountKey, visibleTabs) {
        // Two frame boundaries ensure the first visible frame can be committed first.
        withFrameNanos { }
        withFrameNanos { }
        delay(700)
        for (tab in visibleTabs) {
            if (tab !in initialized) initialized.add(tab)
            yield()
            delay(250)
        }
    }

    SideEffect { if (activePage !in initialized) initialized.add(activePage) }

    Layout(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                val p = enterProgress.value
                alpha = 0.88f + 0.12f * p
                translationX = (1f - p) * direction * 24.dp.toPx()
            },
        content = {
            for (tab in HomeTab.entries) {
                // A direct tap bypasses the warm-up queue, even before SideEffect runs.
                if (tab in initialized || tab == activePage) {
                    key(accountKey, tab) {
                        Box(Modifier.layoutId(tab)) { page(tab, tab == activePage) }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        // No alpha stacking: hidden children are neither measured nor placed/drawn.
        val target = measurables.firstOrNull { it.layoutId == activePage } ?: measurables.first()
        val active = target.measure(constraints)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else active.width
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else active.height
        layout(width, height) { active.place(0, 0) }
    }
}
