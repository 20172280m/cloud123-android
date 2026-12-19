package com.cloud123.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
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
        modifier = modifier,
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
