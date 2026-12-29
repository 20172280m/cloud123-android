package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogMagnet
import com.cloud123.app.data.ExtSourcePluginEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtCatalogDetailImageTest {
    private val sampleHtmlPlugin = ExtSourcePluginEngine.parse(
        """
        {
          "schemaVersion": 1,
          "id": "demo-html",
          "name": "Demo",
          "baseUrl": "https://site.example.test",
          "webBaseUrl": "https://site.example.test",
          "mode": "html",
          "image": {
            "mirrorPrefix": "https://mirror.example.test/prefix",
            "xorDecode": true,
            "pathReplacements": { "/thumbs/": "/small_covers/" }
          },
          "endpoints": {
            "latest": { "path": "/?page={page}" }
          }
        }
        """.trimIndent(),
    )

    @Test
    fun `resolveDetailImageReferer keeps initial list referer for preview images`() {
        val listUrl = "https://catalog.example/"
        val detailUrl = "https://catalog.example/v/demo-100"
        val cover = "https://cdn.example/cover.jpg"
        val sample = "https://cdn.example/sample-1.jpg"
        val detailOnly = "https://cdn.example/detail-shot-2.jpg"
        val previewUrls = setOf(cover, sample)

        assertEquals(
            listUrl,
            resolveDetailImageReferer(cover, listUrl, detailUrl, previewUrls),
        )
        assertEquals(
            listUrl,
            resolveDetailImageReferer(sample, listUrl, detailUrl, previewUrls),
        )
        assertEquals(
            detailUrl,
            resolveDetailImageReferer(detailOnly, listUrl, detailUrl, previewUrls),
        )
    }

    @Test
    fun `resolveDetailImageReferer falls back to detail referer when initial is blank`() {
        val detailUrl = "https://catalog.example/v/demo-100"
        val cover = "https://cdn.example/cover.jpg"

        assertEquals(
            detailUrl,
            resolveDetailImageReferer(cover, "", detailUrl, setOf(cover)),
        )
        assertEquals(
            "https://catalog.example/",
            resolveDetailImageReferer(cover, "https://catalog.example/", "", emptySet()),
        )
    }

    @Test
    fun `shouldApplyExtMirror recognizes small_covers and excludes third-party screenshot hosts`() {
        assertTrue(shouldApplyExtMirror("https://c0.static.test/small_covers/ab/ab12.jpg", sampleHtmlPlugin))
        assertTrue(shouldApplyExtMirror("https://c0.static.test/covers/ab/ab12.jpg", sampleHtmlPlugin))
        assertTrue(shouldApplyExtMirror("https://c0.static.test/thumbs/ab/ab12.jpg", sampleHtmlPlugin))
        assertTrue(shouldApplyExtMirror("https://c0.static.test/samples/ab/ab12_l_0.jpg", sampleHtmlPlugin))
        assertTrue(shouldApplyExtMirror("https://c0.static.test/avatars/ab/actor.jpg", sampleHtmlPlugin))
        assertFalse(shouldApplyExtMirror("https://whatslink.info/img/shot-01.jpg", sampleHtmlPlugin))
    }

    @Test
    fun `resolveDetailImageUrls rewrites related small_covers to mirror and sets thumbs origin fallback`() {
        val resolved = resolveDetailImageUrls(
            url = "https://c0.static.test/small_covers/ab/act1.jpg",
            applyMirror = true,
            plugin = sampleHtmlPlugin,
        )
        assertEquals("https://mirror.example.test/prefix/small_covers/ab/act1.jpg", resolved.effectiveUrl)
        assertEquals("https://c0.static.test/thumbs/ab/act1.jpg", resolved.fallbackUrl)
    }

    @Test
    fun `resolveDetailImageUrls keeps third-party preview urls untouched`() {
        val direct = resolveDetailImageUrls(
            url = "https://whatslink.info/img/shot-01.jpg",
            applyMirror = false,
            plugin = sampleHtmlPlugin,
            mirrorPrefixOverride = "https://mirror.example.test/prefix",
        )
        assertEquals("https://whatslink.info/img/shot-01.jpg", direct.effectiveUrl)
        assertNull(direct.fallbackUrl)
    }

    @Test
    fun `resolveDetailImageUrls provides thumbs fallback for small_covers when mirror is blank`() {
        val noMirror = resolveDetailImageUrls(
            url = "https://c0.static.test/small_covers/ab/rel1.jpg",
            applyMirror = true,
            plugin = null,
            mirrorPrefixOverride = "",
        )
        assertEquals("https://c0.static.test/small_covers/ab/rel1.jpg", noMirror.effectiveUrl)
        assertEquals("https://c0.static.test/thumbs/ab/rel1.jpg", noMirror.fallbackUrl)
    }

    @Test
    fun `cleanMagnetRowTitle strips redundant suffix without truncating filename`() {
        val longName = "avfan07.com@DEMO-870-UC-4K-60fps-Complete-Edition.torrent"
        assertEquals(
            "avfan07.com@DEMO-870-UC-4K-60fps-Complete-Edition",
            cleanMagnetRowTitle(longName, "8.92GB"),
        )
        assertEquals(
            "DEMO-870-C.mp4",
            cleanMagnetRowTitle("DEMO-870-C.mp4 - 6.97GB, 1 file", "6.97GB"),
        )
    }

    @Test
    fun `resolveMagnetExtraBadges deduplicates built-in flags and keeps extra tags`() {
        val magnet = ExtCatalogMagnet(
            title = "DEMO-870-UC.4K.mp4",
            magnet = "magnet:?xt=urn:btih:1111111111111111111111111111111111111111",
            tags = listOf("高清", "HD", "字幕", "LTX", "4K", "无码", "下载"),
            isHd = true,
            hasSub = true,
            isLtx = true,
        )
        assertEquals(listOf("4K", "无码"), resolveMagnetExtraBadges(magnet))
    }

    @Test
    fun `filterAndSortExtMagnets supports LTX filter alongside HD and Sub`() {
        val m1 = ExtCatalogMagnet(
            title = "DEMO-1-LTX",
            magnet = "magnet:?xt=urn:btih:1111111111111111111111111111111111111111",
            sizeText = "8.1GB",
            dateText = "2026-09-02",
            isHd = true,
            hasSub = true,
            isLtx = true,
        )
        val m2 = ExtCatalogMagnet(
            title = "DEMO-1-SUB",
            magnet = "magnet:?xt=urn:btih:2222222222222222222222222222222222222222",
            sizeText = "5.0GB",
            dateText = "2026-09-03",
            isHd = true,
            hasSub = true,
            isLtx = false,
        )
        val onlyLtx = filterAndSortExtMagnets(
            magnets = listOf(m1, m2),
            filterHd = false,
            filterSub = false,
            sort = ExtMagnetSort.DEFAULT,
            filterLtx = true,
        )
        assertEquals(listOf(m1), onlyLtx)
    }
}
