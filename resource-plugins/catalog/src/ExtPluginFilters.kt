package com.cloud123.app.ui.resource

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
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
import com.cloud123.app.ui.files.AppSheet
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
internal fun ExtCatalogItem.matchesPluginTags(tags: Set<String>): Boolean {
    val labels = pluginTags().mapTo(hashSetOf(), ::tagKey)
    return tags.all { tagKey(it) in labels }
}
internal fun togglePluginTag(current: Set<String>, tag: String) = when {
    tag in current -> current - tag
    current.size >= MAX_CATALOG_TAGS -> current
    else -> current + tag
}

@Composable
internal fun PluginTagPicker(items: List<ExtCatalogItem>, selected: Set<String>, close: () -> Unit, apply: (Set<String>) -> Unit) {
    CatalogFilterSheet(items, null, CatalogFilters(topics = selected), close, tagsOnly = true) { apply(it.topics) }
}

@Composable
internal fun CatalogFilterSheet(
    items: List<ExtCatalogItem>, endpoint: ExtPluginEndpoint?, selected: CatalogFilters,
    close: () -> Unit, tagsOnly: Boolean = false, sourceGroups: Map<String, List<String>>? = null,
    directoryIssue: Exception? = null, retry: () -> Unit = {}, apply: (CatalogFilters) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var draft by remember { mutableStateOf(selected) }
    val groups = sourceGroups ?: remember(endpoint, items, selected) { catalogTagGroups(endpoint, items, selected.topics, !tagsOnly) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val shortcuts = remember(groups, tagsOnly) {
        buildList {
            if (!tagsOnly) {
                add("基本")
                add("年份")
            }
            addAll(groups.keys)
            if (!tagsOnly) add("时长")
        }
    }
    val years = remember { catalogFilterYears(java.time.Year.now().value) }
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.75f
    AppSheet(onDismiss = close) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (tagsOnly) "筛选标签" else "影片筛选", fontWeight = FontWeight.SemiBold, fontSize = 19.sp,
                    modifier = Modifier.weight(1f))
                Text(if (draft.topics.size == MAX_CATALOG_TAGS) "标签已选满  5 / 5" else "标签  " + draft.topics.size + " / " + MAX_CATALOG_TAGS, fontSize = 13.sp,
                    color = if (draft.topics.isEmpty()) colors.onSurfaceVariantSummary else colors.primary)
            }
            if (sourceGroups != null && sourceGroups.isEmpty()) {
                val hint = when (directoryIssue) {
                    null -> "正在读取分区标签…"
                    is com.cloud123.app.data.ExtLoginRequiredException -> "站源需要登录，点此登录"
                    is com.cloud123.app.data.ResourceVerificationRequiredException -> "站源需要验证，点此验证"
                    else -> "标签目录加载失败，点此重试"
                }
                Text(hint, color = colors.primary, fontSize = 14.sp, modifier = Modifier.fillMaxWidth()
                    .clickable(enabled = directoryIssue != null, onClick = retry).padding(vertical = 14.dp))
            }
            if (!tagsOnly) {
                val highlighted by remember(shortcuts) { derivedStateOf {
                    val layout = listState.layoutInfo
                    if (layout.totalItemsCount > 0 && !listState.canScrollForward) shortcuts.lastIndex
                    else layout.visibleItemsInfo.firstOrNull { it.offset + it.size > layout.viewportStartOffset + 24 }?.index ?: 0
                } }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    shortcuts.forEachIndexed { index, title ->
                        val active = highlighted == index
                        Text(title, color = if (active) colors.primary else colors.onSurfaceVariantSummary,
                            fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                scope.launch { listState.scrollToItem(index) }
                            }.padding(horizontal = 6.dp, vertical = 11.dp))
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.dividerLine))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = !tagsOnly), state = listState,
                contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!tagsOnly) {
                    item {
                        ChoiceRow("基本") {
                            ExtListFilter.entries.forEach { option ->
                                ChoiceChip(option.label, draft.basic == option) { draft = draft.copy(basic = option) }
                            }
                        }
                    }
                    item {
                        ChoiceRow("年份") {
                            ChoiceChip("全部", draft.year == null) { draft = draft.copy(year = null, month = null) }
                            years.forEach { year ->
                                ChoiceChip(year.toString(), draft.year == year) { draft = draft.copy(year = year) }
                            }
                        }
                        if (draft.year != null) {
                            Spacer(Modifier.height(12.dp))
                            ChoiceRow("月份") {
                                ChoiceChip("全部", draft.month == null) { draft = draft.copy(month = null) }
                                for (month in 1..12) ChoiceChip(month.toString() + "月", draft.month == month) {
                                    draft = draft.copy(month = month)
                                }
                            }
                        }
                    }
                }
                groups.forEach { (label, options) ->
                    if (options.isNotEmpty()) item {
                        ChoiceRow(label) {
                            ChoiceChip("全部", options.none { it in draft.topics }) {
                                draft = draft.copy(topics = draft.topics - options.toSet())
                            }
                            for (tag in options) ChoiceChip(tag, tag in draft.topics,
                                enabled = tag in draft.topics || draft.topics.size < MAX_CATALOG_TAGS) {
                                draft = draft.copy(topics = togglePluginTag(draft.topics, tag))
                            }
                        }
                    }
                }
                if (!tagsOnly) item {
                    ChoiceRow("时长") {
                        for (duration in CatalogDuration.entries) ChoiceChip(duration.label, draft.duration == duration) {
                            draft = draft.copy(duration = duration)
                        }
                    }
                }
                if (groups.values.all { it.isEmpty() }) item {
                    Text("当前分区暂无标签", color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.dividerLine))
            val hint = when {
                draft.isEmpty -> "跨组多选时，影片需同时满足所选条件"
                tagsOnly -> "已加载范围  ·  " + draft.summary
                else -> draft.summary
            }
            Text(hint, maxLines = 1, color = colors.onSurfaceVariantSummary, fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp, top = 9.dp).horizontalScroll(rememberScrollState()))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "重置", onClick = {
                    draft = CatalogFilters()
                    scope.launch { listState.scrollToItem(0) }
                }, modifier = Modifier.weight(1f))
                TextButton(text = "确定", onClick = { apply(draft) }, modifier = Modifier.weight(1.7f),
                    colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(title: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(title, modifier = Modifier.width(52.dp).padding(start = 3.dp, top = 8.dp),
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) { content() }
    }
}

@Composable
private fun ChoiceChip(label: String, checked: Boolean, enabled: Boolean = true, click: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val color = if (checked) colors.primary else colors.onSurfaceVariantSummary
    Box(Modifier.clip(RoundedCornerShape(10.dp))
        .background(colors.primary.copy(alpha = if (checked) 0.115f else 0f))
        .selectable(checked, enabled = enabled, role = Role.Button, onClick = click)
        .heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 14.sp, fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
            color = if (enabled) color else color.copy(alpha = 0.38f))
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
