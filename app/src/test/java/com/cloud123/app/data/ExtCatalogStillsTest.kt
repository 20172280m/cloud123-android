package com.cloud123.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtCatalogStillsTest {
    private val root = "https://catalog.example.test"
    private val work = ExtCatalogItem(
        id = "1", title = "山川", coverUrl = "$root/list.jpg", detailUrl = "$root/v/1", referer = "$root/actors/a",
    )

    @Test
    fun actorCardWithOnlyAPosterFindsStillsOnDetailWithoutIncludingCoversOrThumbnails() {
        val page = ExtCatalogService.parseListHtml(
            """<div class="movie-list"><div class="item"><a href="/v/1" title="山川"><img src="/list.jpg"></a></div></div>""",
            work.referer, 1,
        )
        val item = page.items.single()
        assertTrue(item.sampleUrls.isEmpty())
        val html = """
            <meta property="og:image" content="$root/social.jpg">
            <img class="video-cover" src="$root/wide.jpg">
            <div class="preview-images">
              <a href="/wide.jpg"><img src="/thumb-cover.jpg"></a>
              <a href="/one.jpg"><img data-src="/thumb-one.jpg"></a>
              <a href="/two.webp?q=large"><img src="/thumb-two.jpg"></a>
              <a href="/one.jpg"><img src="/thumb-one.jpg"></a>
              <img data-src="/three.png">
            </div>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(html, item, item.detailUrl)
        assertEquals(listOf("$root/one.jpg", "$root/two.webp?q=large", "$root/three.png"), detail.item.sidePreviews)
        assertEquals(item.coverUrl, detail.item.coverUrl)
        assertEquals(item.coverUrl, detail.galleryUrls.first())
    }

    @Test
    fun coverVariantsAndAnEmptyGalleryAreNotStills() {
        val detail = ExtCatalogService.parseDetailHtml(
            """<meta property="og:image" content="$root/social.jpg"><img class="video-cover" src="/wide.jpg">""",
            work, work.detailUrl,
        )
        assertTrue(detail.item.sampleUrls.isEmpty())
        assertEquals(listOf(work.coverUrl), detail.item.sidePreviews)
        assertEquals(listOf("$root/one.jpg"), work.copy(sampleUrls = listOf(
            work.coverUrl, " ", " $root/one.jpg ", "$root/one.jpg", "javascript:void(0)",
        )).sidePreviews)
    }

    @Test
    fun actorSamplesSupportLazyImagesAndArrayAttributes() {
        val html = """
            <div class="movie-list"><div class="item" data-samples='["/one.jpg","/two.jpg"]'>
              <a href="/v/1" title="山川"><img data-src="/list.jpg"><img class="avatar" src="/face.jpg"></a>
              <img class="preview" data-original="/three.jpg">
            </div></div>
        """.trimIndent()
        val item = ExtCatalogService.parseListHtml(html, work.referer, 1).items.single()
        assertEquals(listOf("$root/one.jpg", "$root/two.jpg", "$root/three.jpg"), item.sidePreviews)
    }

    @Test
    fun detailOnlyStillsAreLoadedOnceAndNeverRecordedAsViews() = runBlocking {
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v/1") { request ->
            hits.incrementAndGet()
            val bytes = """<div class="preview-images"><a href="/one.jpg"><img src="/s.jpg"></a><img data-src="/two.webp"></div>""".toByteArray()
            request.sendResponseHeaders(200, bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val site = "http://127.0.0.1:" + server.address.port
            val item = work.copy(detailUrl = "$site/v/1", referer = "$site/actors/a")
            val client = OkHttpClient()
            val requests = List(3) { async { ExtCatalogService.fetchStills(item, client) } }
            val frames = requests.awaitAll()
            assertEquals(1, hits.get())
            assertTrue(frames.all { it == listOf("$site/one.jpg", "$site/two.webp") })
            assertEquals(frames.first(), ExtCatalogService.cachedStills(item))
            assertEquals(null, ExtCatalogService.cachedStills(item.copy(detailUrl = "$site/v/2")))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun bannerWaitsForDetailAndSkipsBrokenStillsBeforeFallingBack() {
        val first = "$root/one.jpg"
        val second = "$root/two.jpg"
        val failed = setOf(first, second)
        assertTrue(work.bannerUrls(null, emptySet()).isEmpty())
        assertEquals(listOf(work.coverUrl), work.bannerUrls(emptyList(), emptySet()))
        assertEquals(listOf(first, second), work.bannerUrls(listOf(first, second), emptySet()))
        assertEquals(listOf(second), work.bannerUrls(listOf(first, second), setOf(first)))
        assertEquals(listOf(work.coverUrl), work.bannerUrls(listOf(first, second), failed))
        assertEquals(listOf(work.coverUrl), work.copy(detailUrl = "").bannerUrls(null, emptySet()))
        val listed = work.copy(sampleUrls = listOf(first, second))
        assertEquals(listOf(first, second), listed.bannerUrls(null, emptySet()))
        assertTrue(listed.bannerUrls(null, failed).isEmpty())
        assertEquals(listOf(second), listed.bannerUrls(listOf(first, second), setOf(first)))
        assertTrue(work.copy(coverUrl = "").bannerUrls(emptyList(), emptySet()).isEmpty())
    }

    @Test
    fun tileImagesExtractsStillsAndSkipsTrailerAnchors() {
        val html = """
            <div class="tile-images">
              <a class="preview-video-container" href="#preview-video"><img src="/trailer-thumb.jpg"></a>
              <a class="tile-item" href="/samples/s1.jpg"><img src="/thumbs/t1.jpg"></a>
              <a class="tile-item" href="/samples/s2.jpg"><img src="/thumbs/t2.jpg"></a>
            </div>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(html, work, work.detailUrl)
        assertEquals(listOf("$root/samples/s1.jpg", "$root/samples/s2.jpg"), detail.item.stillUrls)
    }
}
