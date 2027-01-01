package com.cloud123.app.ui.resource

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.SharedPlaybackPlaylist

interface ResourcePlugin {
    @Composable fun Content(host: ResourcePluginHost)
    @Composable fun Settings(close: () -> Unit)
}

class ResourcePluginHost(
    val bottom: Dp,
    val close: () -> Unit,
    val message: (String) -> Unit,
    val transfer: (CloudProvider) -> Unit,
    val play: (ResourceSearchItem, () -> Unit) -> Unit,
    val pick: (ResourceSearchItem) -> Unit,
    val save: (ResourceSearchItem) -> Unit,
    val search: (String) -> Unit,
    val searchQuery: String,
    val consumeQuery: () -> Unit,
    val playShared: (SharedPlaybackPlaylist) -> Unit = {},
)

internal object ResourceLibrarySessionState {
    var pluginOpen = false
    var managing = false
    var selectedId = ""
}
