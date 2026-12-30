package com.cloud123.app.ui.resource

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import com.cloud123.app.core.*
import com.cloud123.app.data.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MikanResourcePlugin : ResourcePlugin {
    private var selected: MikanBangumi? = null
    @Composable override fun Settings(close: () -> Unit) = MikanOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val context = LocalContext.current
        var detail by remember { mutableStateOf(selected) }
        SideEffect { selected = detail }
        val current = detail
        Box(Modifier.fillMaxSize()) {
            val url = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
            MikanSection(baseUrl = url, bottomClearance = host.bottom, onPickItem = host.pick,
                onShowToast = host.message, onOpenDetail = { detail = it }, headerContent = {})
            if (current != null) Box(Modifier.detailOverlaySurface(MiuixTheme.colorScheme.background)) {
                MikanDetailScreen(baseUrl = url, bangumi = current, bottomClearance = host.bottom,
                    onClose = { detail = null }, onPickItem = host.pick, onShowToast = host.message)
            }
        }
    }
}
