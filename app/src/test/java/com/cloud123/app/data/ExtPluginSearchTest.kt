package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class ExtPluginSearchTest {
    @Test fun scopesKeepOrderAndDoNotIncludeStreaming() {
        assertEquals(listOf("磁力", "影片", "女优", "片商", "导演", "系列", "番号", "清单", "可下载", "含字幕"),
            catalogScopes(true).map { it.label })
        assertFalse(catalogScopes(false).any { it.isDirectory })
    }
    @Test fun preservesPluginQueryAndReplacesBothSortAndKind() {
        val raw = "/search?q={query}&page={page}&f=all&sb=0"
        assertEquals("/search?q={query}&page={page}&f=director&sb=1",
            catalogSearchPath(raw, ExtSearchScope.DIRECTOR, ExtCatalogSort.NEWEST))
        assertEquals("/search?q={query}&page={page}&f=cnsub&sb=0",
            catalogSearchPath(raw, ExtSearchScope.SUBTITLED, ExtCatalogSort.DEFAULT))
        assertEquals("/lookup?q={query}", catalogSearchPath("/lookup?q={query}", ExtSearchScope.MOVIES, ExtCatalogSort.DEFAULT))
    }
    @Test fun onlyRealRowsOnSameOriginAreReturned() {
        val html = """<header><a href="/makers/nav">Index</a></header>
            <main><a href="/makers/A"><strong>Studio A</strong></a>
            <a href="/makers/A?f=download">Duplicate</a><a href="/series/B">Other kind</a>
            <a href="https://external.example/makers/C">Wrong site</a></main><a rel="next" href="?page=2">Next</a>"""
        val page = extractCatalogDirectories(html, "https://catalog.example/search", ExtSearchScope.MAKER, 1)
        assertTrue(page.hasNext)
        assertEquals(ExtCatalogCollection("片商", "Studio A", "https://catalog.example/makers/A"), page.collections.single())
    }
}
