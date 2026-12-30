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

class LumenResourcePlugin : ResourcePlugin {
    private var selected: LumenItem? = null
    @Composable override fun Settings(close: () -> Unit) = LumenOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val context = LocalContext.current
        var detail by remember { mutableStateOf(selected) }
        SideEffect { selected = detail }
        val current = detail
        Box(Modifier.fillMaxSize()) {
            val notice = LumenTransferManager.latestToast
            LaunchedEffect(notice?.first) {
                if (notice != null) { host.message(notice.second); LumenTransferManager.consumeToast(notice.first) }
            }
            LumenSection(bottomClearance = host.bottom, headerContent = {}, onOpenDetail = { detail = it }, onShowToast = host.message)
            if (current != null) Box(Modifier.detailOverlaySurface(MiuixTheme.colorScheme.background)) {
                LumenDetailScreen(
                    item = current,
                    bottomClearance = host.bottom,
                    onClose = { detail = null },
                    onOpenShareLink = { link -> detail = null; SharedLinkInbox.offer(link) },
                    onPlayShared = { playlist -> host.playShared(playlist) },
                    onShowToast = host.message,
                )
            }
        }
    }
}
