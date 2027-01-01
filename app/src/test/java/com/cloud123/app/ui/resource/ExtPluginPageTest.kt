package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogTab
import org.junit.Assert.*
import org.junit.Test

class ExtPluginPageTest {
    private val a = ExtCatalogItem(id = "01", title = "A", code = "FC2-001", category = "uncensored",
        hasMagnet = true, tags = listOf("剧情", "剧情"), isHd = true, hasSub = true)
    private val b = ExtCatalogItem(id = "02", title = "B", code = "test-02", category = "censored")

    @Test fun onlySameOriginAccountPagesAreUsed() {
        val base = "https://catalog.example.test:443"
        assertEquals("https://catalog.example.test/login", pluginAccountUrl(base, "//auth.other.test/x", "login"))
        assertEquals("https://catalog.example.test/login", pluginAccountUrl(base, "http://catalog.example.test/login", "login"))
        assertEquals("https://catalog.example.test/login", pluginAccountUrl(base, "https://catalog.example.test:8463/wrong", "login"))
        assertEquals("https://catalog.example.test/sign-in", pluginAccountUrl(base, "/sign-in", "login"))
        assertEquals("", pluginOrigin("javascript:alert(1)"))
        assertEquals("", pluginOrigin("https://someone@catalog.example.test"))
    }

    @Test fun homeTabsMatchAvdbAndPreserveCollectionNavigation() {
        assertEquals(listOf(ExtCatalogTab.RECOMMEND, ExtCatalogTab.RANKING, ExtCatalogTab.FOLLOWING, ExtCatalogTab.HISTORY), pluginHomeTabs)
        assertEquals(listOf("推荐", "排行榜", "关注", "足迹"), pluginHomeTabs.map { it.label })
        assertEquals(listOf("有码", "无码", "欧美", "动漫", "FC2", "其它"),
            listOf("其它", "FC2", "无码", "动漫", "欧美", "有码").sortedBy(::sectionOrder))
        assertEquals(listOf("推荐", "有码", "无码", "欧美"), ExtActorsBrowseTab.entries.map { it.label })
        assertEquals(listOf("看过", "想看", "影片", "演员", "系列", "片商", "导演", "番号", "清单"), shelfNames)
        assertEquals(PluginDisplay.MIXED, PluginDisplay.MIXED.next().next().next())
    }

    @Test fun distantTabTapsOnlySlideBetweenTheRequestedPair() {
        for (from in pluginHomeTabs.indices) for (to in pluginHomeTabs.indices) {
            val route = homeTabRoute(from, to)
            assertEquals(pluginHomeTabs[from], route.tabs[route.start])
            assertEquals(pluginHomeTabs[to], route.tabs[to])
            assertEquals((to - from).compareTo(0), to - route.start)
            assertEquals(pluginHomeTabs.toSet(), route.tabs.toSet())
            if (kotlin.math.abs(to - from) <= 1) assertSame(pluginHomeTabs, route.tabs)
        }
    }

    @Test fun pageAppendRetainsExistingOrderAndDropsDuplicates() {
        assertEquals(listOf(a, b), mergeFilms(listOf(a), listOf(a.copy(title = "later"), b, b)))
        val cached = ExtCatalogCachedPage(items = listOf(a, b), hasNext = true, loadedThrough = 3)
        assertEquals(3, cached.copy().loadedThrough)
    }

    @Test fun tagsMatchAllAndStopAtFive() {
        val tags = (1..8).fold(emptySet<String>()) { set, n -> togglePluginTag(set, n.toString()) }
        assertEquals(5, tags.size)
        assertFalse("6" in tags)
        assertEquals(4, togglePluginTag(tags, "1").size)
        assertTrue(a.matchesPluginTags(setOf("字幕", "有资源", "剧情")))
        assertFalse(a.matchesPluginTags(setOf("剧情", "4K")))
    }

    @Test fun independentCategoriesDoNotMatchBySubstring() {
        assertTrue(matchesCatalogSection(a, "无码"))
        assertTrue(matchesCatalogSection(a, "FC2"))
        assertFalse(matchesCatalogSection(a, "有码"))
        assertTrue(matchesCatalogSection(b, "有码"))
        assertTrue(matchesCatalogSection(b, "全部"))
    }

    @Test fun backupUsesOneFilePerPluginAndPreservesDirectory() {
        assertEquals("https://dav.example/path/yunhe-catalog.json", backupLocation("https://dav.example/path/", "catalog").toString())
        assertEquals("https://dav.example/path/yunhe-catalog.json", backupLocation("https://dav.example/path", "catalog").toString())
        assertTrue(runCatching { backupLocation("http://dav.example", "catalog") }.isFailure)
        assertTrue(runCatching { backupLocation("https://user@dav.example/", "catalog") }.isFailure)
    }

    @Test fun backupPreviewRejectsAnotherSourceBeforeMerge() {
        val content = """{"format":"yunhe-library-1","plugin":"source","favorites":[],"history":[{}],"shelves":{}}"""
        assertTrue(backupSummary(content, "source").contains("1 条足迹"))
        assertTrue(runCatching { backupSummary(content, "other") }.isFailure)
    }

    @Test fun scrollIsRestoredOnlyWhileTheSameVisitIsOnTheStack() {
        val first = ExtOverlayEntry.Detail(a)
        first.scroll = 7 to 130
        val stack = listOf(first, ExtOverlayEntry.Detail(b))
        assertEquals(0 to 0, stack.last().scroll)
        assertEquals(7 to 130, stack.dropLast(1).last().scroll)
        val reopened = ExtOverlayEntry.Detail(a)
        assertNotEquals(first.key, reopened.key)
        assertEquals(0 to 0, reopened.scroll)
        first.scroll = 9 to 18 // 退出动画稍后才执行 onDispose
        assertEquals(0 to 0, reopened.scroll)
    }
}
