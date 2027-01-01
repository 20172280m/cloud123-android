package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogActorsPage
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogPeriod
import com.cloud123.app.data.ExtCatalogSectionLink
import com.cloud123.app.data.ExtCatalogSort
import com.cloud123.app.data.ExtCatalogTab
import com.cloud123.app.data.ExtSearchScope

internal enum class ExtBrowseMode {
    TAB,
    ALL,
    ACTORS,
    CATEGORY,
    MAGNET,
    FAVORITES,
    SEARCH,
}

internal enum class ExtActorsBrowseTab(
    val id: String,
    val label: String,
    val sectionValue: String,
) {
    RECOMMEND("recommend", "推荐", ""),
    CENSORED("censored", "有码", "censored"),
    UNCENSORED("uncensored", "无码", "uncensored"),
    WESTERN("western", "欧美", "western"),
}

internal enum class ExtFollowFilter(val label: String) {
    ALL("全部"),
    SUB("含字幕"),
    LATEST("最新"),
}

internal enum class ExtListSort(val label: String) {
    NEWEST("发布日期"),
    MAGNET("磁链更新"),
    RATING("评分优先"),
}

internal data class ExtCatalogCachedPage(
    val items: List<ExtCatalogItem>,
    val hasNext: Boolean,
    val loadedThrough: Int = 1,
    val cursor: CatalogCursor? = null,
    val latestItems: List<ExtCatalogItem> = emptyList(),
    val filterLinks: Map<String, String> = emptyMap(),
    val sectionLinks: List<ExtCatalogSectionLink> = emptyList(),
    val sortLinks: Map<String, String> = emptyMap(),
)

internal data class ExtCatalogSessionSnapshot(
    val sourceKey: String,
    val activeTab: ExtCatalogTab = ExtCatalogTab.RECOMMEND,
    val browseMode: ExtBrowseMode = ExtBrowseMode.TAB,
    val searchOpen: Boolean = false,
    val sort: ExtCatalogSort = ExtCatalogSort.DEFAULT,
    val period: ExtCatalogPeriod = ExtCatalogPeriod.DAY,
    val latestFilter: String = "全部",
    val latestPluginSection: String = "",
    val followFilter: ExtFollowFilter = ExtFollowFilter.ALL,
    val browseCategory: String = "全部",
    val rankingSection: String = "",
    val rankingCategory: String = "censored",
    val isActorRanking: Boolean = false,
    val filters: CatalogFilters = CatalogFilters(),
    val listSort: ExtListSort = ExtListSort.NEWEST,
    val topFilter: String = "",
    val displayStyle: PluginDisplay = PluginDisplay.MIXED,
    val queryInput: String = "",
    val submittedQuery: String = "",
    val searchScope: ExtSearchScope = ExtSearchScope.MOVIES,
    val page: Int = 1,
    val hasNext: Boolean = false,
    val loadedThrough: Int = 1,
    val cursor: CatalogCursor? = null,
    val items: List<ExtCatalogItem> = emptyList(),
    val itemsContextKey: String = "",
    val latestItems: List<ExtCatalogItem> = emptyList(),
    val filterLinks: Map<String, String> = emptyMap(),
    val sectionLinks: List<ExtCatalogSectionLink> = emptyList(),
    val sortLinks: Map<String, String> = emptyMap(),
    val latestRemoteResult: Pair<String, List<ExtCatalogItem>>? = null,
    val actorRankingItems: List<ExtCatalogActor> = emptyList(),
    val actorRankingKey: String = "",
    val actorSearchResults: List<ExtCatalogActor> = emptyList(),
    val actorSearchKey: String = "",
    val actorsBrowseTab: ExtActorsBrowseTab = ExtActorsBrowseTab.RECOMMEND,
    val actorsBrowsePage: Int = 1,
    val handledReloadSignal: Int = 0,
)

/**
 * 扩展片库进程内会话缓存：
 * - 在其他页面切换网盘（触发 AccountDataGate 重建 MainScreen）或切换资源库子板块再返回时，
 *   保留当前 Tab、筛选、已加载数据、页级 LRU 缓存与滚动位置，避免主页强制重新加载；
 * - 切换/修改插件或主动点击刷新/完成网页验证时按 sourceKey 或强制刷新标记失效重载。
 */
internal object ExtCatalogSessionCache {
    private const val MAX_CACHED_PAGES = 16

    private var activeSourceKey: String = ""
    private var snapshot: ExtCatalogSessionSnapshot? = null
    private val pages = LinkedHashMap<String, ExtCatalogCachedPage>(MAX_CACHED_PAGES, 0.75f, true)
    private val actorsPages = LinkedHashMap<String, ExtCatalogActorsPage>(MAX_CACHED_PAGES, 0.75f, true)
    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()

    fun buildSourceKey(effectiveBaseUrl: String, pluginId: String, pluginRawJson: String): String =
        "${effectiveBaseUrl.trim()}|${pluginId.trim()}|${pluginRawJson.hashCode()}"

    @Synchronized
    fun restore(sourceKey: String): ExtCatalogSessionSnapshot? {
        if (sourceKey.isBlank()) return null
        return snapshot?.takeIf { it.sourceKey == sourceKey }
    }

    @Synchronized
    fun save(next: ExtCatalogSessionSnapshot) {
        if (next.sourceKey.isBlank()) return
        if (activeSourceKey.isNotEmpty() && activeSourceKey != next.sourceKey) {
            pages.clear()
            actorsPages.clear()
            scrollPositions.clear()
        }
        activeSourceKey = next.sourceKey
        snapshot = next
    }

    @Synchronized
    fun getPage(sourceKey: String, contentKey: String): ExtCatalogCachedPage? {
        if (sourceKey.isBlank() || sourceKey != activeSourceKey || contentKey.isBlank()) return null
        return pages[contentKey]
    }

    // null 表示该页尚未加载。已返回的空列表（含请求失败）不能再被旧缓存覆盖。
    fun itemsForDisplay(
        sourceKey: String, pageKey: String, loadedKey: String, loadedItems: List<ExtCatalogItem>,
    ): List<ExtCatalogItem>? = if (pageKey == loadedKey) loadedItems else getPage(sourceKey, pageKey)?.items

    @Synchronized
    fun putPage(sourceKey: String, contentKey: String, page: ExtCatalogCachedPage) {
        if (sourceKey.isBlank() || contentKey.isBlank() || page.items.isEmpty()) return
        if (activeSourceKey.isNotEmpty() && activeSourceKey != sourceKey) {
            pages.clear()
            actorsPages.clear()
            scrollPositions.clear()
        }
        activeSourceKey = sourceKey
        pages[contentKey] = page
        while (pages.size > MAX_CACHED_PAGES) {
            val oldest = pages.keys.firstOrNull() ?: break
            pages.remove(oldest)
        }
    }

    @Synchronized
    fun getScroll(sourceKey: String, listKey: String): Pair<Int, Int> {
        if (sourceKey.isBlank() || sourceKey != activeSourceKey) return 0 to 0
        return scrollPositions[listKey] ?: (0 to 0)
    }

    @Synchronized
    fun saveScroll(sourceKey: String, listKey: String, index: Int, offset: Int) {
        if (sourceKey.isBlank() || sourceKey != activeSourceKey) return
        scrollPositions[listKey] = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    @Synchronized
    fun getActorsPage(sourceKey: String, contentKey: String): ExtCatalogActorsPage? {
        if (sourceKey.isBlank() || sourceKey != activeSourceKey || contentKey.isBlank()) return null
        return actorsPages[contentKey]
    }

    @Synchronized
    fun putActorsPage(sourceKey: String, contentKey: String, page: ExtCatalogActorsPage) {
        if (sourceKey.isBlank() || contentKey.isBlank()) return
        if (page.actors.isEmpty() && page.groups.isEmpty()) return
        if (activeSourceKey.isNotEmpty() && activeSourceKey != sourceKey) {
            pages.clear()
            actorsPages.clear()
            scrollPositions.clear()
        }
        activeSourceKey = sourceKey
        actorsPages[contentKey] = page
        while (actorsPages.size > MAX_CACHED_PAGES) {
            val oldest = actorsPages.keys.firstOrNull() ?: break
            actorsPages.remove(oldest)
        }
    }

    @Synchronized
    fun clear() {
        activeSourceKey = ""
        snapshot = null
        pages.clear()
        actorsPages.clear()
        scrollPositions.clear()
    }
}
