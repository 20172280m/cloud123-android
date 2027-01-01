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

class HgemeResourcePlugin : ResourcePlugin, ResourceFeed {
    private fun HgemeItem.tile() = ShelfItem("hgeme", id, title, coverUrl, statusText.ifBlank { year }, dir)
    private fun node(): String {
        val base = ResourceSourcePrefs.loadHgemeBaseUrl()
        check(!HgemeApi.isNavBase(base)) { "请先在观影设置选择节点" }
        return base
    }
    override suspend fun find(query: String) = HgemeApi.fetchSearch(node(), query).take(24).map { it.tile() }
    override suspend fun updates(items: List<ShelfItem>) = items.map { item ->
        val detail = HgemeApi.fetchDetail(node(), item.ref, item.id)
        item.copy(status = detail.statusText.ifBlank { detail.year }, cover = detail.coverUrl.ifBlank { item.cover })
    }

    private var selected: HgemeItem? = null
    @Composable override fun Settings(close: () -> Unit) = HgemeOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val target = LocalShelfTarget.current
        var detail by remember(target) { mutableStateOf(target?.let { HgemeItem(it.id, it.ref, it.title, statusText = it.status, coverUrl = it.cover) } ?: selected) }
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
                RecordVisit(current.tile())
                HgemeDetailScreen(baseUrl = url, item = current, bottomClearance = host.bottom,
                    onClose = { detail = null }, onPickItem = host.pick, onShowToast = host.message,
                    onRequireLogin = { detail = null; web++ })
            }
        }
    }
}
