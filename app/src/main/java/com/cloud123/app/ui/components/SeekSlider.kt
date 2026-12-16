package com.cloud123.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Slider

/** Miuix handles tap, drag and accessibility. Only commit after a real value change. */
@Composable
internal fun SeekSlider(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    onFinished: () -> Unit,
    maxValue: Float,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val end = maxValue.coerceAtLeast(1f)
    val changed = remember(enabled) { mutableStateOf(false) }
    Slider(
        value = (progress / end).coerceIn(0f, 1f),
        onValueChange = {
            changed.value = true
            onProgressChange(it * end)
        },
        onValueChangeFinished = {
            if (changed.value) {
                changed.value = false
                onFinished()
            }
        },
        enabled = enabled,
        height = 10.dp,
        modifier = modifier.fillMaxWidth().heightIn(min = 36.dp),
    )
}
