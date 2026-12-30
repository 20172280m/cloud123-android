package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogActorGroup
import com.cloud123.app.data.ExtCatalogActorsPage
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogSectionLink
import com.cloud123.app.data.ExtCatalogTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExtCatalogSessionCacheTest {
    @Before
    fun setUp() {
        ExtCatalogSessionCache.clear()
        ResourceLibrarySessionState.clear()
    }

    @After
    fun tearDown() {
        ExtCatalogSessionCache.clear()
        ResourceLibrarySessionState.clear()
    }

    @Test
    fun `snapshot and pages survive remount for matching sourceKey`() {
        val key = ExtCatalogSessionCache.buildSourceKey("https://site.test", "plugin-a", "{\"id\":\"a\"}")
        val item = ExtCatalogItem(id = "v1", code = "DEMO-001", title = "Demo 1", detailUrl = "https://site.test/v/v1")
        val contentKey = "$key|true|DISCOVER|DEFAULT|DAY||||||false|false|censored||1"

        ExtCatalogSessionCache.save(
            ExtCatalogSessionSnapshot(
                sourceKey = key,
                activeTab = ExtCatalogTab.RECOMMEND,
                browseMode = ExtBrowseMode.TAB,
                latestFilter = "有码",
                latestPluginSection = "censored",
                items = listOf(item),
                itemsContextKey = contentKey,
                latestItems = listOf(item),
                sectionLinks = listOf(ExtCatalogSectionLink("有码", "plugin://section/censored")),
                handledReloadSignal = 2,
            ),
        )
        ExtCatalogSessionCache.putPage(
            sourceKey = key,
            contentKey = contentKey,
            page = ExtCatalogCachedPage(items = listOf(item), hasNext = true, latestItems = listOf(item)),
        )
        ExtCatalogSessionCache.saveScroll(key, "recommend", 4, 180)

        val restored = ExtCatalogSessionCache.restore(key)
        assertNotNull(restored)
        assertEquals("有码", restored?.latestFilter)
        assertEquals("censored", restored?.latestPluginSection)
        assertEquals(contentKey, restored?.itemsContextKey)
        assertEquals(1, restored?.items?.size)
        assertEquals(2, restored?.handledReloadSignal)
        assertEquals(1, ExtCatalogSessionCache.getPage(key, contentKey)?.items?.size)
        assertEquals(4 to 180, ExtCatalogSessionCache.getScroll(key, "recommend"))
    }

    @Test
    fun `changing sourceKey invalidates previous snapshot pages and scroll`() {
        val keyA = ExtCatalogSessionCache.buildSourceKey("https://a.test", "p-a", "{\"v\":1}")
        val keyB = ExtCatalogSessionCache.buildSourceKey("https://b.test", "p-b", "{\"v\":2}")
        val item = ExtCatalogItem(id = "v1", title = "A", detailUrl = "https://a.test/v/1")

        ExtCatalogSessionCache.save(ExtCatalogSessionSnapshot(sourceKey = keyA, items = listOf(item)))
        ExtCatalogSessionCache.putPage(keyA, "ctx-a", ExtCatalogCachedPage(items = listOf(item), hasNext = false))
        ExtCatalogSessionCache.saveScroll(keyA, "recommend", 3, 90)

        assertNull(ExtCatalogSessionCache.restore(keyB))
        assertNull(ExtCatalogSessionCache.getPage(keyB, "ctx-a"))
        assertEquals(0 to 0, ExtCatalogSessionCache.getScroll(keyB, "recommend"))

        ExtCatalogSessionCache.save(ExtCatalogSessionSnapshot(sourceKey = keyB))
        assertNull(ExtCatalogSessionCache.getPage(keyA, "ctx-a"))
        assertEquals(0 to 0, ExtCatalogSessionCache.getScroll(keyA, "recommend"))
    }

    @Test
    fun `page cache ignores empty lists and evicts oldest entries past limit`() {
        val key = ExtCatalogSessionCache.buildSourceKey("https://site.test", "p", "{}")
        ExtCatalogSessionCache.putPage(key, "empty", ExtCatalogCachedPage(items = emptyList(), hasNext = false))
        assertNull(ExtCatalogSessionCache.getPage(key, "empty"))

        for (i in 1..20) {
            val item = ExtCatalogItem(id = "id-$i", title = "Item $i", detailUrl = "https://site.test/v/$i")
            ExtCatalogSessionCache.putPage(key, "ctx-$i", ExtCatalogCachedPage(items = listOf(item), hasNext = true))
        }
        assertNull(ExtCatalogSessionCache.getPage(key, "ctx-1"))
        assertNull(ExtCatalogSessionCache.getPage(key, "ctx-4"))
        assertNotNull(ExtCatalogSessionCache.getPage(key, "ctx-5"))
        assertNotNull(ExtCatalogSessionCache.getPage(key, "ctx-20"))
    }

    @Test
    fun `resource library session state preserves overlay stack and resets on clear`() {
        val item = ExtCatalogItem(id = "v1", code = "ABC-123", title = "Title", detailUrl = "https://site.test/v/1")
        ResourceLibrarySessionState.extOverlayStack = listOf(ExtOverlayEntry.Detail(item))
        ResourceLibrarySessionState.query = "ABC-123"
        ResourceLibrarySessionState.searchedOnce = true

        assertEquals(1, ResourceLibrarySessionState.extOverlayStack.size)
        assertEquals("ABC-123", ResourceLibrarySessionState.query)

        ResourceLibrarySessionState.clear()
        assertTrue(ResourceLibrarySessionState.extOverlayStack.isEmpty())
        assertEquals("", ResourceLibrarySessionState.query)
        assertEquals(false, ResourceLibrarySessionState.searchedOnce)
    }

    @Test
    fun `actors browse mode snapshot and actors page cache survive remount and clear`() {
        val key = ExtCatalogSessionCache.buildSourceKey("https://site.test", "p", "{}")
        val actor = ExtCatalogActor(name = "示例女优", avatarUrl = "https://img.test/a.jpg", profileUrl = "https://site.test/actors/a1")
        val actorsPage = ExtCatalogActorsPage(
            groups = listOf(ExtCatalogActorGroup("新晋女优", listOf(actor))),
            actors = listOf(actor),
            page = 1,
            hasNext = false,
            pageUrl = "https://site.test/actors",
        )
        ExtCatalogSessionCache.save(
            ExtCatalogSessionSnapshot(
                sourceKey = key,
                browseMode = ExtBrowseMode.ACTORS,
                actorsBrowseTab = ExtActorsBrowseTab.CENSORED,
                actorsBrowsePage = 3,
            ),
        )
        ExtCatalogSessionCache.putActorsPage(key, "$key|actors|censored|3", actorsPage)

        val restored = ExtCatalogSessionCache.restore(key)
        assertEquals(ExtBrowseMode.ACTORS, restored?.browseMode)
        assertEquals(ExtActorsBrowseTab.CENSORED, restored?.actorsBrowseTab)
        assertEquals(3, restored?.actorsBrowsePage)
        assertEquals("示例女优", ExtCatalogSessionCache.getActorsPage(key, "$key|actors|censored|3")?.actors?.single()?.name)

        ExtCatalogSessionCache.clear()
        assertNull(ExtCatalogSessionCache.getActorsPage(key, "$key|actors|censored|3"))
    }
}
