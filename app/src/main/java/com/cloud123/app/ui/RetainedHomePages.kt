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
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/** Retain initialized destinations while measuring and placing only the selected page. */
@Composable
internal fun RetainedHomePages(
    activePage: Int,
    accountKey: String,
    modifier: Modifier = Modifier,
    page: @Composable (index: Int, active: Boolean) -> Unit,
) {
    val coercedActive = activePage.coerceIn(0, 3)
    val initialized = remember(accountKey) { mutableStateListOf(coercedActive) }

    // Give the initial page its first frame before starting low-priority, staggered composition.
    LaunchedEffect(accountKey) {
        // Two frame boundaries ensure the first visible frame can be committed first.
        withFrameNanos { }
        withFrameNanos { }
        delay(700)
        for (index in 0..3) {
            if (index !in initialized) initialized.add(index)
            yield()
            delay(250)
        }
    }

    SideEffect { if (coercedActive !in initialized) initialized.add(coercedActive) }

    Layout(
        modifier = modifier,
        content = {
            for (index in 0..3) {
                // A direct tap bypasses the warm-up queue, even before SideEffect runs.
                if (index in initialized || index == coercedActive) {
                    key(accountKey, index) {
                        Box(Modifier.layoutId(index)) { page(index, index == coercedActive) }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        // No alpha stacking: hidden children are neither measured nor placed/drawn.
        val target = measurables.firstOrNull { it.layoutId == coercedActive } ?: measurables.first()
        val active = target.measure(constraints)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else active.width
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else active.height
        layout(width, height) { active.place(0, 0) }
    }
}
