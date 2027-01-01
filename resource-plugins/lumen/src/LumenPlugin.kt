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

class LumenResourcePlugin : ResourcePlugin, ResourceFeed {
    private fun LumenItem.tile() = ShelfItem("lumen", id, displayTitle, cardPosterUrl,
        if (episodes > 0) episodes.toString() + " 集" else addedAt, LumenCredentialStore.loadBaseUrl())
    private suspend fun catalog(refresh: Boolean = false) = LumenApi.loadCatalog(com.cloud123.app.AppGraph.appContext, forceRefresh = refresh)
    override suspend fun find(query: String) = catalog().filter { item ->
        listOf(item.displayTitle, item.titleEn, item.titleOriginal, item.pinyin, item.cast).any { it.contains(query, true) }
    }.take(24).map { it.tile() }
    override suspend fun updates(items: List<ShelfItem>): List<ShelfItem> {
        val ids = items.map { it.id }.toSet()
        return catalog(true).filter { it.id in ids }.map { it.tile() }
    }

    private var selected: LumenItem? = null
    @Composable override fun Settings(close: () -> Unit) = LumenOptions(onClose = close)
    @Composable override fun Content(host: ResourcePluginHost) {
        val revision = ResourceSourcePrefs.revision
        val target = LocalShelfTarget.current
        var detail by remember(target) { mutableStateOf(target?.let { LumenItem(it.id, it.title, posterRaw = it.cover) } ?: selected) }
        LaunchedEffect(target) {
            if (target != null) {
                val full = try { catalog().firstOrNull { it.id == target.id } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
                if (full != null && detail?.id == target.id) detail = full
            }
        }
        SideEffect { selected = detail }
        val current = detail
        Box(Modifier.fillMaxSize()) {
            val notice = LumenTransferManager.latestToast
            LaunchedEffect(notice?.first) {
                if (notice != null) { host.message(notice.second); LumenTransferManager.consumeToast(notice.first) }
            }
            LumenSection(bottomClearance = host.bottom, headerContent = {}, onOpenDetail = { detail = it }, onShowToast = host.message)
            if (current != null) Box(Modifier.detailOverlaySurface(MiuixTheme.colorScheme.background)) {
                RecordVisit(target?.takeIf { it.id == current.id } ?: current.tile())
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
