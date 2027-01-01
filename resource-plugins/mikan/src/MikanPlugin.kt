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

class MikanResourcePlugin : ResourcePlugin, ResourceFeed {
    private fun MikanBangumi.tile() = ShelfItem("mikan", id, title, coverUrl, updateText)
    override suspend fun find(query: String): List<ShelfItem> {
        val result = MikanApi.search(ResourceSourcePrefs.loadMikanBaseUrl(), query)
        return result.bangumis.take(24).map { it.tile() } + result.episodes.filter { it.magnet.isNotBlank() }.take(10).map {
            ShelfItem("mikan", it.id, it.title, status = it.sizeText,
                link = ResourceSearchItem(it.id, "mikan", "蜜柑计划", it.title, it.magnet, it.sizeText, it.dateText))
        }
    }
    override suspend fun updates(items: List<ShelfItem>) = items.map { item ->
        val detail = MikanApi.fetchDetail(ResourceSourcePrefs.loadMikanBaseUrl(), item.id)
        item.copy(status = detail.episodes.firstOrNull()?.title ?: item.status, cover = detail.coverUrl.ifBlank { item.cover })
    }

    private var selected: MikanBangumi? = null
    @Composable override fun Settings(close: () -> Unit) = MikanOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val target = LocalShelfTarget.current
        var detail by remember(target) { mutableStateOf(target?.let { MikanBangumi(it.id, it.title, it.cover, it.status) } ?: selected) }
        SideEffect { selected = detail }
        val current = detail
        Box(Modifier.fillMaxSize()) {
            val url = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
            MikanSection(baseUrl = url, bottomClearance = host.bottom, onPickItem = host.pick,
                onShowToast = host.message, onOpenDetail = { detail = it }, headerContent = {})
            if (current != null) Box(Modifier.detailOverlaySurface(MiuixTheme.colorScheme.background)) {
                RecordVisit(current.tile())
                MikanDetailScreen(baseUrl = url, bangumi = current, bottomClearance = host.bottom,
                    onClose = { detail = null }, onPickItem = host.pick, onShowToast = host.message)
            }
        }
    }
}
