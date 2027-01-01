package com.cloud123.app.ui.resource

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogTab
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

// 横滑时邻页只展示已有内容，落定后才允许分页和补取剧照。
internal val LocalCatalogPageActive = compositionLocalOf { true }

internal val pluginHomeTabs = listOf(ExtCatalogTab.RECOMMEND, ExtCatalogTab.RANKING, ExtCatalogTab.FOLLOWING, ExtCatalogTab.HISTORY)

internal data class HomeTabRoute(val start: Int, val tabs: List<ExtCatalogTab>)

// 跨标签点选时，将出发页临时放在目标页旁边，只滑一屏。手势仍沿用原顺序。
internal fun homeTabRoute(from: Int, to: Int): HomeTabRoute {
    val start = to - (to - from).compareTo(0)
    if (start == from) return HomeTabRoute(from, pluginHomeTabs)
    return HomeTabRoute(start, pluginHomeTabs.toMutableList().apply {
        this[start] = pluginHomeTabs[from]
        this[from] = pluginHomeTabs[start]
    })
}

private suspend fun PagerState.slideToTab(target: Int, setTabs: (List<ExtCatalogTab>) -> Unit) {
    val motion = tween<Float>(300, easing = FastOutSlowInEasing)
    if (abs(currentPage - target) <= 1) {
        animateScrollToPage(target, animationSpec = motion)
        return
    }
    scroll {
        val from = currentPage
        val route = homeTabRoute(from, target)
        try {
            setTabs(route.tabs)
            updateCurrentPage(route.start)
            updateTargetPage(target)
            val distance = (target - route.start) * layoutInfo.pageSize.toFloat()
            var consumed = 0f
            animate(0f, distance, animationSpec = motion) { value, _ ->
                consumed += scrollBy(value - consumed)
            }
        } finally {
            // 新手势或下一次点击打断动画时，先将可见页还原到真实索引。
            setTabs(pluginHomeTabs)
            if (currentPage != target) updateCurrentPage(from)
        }
    }
}

internal val pluginSections = listOf("有码", "无码", "欧美", "动漫", "FC2")
internal fun sectionOrder(label: String) = pluginSections.indexOf(label).takeIf { it >= 0 } ?: Int.MAX_VALUE
internal fun matchesCatalogSection(item: ExtCatalogItem, section: String): Boolean {
    val category = item.category.lowercase()
    return section == "全部" || item.category.equals(section, true) || item.tags.any { it.equals(section, true) } ||
        when (section) {
            "有码" -> category == "censored"
            "无码" -> category == "uncensored"
            "欧美" -> category == "western"
            "动漫" -> category == "anime"
            "FC2" -> item.code.startsWith("FC2", true)
            else -> false
        }
}

@Composable
internal fun PluginTabs(labels: List<String>, selected: String, onSelect: (String) -> Unit) {
    val c = MiuixTheme.colorScheme
    val accent = rememberExtAccentPalette()
    val bounds = remember(labels) { mutableStateMapOf<String, Pair<Int, Int>>() }
    val scroll = rememberScrollState()
    val active = bounds[selected]
    val x by animateIntAsState(active?.first ?: 0, tween(250), label = "tabPosition")
    val width by animateIntAsState(active?.second ?: 0, tween(250), label = "tabWidth")
    LaunchedEffect(selected, active, scroll.viewportSize) {
        if (active != null && scroll.viewportSize > 0) {
            val aim = (active.first + active.second / 2 - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue)
            scroll.animateScrollTo(aim, tween(250))
        }
    }
    Box(Modifier.fillMaxWidth().height(48.dp)) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(0.7.dp).background(c.dividerLine))
        Box(Modifier.fillMaxSize().horizontalScroll(scroll)) {
            Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEach { label ->
                    val checked = label == selected
                    val color by animateColorAsState(if (checked) c.primary else c.onSurfaceVariantSummary, tween(180), label = "tabColor")
                    val inset = with(LocalDensity.current) { 17.dp.roundToPx() }
                    Box(Modifier.fillMaxHeight().onPlaced { pos ->
                        bounds[label] = (pos.positionInParent().x.roundToInt() + inset) to (pos.size.width - inset * 2).coerceAtLeast(0)
                    }.clickable { onSelect(label) }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = color, fontSize = if (checked) 17.sp else 16.sp, maxLines = 1, fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomStart).offset { IntOffset(x, 0) }.width(with(LocalDensity.current) { width.toDp() })
                .height(3.dp).background(c.primary, RoundedCornerShape(50)))
        }
    }
}

@Composable
internal fun PluginHomePager(
    active: ExtCatalogTab, onChange: (ExtCatalogTab) -> Unit,
    state: LazyListState?, busy: Boolean, refresh: () -> Unit,
    header: @Composable () -> Unit, content: @Composable ColumnScope.(ExtCatalogTab) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = pluginHomeTabs.indexOf(active).coerceAtLeast(0)) { pluginHomeTabs.size }
    var visibleTabs by remember { mutableStateOf(pluginHomeTabs) }
    val latestChange by rememberUpdatedState(onChange)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { latestChange(pluginHomeTabs[it]) }
    }
    LaunchedEffect(active) {
        val page = pluginHomeTabs.indexOf(active)
        if (page >= 0 && pager.settledPage != page && !pager.isScrollInProgress) {
            pager.slideToTab(page) { visibleTabs = it }
        }
    }
    val max = with(LocalDensity.current) { 64.dp.toPx() }
    var hidden by remember(active) { mutableFloatStateOf(0f) }
    var pull by remember(active) { mutableFloatStateOf(0f) }
    val latestBusy by rememberUpdatedState(busy)
    val refreshNow by rememberUpdatedState(refresh)
    val connection = remember(active, max) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    hidden = (hidden - available.y).coerceIn(0f, max)
                    if (available.y < 0) pull = 0f
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0 && hidden <= 0 && !latestBusy) {
                    pull = (pull + available.y).coerceAtMost(max * 1.5f)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (pull >= max && !latestBusy) refreshNow()
                pull = 0f
                hidden = if (hidden > max / 2) max else 0f
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    val showTop by remember(state) { derivedStateOf { (state?.firstVisibleItemIndex ?: 0) >= 3 } }
    val accent = rememberExtAccentPalette()
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { (max - hidden).toDp() }).clip(RoundedCornerShape(0.dp))) {
                Box(Modifier.requiredHeight(64.dp).graphicsLayer { translationY = -hidden / 2f }) { header() }
            }
            PluginTabs(pluginHomeTabs.map { it.label }, pluginHomeTabs[pager.targetPage].label) { label ->
                val page = pluginHomeTabs.indexOfFirst { it.label == label }
                scope.launch {
                    if (page == pager.currentPage && !pager.isScrollInProgress) {
                        hidden = 0f
                        state?.animateScrollToItem(0)
                    } else pager.slideToTab(page) { visibleTabs = it }
                }
            }
            if (pull > 0f) Text(if (pull >= max) "松开刷新" else "下拉刷新", fontSize = 12.sp, color = accent.pink,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp))
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                val tab = visibleTabs[page]
                CompositionLocalProvider(LocalCatalogPageActive provides (tab == active && !pager.isScrollInProgress)) {
                    Column(Modifier.fillMaxSize().graphicsLayer {
                        val distance = abs(pager.currentPage - page + pager.currentPageOffsetFraction)
                        alpha = 1f - .22f * distance.coerceAtMost(1f)
                    }) {
                        content(tab)
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(visible = showTop, modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(18.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(accent.pink).clickable {
                scope.launch {
                    hidden = 0f
                    if ((state?.firstVisibleItemIndex ?: 0) > 10) state?.scrollToItem(6)
                    state?.animateScrollToItem(0)
                }
            }, contentAlignment = Alignment.Center) {
                Icon(MiuixSymbols.expandLess, "回到顶部", tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
internal fun PluginPageFooter(key: String, page: Int, hasNext: Boolean, busy: Boolean, error: String, auto: Boolean = true, load: () -> Unit) {
    val active = LocalCatalogPageActive.current
    LaunchedEffect(key, page, hasNext, busy, error, active, auto) {
        if (auto && active && hasNext && !busy && error.isEmpty()) {
            kotlinx.coroutines.delay(120)
            load()
        }
    }
    if (!auto && hasNext) {
        val colors = MiuixTheme.colorScheme
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.clip(CircleShape).background(colors.primary.copy(alpha = .11f))
                .clickable(enabled = !busy, onClick = load).heightIn(min = 46.dp).padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) top.yukonga.miuix.kmp.basic.CircularProgressIndicator(size = 15.dp, strokeWidth = 2.dp)
                Text(when {
                    busy -> "正在查找…"
                    error.isNotBlank() -> error
                    else -> "继续查找"
                }, fontWeight = FontWeight.Medium, color = colors.primary, fontSize = 14.sp)
                if (!busy) Icon(if (error.isEmpty()) MiuixSymbols.chevronDown else MiuixSymbols.chevronForward,
                    null, tint = colors.primary, modifier = Modifier.size(17.dp))
            }
        }
        return
    }
    Box(Modifier.fillMaxWidth().clickable(enabled = !busy && hasNext, onClick = load).padding(vertical = 16.dp),
        contentAlignment = Alignment.Center) {
        val hint = when {
            error.isNotEmpty() -> error
            busy -> "正在加载…"
            !hasNext -> "已加载全部"
            else -> "加载下一页"
        }
        Text(hint, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
    }
}
