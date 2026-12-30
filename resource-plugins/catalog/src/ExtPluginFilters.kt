package com.cloud123.app.ui.resource

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.*
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class PluginDisplay(val label: String) {
    MIXED("混排"), STILLS("剧照"), POSTERS("缩略图");
    fun next() = entries[(ordinal + 1) % entries.size]
    fun icon(): ImageVector = when (this) {
        MIXED -> MiuixSymbols.listView
        STILLS -> MiuixSymbols.movie
        POSTERS -> MiuixSymbols.gridView
    }
}

internal fun ExtCatalogItem.pluginTags() = buildSet {
    if (hasSub) add("字幕")
    if (hasMagnet) add("有资源")
    if (is4k) add("4K")
    if (isHd) add("高清")
    if (isLtx) add("LTX")
    addAll(tags.filter { it.isNotBlank() })
}
internal fun ExtCatalogItem.matchesPluginTags(tags: Set<String>) = pluginTags().containsAll(tags)
internal fun togglePluginTag(current: Set<String>, tag: String) = when {
    tag in current -> current - tag
    current.size >= 5 -> current
    else -> current + tag
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PluginTagPicker(items: List<ExtCatalogItem>, selected: Set<String>, close: () -> Unit, apply: (Set<String>) -> Unit) {
    val accent = rememberExtAccentPalette()
    var selection by remember { mutableStateOf(selected) }
    val labels = remember(items) { (selected + items.flatMap { it.pluginTags() }).take(60) }
    OverlayDialog(show = true, title = "筛选标签", onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (labels.isEmpty()) "此页没有可筛选的标签" else "筛选已加载的影片 · 已选 ${selection.size} / 5", fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEach { label -> ExtFilterPill(label, label in selection, accent, { selection = togglePluginTag(selection, label) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "重置", onClick = { selection = emptySet() }, modifier = Modifier.weight(1f))
                TextButton(text = "查看 ${items.count { it.matchesPluginTags(selection) }} 部", onClick = { apply(selection) },
                    modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}

@Composable
internal fun PluginTopFilter(plugin: ExtSourcePlugin, selected: String, apply: (String) -> Unit) {
    val options = remember(plugin) {
        buildList {
            add("" to "全部")
            plugin.sections.filter { it.label != "动漫" && it.value != "anime" }.sortedBy { sectionOrder(it.label) }
                .forEach { add(it.value to it.label) }
            for (year in java.time.Year.now().value downTo 2008) add(year.toString() to "${year}年")
        }
    }
    var menu by remember { mutableStateOf(false) }
    val c = MiuixTheme.colorScheme
    Box {
        Row(Modifier.clip(RoundedCornerShape(10.dp)).background(c.onSurface.copy(alpha = 0.06f))
            .clickable { menu = true }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(options.firstOrNull { it.first == selected }?.second ?: "全部", color = c.onSurface, fontSize = 14.sp)
            Icon(MiuixSymbols.expandMore1, "筛选 Top250", modifier = Modifier.padding(start = 8.dp).size(16.dp))
        }
        AnchoredActionMenu(expanded = menu, onDismissRequest = { menu = false }, title = "Top250") {
            options.forEach { (value, label) -> AnchoredActionMenuItem(label, MiuixSymbols.filter,
                onClick = { apply(value); menu = false }, selected = value == selected) }
        }
    }
}

internal fun LazyListScope.pluginFilmRows(
    films: List<ExtCatalogItem>, style: PluginDisplay, favorites: Set<String>, accent: ExtAccentPalette,
    translated: Boolean, revision: Any, open: (ExtCatalogItem) -> Unit, favorite: (ExtCatalogItem) -> Unit,
) {
    if (style == PluginDisplay.POSTERS) {
        itemsIndexed(films.chunked(3), key = { i, _ -> "posters_$i" }) { _, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { film ->
                    ExtPosterCard(film, accent, Modifier.weight(1f),
                        translatedTitle = remember(film.title, translated, revision) { ExtTitleTranslator.displayTitle(film.title, translated) },
                        onClick = { open(film) })
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    } else itemsIndexed(films, key = { i, item -> "${style.name}_${i}_${item.storageKey}" }) { _, film ->
        val title = remember(film.title, translated, revision) { ExtTitleTranslator.displayTitle(film.title, translated) }
        if (style == PluginDisplay.MIXED) {
            ExtDualPreviewCard(item = film, isFavorite = film.storageKey in favorites, accent = accent, rankNumber = null,
                translatedTitle = title, onClick = { open(film) }, onToggleFavorite = { favorite(film) })
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(accent.surfaceSoft)) {
                    ExtStillBanner(film) { open(film) }
                }
                Text(title ?: film.title, fontSize = 14.sp, maxLines = 2, modifier = Modifier.clickable { open(film) })
            }
        }
    }
}

@Composable
internal fun PluginSubpage(mode: ExtBrowseMode, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember(mode) { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(visibleState = shown, enter = pluginEnter(), exit = pluginExit()) {
        Column(Modifier.fillMaxSize(), content = content)
    }
}
