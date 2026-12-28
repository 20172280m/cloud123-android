package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtCatalogCollectionTest {
    private val base = "https://catalog.example.test"

    @Test
    fun `parseDetailHtml extracts metaLinks and tagLinks`() {
        val html = """
            <html>
              <body>
                <h2 class="title"><strong>PRED-916</strong> 示例标题</h2>
                <div class="panel-block"><strong>片商:</strong><span class="value"><a href="/makers/demo-maker">プレミアム</a></span></div>
                <div class="panel-block"><strong>系列:</strong><span class="value"><a href="/series/demo-series">示例系列</a></span></div>
                <div class="panel-block"><strong>類別:</strong><span class="value"><a href="/tags/t1">剧情</a>, <a href="/tags/t2">单人</a></span></div>
              </body>
            </html>
        """.trimIndent()
        val item = ExtCatalogItem(id = "1", title = "PRED-916", detailUrl = "$base/v/pred-916")
        val detail = ExtCatalogService.parseDetailHtml(html, item, "$base/v/pred-916")

        assertEquals("$base/makers/demo-maker", detail.metaLinks["片商|プレミアム"])
        assertEquals("$base/series/demo-series", detail.metaLinks["系列|示例系列"])
        assertEquals("$base/tags/t1", detail.tagLinks["剧情"])
        assertEquals("$base/tags/t2", detail.tagLinks["单人"])
    }

    @Test
    fun `buildCollectionUrl prefers entity url and falls back to search`() {
        val col = ExtCatalogCollection(kindLabel = "制作商", name = "プレミアム", url = "$base/makers/demo-maker")
        assertEquals("$base/makers/demo-maker", ExtCatalogService.buildCollectionUrl(col, base, page = 1))
        assertEquals("$base/makers/demo-maker?page=2", ExtCatalogService.buildCollectionUrl(col, base, page = 2))

        val noUrl = ExtCatalogCollection(kindLabel = "类别", name = "Drama", url = "")
        assertFalse(noUrl.hasUrl)
        val fallback = ExtCatalogService.buildCollectionUrl(noUrl, base, page = 1)
        assertTrue(fallback.contains("/search?"))
        assertTrue(fallback.contains("Drama"))
    }
}
