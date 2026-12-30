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

internal sealed interface ExtOverlayEntry {
    val key: String

    // 滚动位置只属于栈中的这次访问；同一作品再次打开也创建全新的页面。
    class Detail(val item: ExtCatalogItem) : ExtOverlayEntry {
        override val key = "d:" + java.util.UUID.randomUUID()
        var scroll = 0 to 0
    }

    data class Actor(val actor: ExtCatalogActor, val referer: String) : ExtOverlayEntry {
        override val key: String = "a:${actor.storageKey}"
    }

    data class Collection(val collection: ExtCatalogCollection) : ExtOverlayEntry {
        override val key: String = "c:${collection.storageKey}"
    }
}
internal data class ExtOverlayFrame(
    val entry: ExtOverlayEntry,
    val depth: Int,
)
internal object CatalogSession {
    var pluginKey = ""
    var extOverlayStack: List<ExtOverlayEntry> = emptyList()
    var extCatalogReloadSignal = 0
    fun clear() { pluginKey = ""; extOverlayStack = emptyList(); extCatalogReloadSignal = 0 }
}

class CatalogResourcePlugin : ResourcePlugin {
    @Composable override fun Settings(close: () -> Unit) = CatalogOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        var editing by remember { mutableStateOf(false) }
        if (editing) CatalogOptions(onClose = { editing = false }, openPluginImportSignal = 1)
        else ExtPluginPage(onExit = host.close, onPick = host.pick, onSave = host.save,
            onImport = { editing = true }, onGlobalSearch = host.search, onShowToast = host.message)
    }
}
