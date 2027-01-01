package com.cloud123.app.ui.resource

import com.cloud123.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CatalogSearchTest {
    private fun card(id: String, vararg tags: String) = ExtCatalogItem(id, title = id,
        detailUrl = "https://example.test/v/$id", tags = tags.toList())
    private fun page(n: Int, vararg items: ExtCatalogItem, more: Boolean = false) =
        ExtCatalogPage(items.toList(), n, more, "https://example.test/list?page=$n")

    @Test fun badgeOnlyCardsMatchOneOrTwoDetailTagsAndReuseTheLookup() = runBlocking {
        val source = page(1, card("a", "字幕"), card("b", "高清"), card("c"))
        var calls = 0
        val cache = CatalogFilterCache()
        suspend fun search(vararg wanted: String) = searchCatalog(CatalogFilters(topics = wanted.toSet()),
            cache = cache, list = { source }, detail = { item ->
                calls++
                val labels = when (item.id) { "a" -> "溫泉,旅行"; "b" -> "旅行"; else -> "科幻" }
                ExtCatalogService.parseDetailHtml("""<div class="panel-block"><strong>類別:</strong><span class="value">$labels</span></div>""",
                    item, item.detailUrl, forPlugin = true)
            })
        assertEquals(listOf("a","b"), search("旅行").page.items.map { it.id })
        assertEquals(listOf("a"), search("温泉", "旅行").page.items.map { it.id })
        assertEquals(3, calls)
        assertEquals(listOf("字幕"), source.items.first().tags)
    }

    @Test fun followsOnlySectionScopedTagLinksWithAllConstraintsAndPaginates() = runBlocking {
        val entry = "https://example.test/tags/censored"
        val html = """<nav><a href="https://wrong.test/tags/censored">分类</a><a href="/tags/uncensored">无码</a><a href="/tags/censored">有码</a></nav>"""
        val seen = mutableListOf<String>()
        suspend fun search(cursor: CatalogCursor? = null) = searchCatalog(
            CatalogFilters(topics = setOf("温泉", "旅行")), cursor = cursor,
            section = "censored", cache = CatalogFilterCache(), list = {
                ExtCatalogService.parseListHtml(html, "https://example.test/censored", 1, true)
            }, tagPage = { url, num ->
                seen += "$url#$num"
                when (url) {
                    entry -> ExtCatalogService.parseListHtml("""<a href="?c1=12">溫泉</a>""", url, num, true)
                    "$entry?c1=12" -> ExtCatalogService.parseListHtml("""<a href="?c2=33">旅行</a><a href="?c1=12&amp;c2=33">旅行</a>""", url, num, true)
                    "$entry?c1=12&c2=33" -> page(num, card("ok$num", "字幕"), more = num == 1).copy(pageUrl = url)
                    else -> error("unexpected $url")
                }
            }, detail = { error("already narrowed by source") })
        val first = search()
        assertEquals("ok1", first.page.items.single().id)
        assertEquals("ok2", search(first.cursor).page.items.single().id)
        assertEquals(listOf("$entry#1", "$entry?c1=12#1", "$entry?c1=12&c2=33#1", "$entry?c1=12&c2=33#2"), seen)
    }

    @Test fun skipsEmptyPagesWithoutLosingTheLastPageOrLooping() = runBlocking {
        val requests = mutableListOf<Int>()
        suspend fun search(cursor: CatalogCursor? = null) = searchCatalog(CatalogFilters(topics = setOf("旅行")),
            cursor = cursor, cache = CatalogFilterCache(), list = { n ->
                requests.add(n)
                page(n, card("$n", if (n == 4) "旅行" else "科幻"), more = n < 4)
            }, detail = { error("cards contain genres") })
        val first = search()
        assertTrue(first.page.items.isEmpty() && first.page.hasNext)
        assertEquals(listOf(1,2,3), requests)
        val second = search(first.cursor)
        assertEquals("4", second.page.items.single().id)
        assertFalse(second.page.hasNext)
        val repeated = searchCatalog(CatalogFilters(topics = setOf("旅行")), cache = CatalogFilterCache(),
            list = { page(it, card("same", "科幻"), more = true) })
        assertFalse(repeated.page.hasNext)
    }

    @Test fun resumesInsideAPageAndDoesNotTreatMissingMetadataAsAMatch() = runBlocking {
        val source = page(1, *(1..13).map { card("$it", "字幕") }.toTypedArray())
        val cache = CatalogFilterCache()
        var requests = 0
        suspend fun search(cursor: CatalogCursor? = null) = searchCatalog(CatalogFilters(topics = setOf("自然")),
            cache = cache, cursor = cursor, list = { requests++; source }, detail = {
                ExtCatalogDetail(item = it, tags = if (it.id == "13") listOf("自然") else emptyList())
            })
        val part = search()
        assertTrue(part.page.hasNext && part.page.items.isEmpty())
        assertTrue(part.cursor.unknown > 0)
        val rest = search(part.cursor)
        assertEquals("13", rest.page.items.single().id)
        assertFalse(rest.page.hasNext)
        assertEquals(1, requests)
    }

    @Test fun unknownCardBadgesNeverReplaceGenreData() = runBlocking {
        val html = """<div class="movie-list"><div class="item"><a href="/v/item"><img src="/a.jpg"><div class="video-title">Example</div><div class="tags"><span>本周更新</span></div></a></div></div>"""
        val source = ExtCatalogService.parseListHtml(html, "https://example.test/", 1, true)
        val result = searchCatalog(CatalogFilters(topics = setOf("自然")), cache = CatalogFilterCache(),
            list = { source }, detail = { ExtCatalogDetail(it, tags = listOf("自然")) })
        assertEquals("Example", result.page.items.single().title)
    }

    @Test fun noSecondFilteringOfNativeTopicAndInfoFromOtherSectionsIsIgnored() = runBlocking {
        val base = "https://example.test"
        val landing = page(1, card("unrelated")).copy(topicLinks = listOf(
            ExtCatalogSectionLink("旅行", "$base/tags/western?c2=1"),
            ExtCatalogSectionLink("旅行", "$base/tags?c2=1")))
        val result = searchCatalog(CatalogFilters(topics = setOf("旅行", "自然")), section = "censored",
            cache = CatalogFilterCache(), list = { landing }, tagPage = { url, n ->
                assertEquals("$base/tags?c2=1", url)
                page(n, card("yes", "字幕"), card("no", "字幕")).copy(pageUrl = url)
            }, detail = { ExtCatalogDetail(it, tags = listOf(if (it.id == "yes") "自然" else "山林")) })
        assertEquals("yes", result.page.items.single().id)
    }

    @Test fun htmlTopicRouteUsesTheActualAnchorAcrossHttpPages() = runBlocking {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val base = "http://127.0.0.1:" + server.address.port
        val seen = mutableListOf<String>()
        server.createContext("/") { call ->
            val path = call.requestURI.toString()
            seen += path
            val text = when (path) {
                "/list?page=1" -> """<a href="/tags">标签</a>"""
                "/tags" -> """<a href="/tags?c2=42">運動</a>"""
                else -> {
                    val id = if (path.endsWith("page=2")) "two" else "one"
                    """<div class="movie-list"><div class="item"><a href="/v/$id"><img src="/a.jpg"><div class="video-title">$id</div></a></div></div>""" +
                        if (id == "one") """<a rel="next" href="/tags?c2=42&amp;page=2">Next</a>""" else ""
                }
            }
            val bytes = text.toByteArray()
            call.sendResponseHeaders(200, bytes.size.toLong())
            call.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = okhttp3.OkHttpClient()
            val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Sample","baseUrl":"$base","mode":"html","endpoints":{"latest":{"path":"/list?page={page}"}}}""")
            suspend fun find(cursor: CatalogCursor? = null) = searchCatalog(CatalogFilters(topics = setOf("运动")),
                cursor, "censored", CatalogFilterCache(), list = {
                    ExtSourcePluginEngine.fetchList(plugin, ExtCatalogTab.DISCOVER, ExtCatalogSort.NEWEST,
                        ExtCatalogPeriod.DAY, "", it, client = client)
                }, tagPage = { url, n -> ExtSourcePluginEngine.fetchTopicPage(plugin, url, n, client) })
            val first = find()
            assertTrue(first.page.hasNext)
            assertEquals("one", first.page.items.single().title)
            assertEquals("two", find(first.cursor).page.items.single().title)
            assertEquals(listOf("/list?page=1", "/tags", "/tags?c2=42", "/tags?c2=42&page=2"), seen.filter { it != "/" })
        } finally { server.stop(0) }
    }

    @Test(expected = ExtLoginRequiredException::class)
    fun loginIsNeverReportedAsNoMatches() = runBlocking {
        searchCatalog(CatalogFilters(topics = setOf("自然")), cache = CatalogFilterCache(),
            list = { page(1, card("a")) }, detail = { throw ExtLoginRequiredException("https://example.test/login") })
        Unit
    }
}
