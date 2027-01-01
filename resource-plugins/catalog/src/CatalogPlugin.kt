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

class CatalogResourcePlugin : ResourcePlugin, ResourceFeed {
    private fun ExtCatalogItem.tile() = ShelfItem("catalog", storageKey, title.ifBlank { code }, coverUrl, code,
        payload = ExtCatalogItemCodec.encodeList(listOf(this)))
    override suspend fun find(query: String): List<ShelfItem> {
        val source = ExtSourcePluginEngine.activeOrNull() ?: error("请先导入并启用 AVDB 数据源")
        return ExtSourcePluginEngine.fetchList(source, ExtCatalogTab.SEARCH, ExtCatalogSort.DEFAULT,
            ExtCatalogPeriod.WEEK, query, 1).items.take(24).map { it.tile() }
    }
    @Composable override fun Cover(item: ShelfItem, modifier: Modifier) {
        val context = LocalContext.current
        val loader = remember(context) { ExtImageLoader.get(context) }
        val request = remember(item, ResourceSourcePrefs.revision) {
            val referer = ExtCatalogItemCodec.decodeList(item.payload).firstOrNull()?.referer.orEmpty()
            val url = ExtImageDecoder.rewriteWithMirrorPrefix(item.cover, ResourceSourcePrefs.loadExtImageMirrorPrefix())
            coil.request.ImageRequest.Builder(context).data(url).apply {
                ExtCatalogService.imageHeadersFor(referer, url).forEach { (k,v) -> addHeader(k, v) }
                if (url != item.cover) addHeader(ExtImageDecoder.HEADER_FALLBACK_URL, item.cover)
            }.build()
        }
        coil.compose.AsyncImage(request, null, imageLoader = loader, modifier = modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    }
    override fun existingHistory(): List<ShelfItem> {
        val source = ExtSourcePluginEngine.activeOrNull() ?: return emptyList()
        val origins = (source.allBaseUrls + source.webBaseUrl).map(::pluginOrigin).filter { it.isNotEmpty() }
        return ExtCatalogStore.loadHistory().filter { it.detailUrl.isBlank() || pluginOrigin(it.detailUrl) in origins }.map { it.tile() }
    }

    @Composable override fun Settings(close: () -> Unit) {
        val context = LocalContext.current
        ExtPluginPage(close, {}, {}, {}, { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() }, settingsOnly = true)
    }
    @Composable override fun Content(host: ResourcePluginHost) = ExtPluginPage(host.close, host.pick, host.save, host.search, host.message)
}
