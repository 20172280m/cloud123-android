package com.cloud123.app.ui.files

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer

/** One incoming list, one layer translation: no outgoing list, fade or size animation. */
@Composable
internal fun FolderSlideContent(
    folderId: String,
    direction: FolderNavigationDirection,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var previousFolderId by remember { mutableStateOf(folderId) }
    // Start offscreen in the first frame; remembering only the folder identity means
    // selection, loading, folder sizes and pagination never restart the animation.
    val offsetFraction = remember(folderId) {
        Animatable(folderSlideStart(previousFolderId, folderId, direction))
    }
    SideEffect { previousFolderId = folderId }
    LaunchedEffect(offsetFraction) {
        if (offsetFraction.value != 0f) {
            offsetFraction.animateTo(0f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
        }
    }
    Box(modifier.clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                // Read animated state in the layer block, not composition or layout.
                translationX = size.width * offsetFraction.value
            },
        ) {
            key(folderId) { content() }
        }
    }
}

internal fun folderSlideStart(
    previousFolderId: String,
    folderId: String,
    direction: FolderNavigationDirection,
): Float = if (previousFolderId == folderId) 0f else when (direction) {
    FolderNavigationDirection.FORWARD -> 1f
    FolderNavigationDirection.BACKWARD -> -1f
    FolderNavigationDirection.NONE -> 0f
}
