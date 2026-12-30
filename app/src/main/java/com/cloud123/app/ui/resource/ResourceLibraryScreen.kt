package com.cloud123.app.ui.resource

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.ResourceSearchItem

@Composable
fun ResourceLibraryScreen(
    bottomClearance: Dp = 0.dp,
    onOpenTransfer: (CloudProvider) -> Unit = {},
    onMagnetPlayback: (ResourceSearchItem, () -> Unit) -> Unit,
    pluginOpen: Boolean,
    onPluginOpen: (Boolean) -> Unit,
) {
    PluginLibrary(bottomClearance, onOpenTransfer, onMagnetPlayback, pluginOpen, onPluginOpen)
}
