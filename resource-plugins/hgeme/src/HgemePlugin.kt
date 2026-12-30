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

class HgemeResourcePlugin : ResourcePlugin {
    private var selected: HgemeItem? = null
    @Composable override fun Settings(close: () -> Unit) = HgemeOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val context = LocalContext.current
        var detail by remember { mutableStateOf(selected) }
        SideEffect { selected = detail }
        val current = detail
        Box(Modifier.fillMaxSize()) {
            val url = remember(revision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
            var web by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize()) {
                HgemeSection(initialUrl = url, bottomClearance = host.bottom, isActive = current == null,
                    openWebSignal = web, onPickItem = host.save, onShowToast = host.message, onOpenDetail = { detail = it })
            }
            if (current != null) Box(Modifier.detailOverlaySurface(MiuixTheme.colorScheme.background)) {
                HgemeDetailScreen(baseUrl = url, item = current, bottomClearance = host.bottom,
                    onClose = { detail = null }, onPickItem = host.pick, onShowToast = host.message,
                    onRequireLogin = { detail = null; web++ })
            }
        }
    }
}
