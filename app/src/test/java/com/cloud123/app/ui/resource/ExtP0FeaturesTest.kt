package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogMagnet
import com.cloud123.app.data.ExtCatalogService
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtP0FeaturesTest {

    @Test
    fun filtersAndSortsMagnetsByQualitySizeAndDate() {
        val list = listOf(
            ExtCatalogMagnet(
                title = "A 720p",
                magnet = "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                sizeText = "1.5 GB",
                dateText = "2026-12-01",
                isHd = false,
                hasSub = true,
            ),
            ExtCatalogMagnet(
                title = "B 4K",
                magnet = "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                sizeText = "8.2 GB",
                dateText = "2026-12-10",
                isHd = true,
                hasSub = false,
            ),
            ExtCatalogMagnet(
                title = "C 1080p Sub",
                magnet = "magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc",
                sizeText = "4.1 GB",
                dateText = "2026-12-20",
                isHd = true,
                hasSub = true,
            ),
        )

        val hdBySize = filterAndSortExtMagnets(list, filterHd = true, filterSub = false, sort = ExtMagnetSort.SIZE)
        assertEquals(listOf("B 4K", "C 1080p Sub"), hdBySize.map { it.title })

        val subByDate = filterAndSortExtMagnets(list, filterHd = false, filterSub = true, sort = ExtMagnetSort.DATE)
        assertEquals(listOf("C 1080p Sub", "A 720p"), subByDate.map { it.title })

        val allDefault = filterAndSortExtMagnets(list, filterHd = false, filterSub = false, sort = ExtMagnetSort.DEFAULT)
        assertEquals(listOf("A 720p", "B 4K", "C 1080p Sub"), allDefault.map { it.title })
    }

    @Test
    fun extractsActorsFromSearchHtmlAndDeduplicatesProfileUrl() {
        val html = """
            <html><body>
              <div class="actors">
                <div class="box">
                  <a href="/actors/ab12">
                    <img src="/avatars/ab12.jpg" />
                    <strong>示例演员甲</strong>
                  </a>
                </div>
                <div class="box">
                  <a href="/actors/ab12"><strong>重复项</strong></a>
                </div>
                <div class="box">
                  <a href="/actors/cd34">
                    <img src="https://img.example.test/cd34.png" />
                    <span class="name">示例演员乙</span>
                  </a>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val actors = ExtCatalogService.extractSearchActorsFromHtml(html, "https://site.example.test/search?q=demo")
        assertEquals(2, actors.size)
        assertEquals("示例演员甲", actors[0].name)
        assertEquals("https://site.example.test/actors/ab12", actors[0].profileUrl)
        assertEquals("https://site.example.test/avatars/ab12.jpg", actors[0].avatarUrl)
        assertEquals("示例演员乙", actors[1].name)
    }

    @Test
    fun detectsPhotoExportMimeAndExtension() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webp = "RIFF\u0010\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1)
        assertEquals("image/png" to "png", ExtPhotoExportHelper.mimeAndExtension(png))
        assertEquals("image/jpeg" to "jpg", ExtPhotoExportHelper.mimeAndExtension(jpg))
        assertEquals("image/webp" to "webp", ExtPhotoExportHelper.mimeAndExtension(webp))
        assertEquals("image/jpeg" to "jpg", ExtPhotoExportHelper.mimeAndExtension(null))
    }
}
