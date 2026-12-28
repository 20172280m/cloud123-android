package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtCatalogActorTest {
    private val base = "https://catalog.example.test"

    @Test
    fun `buildActorUrl prefers profileUrl and updates page parameter`() {
        val actor = ExtCatalogActor(
            name = "示例演员",
            profileUrl = "$base/actors/ab123?sort=new",
        )
        assertEquals(
            "$base/actors/ab123?sort=new",
            ExtCatalogService.buildActorUrl(actor, base, page = 1),
        )
        assertEquals(
            "$base/actors/ab123?sort=new&page=2",
            ExtCatalogService.buildActorUrl(actor, base, page = 2),
        )
        val paged = actor.copy(profileUrl = "$base/actors/ab123?page=1&sort=new")
        assertEquals(
            "$base/actors/ab123?sort=new&page=3",
            ExtCatalogService.buildActorUrl(paged, base, page = 3),
        )
    }

    @Test
    fun `buildActorUrl falls back to search when profileUrl missing`() {
        val actor = ExtCatalogActor(name = "Demo Actor", profileUrl = "")
        val url = ExtCatalogService.buildActorUrl(actor, base, page = 1)
        assertFalse(actor.hasProfileUrl)
        assertTrue(url.contains("/search?"))
        assertTrue(url.contains("Demo+Actor") || url.contains("Demo%20Actor"))
    }

    @Test
    fun `parseActorPageHtml extracts aliases count social link works and next url`() {
        val html = """
            <html>
              <body>
                <section class="actor-section">
                  <span class="avatar" style="background-image: url('/avatars/ab/ab123.jpg')"></span>
                  <h2 class="title is-4">
                    <span class="actor-section-name">示例演员, 别名A, 别名B</span>
                    <span class="section-meta">示例演员, 别名A, 别名B, 1008 部影片</span>
                  </h2>
                  <a href="https://twitter.com/intent/tweet?text=hi">Share</a>
                  <a href="https://twitter.com/example_actor">Twitter</a>
                </section>
                <div class="movie-list">
                  <div class="item">
                    <a href="/v/demo-101" title="DEMO-101 测试作品一">
                      <img src="/img/cover-101.jpg" />
                      <div class="video-title"><strong>DEMO-101</strong> 测试作品一</div>
                      <div class="score">7.1分，38人评价</div>
                      <div class="meta">2026-12-20</div>
                    </a>
                  </div>
                  <div class="item">
                    <a href="/v/demo-102" title="DEMO-102 测试作品二 中字">
                      <img src="/img/cover-102.jpg" />
                      <div class="video-title"><strong>DEMO-102</strong> 测试作品二 中字</div>
                      <div class="meta">2026-12-19</div>
                    </a>
                  </div>
                </div>
                <nav class="pagination">
                  <a class="pagination-next" href="/actors/ab123?page=2">下一頁</a>
                </nav>
              </body>
            </html>
        """.trimIndent()

        val initialActor = ExtCatalogActor(name = "示例演员", profileUrl = "$base/actors/ab123")
        val page = ExtCatalogService.parseActorPageHtml(html, initialActor, "$base/actors/ab123", page = 1)

        assertEquals("示例演员", page.actor.name)
        assertEquals("$base/avatars/ab/ab123.jpg", page.actor.avatarUrl)
        assertEquals(listOf("别名A", "别名B"), page.aliases)
        assertEquals(1008, page.movieCount)
        assertEquals("Twitter", page.socialLabel)
        assertEquals("https://twitter.com/example_actor", page.socialUrl)
        assertEquals(2, page.items.size)
        assertEquals("DEMO-101", page.items[0].code)
        assertTrue(page.items[1].hasSub)
        assertTrue(page.hasNext)
        assertEquals("$base/actors/ab123?page=2", page.nextPageUrl)
    }
}
