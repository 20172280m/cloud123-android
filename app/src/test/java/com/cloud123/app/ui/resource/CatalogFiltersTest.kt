package com.cloud123.app.ui.resource

import com.cloud123.app.data.*
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

class CatalogFiltersTest {
    private val item = ExtCatalogItem(id = "a", title = "晴天", date = "2026-12-31", hasSub = true,
        tags = listOf("旅行", "自然"), hasMagnet = true)

    @Test fun topicLabelsMatchSourceVariantsWithoutDoingSubstringSearch() {
        val filters = CatalogFilters(topics = setOf("温泉", "运动"))
        assertTrue(filters.matches(item.copy(tags = listOf(" 溫泉 ", "運動"))))
        assertFalse(filters.matches(item.copy(tags = listOf("溫泉", "運動短褲"))))
        assertTrue(CatalogFilters(topics = setOf("VR")).matches(item.copy(tags = listOf("ｖｒ"))))
    }

    @Test fun allGroupsMustMatchAndResetRemovesEveryCondition() {
        val filters = CatalogFilters(ExtListFilter.DOWNLOAD, 2026, setOf("自然", "旅行"))
        assertTrue(filters.matches(item))
        assertTrue(filters.matches(item.copy(date = "12/31/2026")))
        assertFalse(filters.matches(item.copy(date = "2025-12-31")))
        assertFalse(filters.matches(item.copy(tags = listOf("自然"))))
        assertFalse(filters.matches(item.copy(hasMagnet = false)))
        assertFalse(filters.matches(item.copy(date = "")))
        assertTrue(CatalogFilters().matches(item.copy(date = "", tags = emptyList())))
        assertEquals((2027 downTo 2001).toList(), catalogFilterYears(2027))
    }

    @Test fun monthRequiresAnActualReleaseMonthAndDoesNotMatchDays() {
        val selection = CatalogFilters(year = 2026, month = 12)
        assertTrue(selection.matches(item))
        assertTrue(selection.matches(item.copy(date = "12/31/2026")))
        assertFalse(selection.matches(item.copy(date = "2026-01-12")))
        assertFalse(selection.matches(item.copy(date = "2026")))
        assertEquals(12, selection.plan(ExtPluginEndpoint("/?y={year}")).local.month)
        assertEquals("12", selection.plan(ExtPluginEndpoint("/?m={month}")).month)
        assertEquals(CatalogFilters(), selection.plan(ExtPluginEndpoint("/?y={year}&m={month}")).local)
    }

    @Test fun groupChoicesSurviveFiltersAndKeepUnmappedTags() {
        val endpoint = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Demo","baseUrl":"https://example.test","mode":"json","endpoints":{"latest":{"path":"/list?tags={tags}","tagGroups":{"风格":{"纪实":"31","旅行":"32"}},"tagMap":{"自然":"11"}}}}""").endpoints.latest!!
        val groups = catalogTagGroups(endpoint, listOf(item), setOf("山林"))
        assertEquals(listOf("纪实","旅行"), groups["风格"])
        assertTrue(groups.getValue("主题").containsAll(listOf("自然", "山林")))
        assertFalse("旅行" in groups.getValue("主题"))
        val plan = CatalogFilters(topics = setOf("旅行", "自然")).plan(endpoint)
        assertEquals("32,11", plan.tags)
        assertTrue(plan.local.isEmpty)
    }

    @Test fun durationBoundariesAreDisjointAndUnknownNeverMatchesARange() {
        val ranges = CatalogDuration.entries.drop(1)
        for ((minutes, expected) in listOf(44 to 0, 45 to 1, 89 to 1, 90 to 2, 119 to 2, 120 to 3)) {
            assertEquals(listOf(ranges[expected]), ranges.filter { CatalogFilters(duration = it).matches(item.copy(durationMinutes = minutes)) })
        }
        assertFalse(ranges.any { CatalogFilters(duration = it).matches(item) })
        assertEquals(93, catalogDurationMinutes("01:33:15"))
        assertEquals(93, catalogDurationMinutes("1小时33分"))
        assertEquals(93, catalogDurationMinutes("93 min"))
        assertEquals(93, catalogDurationMinutes("93:12"))
        assertNull(catalogDurationMinutes("2026-01-02"))
        assertNull(catalogDurationMinutes("未知"))
        val selected = CatalogFilters(duration = CatalogDuration.LONG)
        val endpoint = ExtPluginEndpoint("/list?d={duration}", durationMap = mapOf("120分钟以上" to "long"))
        assertEquals("long", selected.plan(endpoint).duration)
        assertTrue(selected.plan(endpoint).local.isEmpty)
        assertEquals(selected, selected.plan(endpoint.copy(durationMap = emptyMap())).local)
    }

    @Test fun allScreenshotGroupsHaveDistinctOptionsAndAcceptCrossGroupMatches() {
        val groups = catalogTagGroups(null, emptyList(), emptySet())
        assertEquals(listOf("主题", "角色", "服装", "体型", "行为", "玩法", "类别"), groups.keys.toList())
        assertTrue(groups.all { it.value.size >= 20 && it.value.size == it.value.distinct().size })
        val selected = CatalogFilters(topics = setOf("旅行", "科幻", "眼镜"), duration = CatalogDuration.LONG)
        val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Demo","baseUrl":"https://example.test","mode":"json","endpoints":{"latest":{"path":"/list","itemsPath":"data"}}}""")
        val page = ExtSourcePluginEngine.parseListJson(plugin, plugin.endpoints.latest!!,
            """{"data":[{"title":"demo","id":"1","duration":"02:01:00","genres":["旅行",{"name":"科幻"},"眼镜"]}]}""", plugin.baseUrl, 1)
        assertTrue(selected.matches(page.items.single()))
        assertFalse(selected.matches(page.items.single().copy(durationMinutes = null)))
        val html = """<div class="movie-list"><div class="item" data-duration="123"><a href="/v/x"><img src="/a.jpg"><div class="video-title">Demo</div><div class="tags"><span>旅行</span><span>科幻</span><span>眼镜</span></div></a></div></div>"""
        assertTrue(selected.matches(ExtCatalogService.parseListHtml(html, plugin.baseUrl, 1, forPlugin = true).items.single()))
    }

    @Test fun playableIsDistinctFromMagnetAndSubtitleAndCoverIsNotPreview() {
        val cover = item.copy(coverUrl = "https://example.test/a.jpg")
        assertEquals(9, ExtListFilter.entries.size)
        assertFalse(CatalogFilters(ExtListFilter.PLAYABLE).matches(cover))
        assertFalse(CatalogFilters(ExtListFilter.SUB_PLAYABLE).matches(cover))
        assertFalse(CatalogFilters(ExtListFilter.PICTURES).matches(cover))
        assertTrue(CatalogFilters(ExtListFilter.SUB_PLAYABLE).matches(item.copy(playable = true)))
        assertTrue(CatalogFilters(ExtListFilter.PICTURES).matches(item.copy(sampleUrls = listOf("still"))))
        assertTrue(CatalogFilters(ExtListFilter.TRAILER).matches(item.copy(hasTrailer = true)))
        assertTrue(CatalogFilters(ExtListFilter.SOLO).matches(item.copy(solo = true)))
        assertTrue(CatalogFilters(ExtListFilter.LTX).matches(item.copy(isLtx = true, playable = true)))
    }

    @Test fun unsupportedDimensionsStayLocalEvenWithAPartialMapping() {
        val selected = CatalogFilters(ExtListFilter.SOLO, 2026, setOf("自然", "旅行"))
        val plan = selected.plan(ExtPluginEndpoint("/list?f={filter}&year={year}&tags={tags}",
            filterMap = mapOf("可下载" to "dl"), tagMap = mapOf("自然" to "7")))
        assertEquals("", plan.filterKey)
        assertEquals("2026", plan.year)
        assertEquals("", plan.tags)
        assertEquals(selected.copy(year = null), plan.local)
        assertEquals(selected, selected.plan(null).local)
        assertEquals(selected, selected.plan(ExtPluginEndpoint("/list?page={page}")).local)
    }

    @Test fun jsonAndHtmlReadExplicitFlagsRatherThanInferringFromCover() {
        val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Demo","baseUrl":"https://example.test","mode":"json","endpoints":{"latest":{"path":"/list","itemsPath":"data"}}}""")
        val page = ExtSourcePluginEngine.parseListJson(plugin, plugin.endpoints.latest!!,
            """{"data":[{"title":"demo","id":"1","has_magnet":0,"has_cnsub":true,"can_play":true,"is_single":true,"has_preview_images":true,"preview_video_url":"/a.mp4","tags":[{"name":"旅行"},"自然"]}]}""",
            plugin.baseUrl, 1)
        val hit = page.items.single()
        assertTrue(hit.playable && hit.solo && hit.hasTrailer && hit.hasPictures)
        assertFalse(CatalogFilters(ExtListFilter.DOWNLOAD).matches(hit))
        assertTrue(CatalogFilters(topics = setOf("旅行", "自然")).matches(hit))
        val card = ExtCatalogService.parseListHtml("""<div class="movie-list"><div class="item" data-single="true" data-preview-video="/clip.mp4"><a href="/v/test" class="box"><div class="cover"><img src="/pic.jpg"><span class="tag-can-play">可播放</span></div><div class="video-title"><strong>DEMO-123</strong> Demo</div><div class="meta">2026-01-01</div><div class="tags"><span>旅行</span></div></a></div></div>""", plugin.baseUrl, 1, forPlugin = true).items.first()
        assertTrue(card.playable && card.solo && card.hasTrailer)
    }

    @Test fun localTagsSupportSourceLabelsAndGroupsBeyondTheFirstPageBadges() {
        val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Demo","baseUrl":"https://example.test","mode":"json","endpoints":{"latest":{"path":"/list","itemsPath":"data"}}}""")
        val page = ExtSourcePluginEngine.parseListJson(plugin, plugin.endpoints.latest!!,
            """{"data":[{"title":"A","tags":"科幻, 旅行,自然","genres":[{"name":"纪录片"}]},{"title":"B","tags":["a","b","c","d","e","f","g","h","旅行","自然","科幻"],"genres":["纪录片"]}]}""",
            plugin.baseUrl, 1)
        val filters = CatalogFilters(topics = setOf("科幻", "旅行", "自然", "纪录片"))
        assertEquals(2, page.items.count(filters::matches))
        assertEquals(305, catalogTagDefaults.values.flatten().distinct().size)
        val selected = filters.copy(year = 2026, month = 2, duration = CatalogDuration.MEDIUM)
        assertEquals("2026年2月 · 45-90分钟 · 4个标签", selected.shortSummary)
        assertTrue(selected.summary.contains("纪录片"))
        assertEquals(selected, ExtCatalogSessionSnapshot("example", filters = selected).filters)
    }

    @Test fun supportedFiltersFollowEveryPageAndNeverChangeTheSourceUrl() = runBlocking {
        val seen = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/list") { call ->
            seen += call.requestURI.rawQuery
            val bytes = """{"data":[{"id":"ok","title":"Demo"}]}""".toByteArray()
            call.sendResponseHeaders(200, bytes.size.toLong())
            call.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val plugin = ExtSourcePluginEngine.parse("""{"schemaVersion":1,"name":"Demo","baseUrl":"http://127.0.0.1:${server.address.port}","mode":"json","endpoints":{"latest":{"path":"/list?f={filter}&y={year}&tags={tags}&page={page}","itemsPath":"data","tagMap":{"自然":"7","旅行":"8"},"filterMap":{"可下载":"dl"}}}}""")
            val plan = CatalogFilters(ExtListFilter.DOWNLOAD, 2026, setOf("自然","旅行")).plan(plugin.endpoints.latest)
            assertEquals(CatalogFilters(), plan.local)
            val client = OkHttpClient()
            for (page in 1..2) ExtSourcePluginEngine.fetchList(plugin, ExtCatalogTab.DISCOVER,
                ExtCatalogSort.DEFAULT, ExtCatalogPeriod.DAY, "", page, filterKey = plan.filterKey,
                filterYear = plan.year, filterTags = plan.tags, client = client)
            assertEquals(listOf("f=dl&y=2026&tags=7,8&page=1", "f=dl&y=2026&tags=7,8&page=2"),
                seen.map { URLDecoder.decode(it, "UTF-8") })
        } finally { server.stop(0) }
    }
}
