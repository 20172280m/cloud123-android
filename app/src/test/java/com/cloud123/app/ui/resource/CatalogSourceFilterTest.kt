package com.cloud123.app.ui.resource

import com.cloud123.app.data.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class CatalogSourceFilterTest {
    private val root = "https://example.test"
    private val html = """
        <section id="tags"><div class="tag-category"><strong>主題</strong><a href="/tags?c10=1">全部</a>
        <span class="tag_labels"><div class="tag">溫泉<button onclick="window.location.href='/tags?c10=1&amp;c1=26'"></button></div>
        <a class="tag" href="/tags?c1=12&amp;c10=1">運動</a>
        <a class="tag" href="https://elsewhere.test/tags?c1=401">无效</a></span></div>
        <div class="tag-category"><strong>服裝</strong><span class="tag_labels"><a class="tag" href="/tags?c3=42&amp;c10=1">眼鏡</a></span></div></section>
    """
    @Test fun htmlReadsButtonsCombinesSameGroupAndDropsNavigationDefaults() {
        val dir = parseWebDirectory(html, "$root/tags?c10=1")
        assertEquals(listOf("温泉", "运动"), dir.groups["主题"])
        val filters = CatalogFilters(year = 2026, month = 4, topics = setOf("温泉", "运动", "眼镜"))
        val query = dir.request(filters)
        assertEquals("/tags?c1=12,26&c3=42&c11=2026", query.path)
        assertEquals(CatalogFilters(month = 4), query.local)
        assertEquals("/tags?c1=26&c10=2", dir.request(CatalogFilters(ExtListFilter.SUB, topics = setOf("温泉"))).path)
    }
    @Test fun apiUsesIdsAndKeepsEmptySegments() {
        val dir = parseApiDirectory("""{"data":{"tags":[{"category_id":"subject","category":"主題","tags":[{"id":"35","name":"溫泉"},{"id":12,"name":"运动"}]},{"category_id":"duration","category":"时长","tags":[{"id":"L","name":"120分钟以上"}]},{"category_id":"month","category":"月份","tags":[{"id":"03","name":"3月"}]}]}}""", "0")
        assertEquals("0:t::35:::", dir.request(CatalogFilters(topics=setOf("温泉"))).filterBy)
        val q = dir.request(CatalogFilters(ExtListFilter.DOWNLOAD, 2024, setOf("温泉","运动"), 3, CatalogDuration.LONG))
        assertEquals("0:t:m:12,35:2024:L:03", q.filterBy)
        assertTrue(q.local.isEmpty)
        assertEquals(listOf("主题"), dir.groups.keys.toList())
    }
    @Test(expected = IllegalArgumentException::class)
    fun unknownIdsCannotSilentlyReturnTheOrdinaryFeed() {
        parseWebDirectory(html, "$root/tags?c10=1").request(CatalogFilters(topics=setOf("旅行")))
    }
    @Test fun requestsUseDirectoryIdsAndNeverFallBackToLatest() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val seen = java.util.concurrent.CopyOnWriteArrayList<String>()
        val apiTags = """{"data":{"tags":[{"category_id":"subject","category":"主題","tags":[{"id":"35","name":"溫泉"}]}]}}"""
        server.createContext("/") { exchange ->
            val request = URLDecoder.decode(exchange.requestURI.toString(), "UTF-8")
            seen += request
            val page = if ("page=2" in request) 2 else 1
            val response = when {
                request == "/" -> """<a href="/tags?c10=1">有碼</a>"""
                request == "/tags?c10=1" -> html
                request.startsWith("/tags?c1=26&page=") -> """<div class="movie-list"><div class="item"><a href="/v/ref-$page"><img src="/1.jpg" alt="EX-10$page 山林"/><div class="video-title">EX-10$page 山林</div></a></div></div><a rel="next" href="?page=2">下一页</a>"""
                request == "/api/v2/tags?type=0" -> apiTags
                request.startsWith("/api/v1/movies/tags?filter_by=0:t::35:::") -> """{"success":1,"data":{"movies":[{"id":"row$page","number":"EX-10$page","title":"山林"}]}}"""
                else -> "{}"
            }.toByteArray()
            exchange.responseHeaders.add("Content-Type", if (request.startsWith("/api/")) "application/json" else "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val http = OkHttpClient()
            val base = "http://127.0.0.1:" + server.address.port
            for (web in listOf(true, false)) {
                val id = if (web) "javdb-html" else "javdb-api"
                val mode = if (web) "html" else "json"
                val section = if (web) "censored" else "0"
                val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"id":"$id","name":"测试","baseUrl":"$base","mode":"$mode","endpoints":{"latest":{"path":"/latest?type={section}&page={page}","pageSize":24,"defaults":{"sort":"release","section":"$section","filter":"1"},"sortMap":{"new":"release"}}}}""")
                val directory = checkNotNull(plugin.filterSource("")).directory(plugin, http)
                val request = directory.request(CatalogFilters(topics = setOf("温泉")))
                for (page in 1..2) {
                    val result = request.fetch(plugin, page, "new", http)
                    assertEquals(if (web) "/tags?c1=26&page=$page" else
                        "/api/v1/movies/tags?filter_by=0:t::35:::&sort_by=release&order_by=desc&page=$page&limit=24", seen.last())
                    assertEquals("EX-10$page", result.items.single().code)
                    assertTrue(result.sectionLinks.isEmpty())
                }
            }
            assertFalse(seen.any { it.startsWith("/latest") || it.startsWith("/v/") })
        } finally { server.stop(0) }
    }

    @Test fun unavailableDirectoriesDoNotBecomeEmptySearchResults() {
        assertThrows(IllegalArgumentException::class.java) { parseApiDirectory("""{"data":{"tags":[]}}""", "0") }
        assertThrows(IllegalArgumentException::class.java) { parseWebDirectory("<html></html>", "$root/tags?c10=1") }
    }

    @Test fun perSectionRoutesAndUnrelatedPlugins() {
        assertEquals("/tags", webTagPath("censored"))
        assertEquals("/tags/anime", webTagPath("anime"))
        assertEquals("/tags/fc2", webTagPath("fc2"))
        assertNull(webTagPath("../bad"))
        val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Example","baseUrl":"$root","mode":"html","endpoints":{"latest":{"path":"/list?page={page}"}}}""")
        assertNull(plugin.filterSource("censored"))
    }
}
