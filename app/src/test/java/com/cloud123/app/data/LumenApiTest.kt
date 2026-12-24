package com.cloud123.app.data

import com.cloud123.app.core.LumenCredentialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LumenApiTest {
    @Test
    fun resolvesPosterBackdropAndFallbackUrls() {
        assertEquals(
            "https://img.wg4k.com/img/w342/abc123.webp",
            LumenUrls.cardPoster("p:abc123.jpg"),
        )
        assertEquals(
            "https://img.wg4k.com/img/w500/abc123.jpg",
            LumenUrls.detailPoster("p:abc123.jpg"),
        )
        assertEquals(
            "https://img.wg4k.com/img/w1280/bg999.jpg",
            LumenUrls.backdrop("b:bg999.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc123.jpg",
            LumenUrls.fallback("p:abc123.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/bg999.jpg",
            LumenUrls.fallback("b:bg999.jpg"),
        )
        assertEquals(
            "https://lumen.wg4k.com",
            LumenCredentialStore.normalizeBaseUrl("lumen.wg4k.com/"),
        )
    }

    @Test
    fun parsesCookiesVersionCatalogDetailAndTransfer() {
        val cookie = LumenApi.parseSetCookies(
            listOf("__Host-pw_auth=token_xyz; Path=/; HttpOnly; Secure; SameSite=Lax"),
        )
        assertEquals("__Host-pw_auth=token_xyz", cookie)
        assertEquals("abc123", LumenApi.parseVersion("""{"v":"abc123"}"""))

        val catalogRaw = """
            [
              {
                "id":"tmdb-movie-1",
                "titleZh":"天堂之日",
                "titleEn":"Days of Heaven",
                "py":"ttzr",
                "year":1978,
                "mediaType":"movie",
                "cat":"movie",
                "genres":["剧情","爱情"],
                "addedAt":"2026-12-18",
                "addedAtTs":1700000200,
                "posterUrl":"p:a.jpg",
                "backdropUrl":"b:b.jpg",
                "ratings":{"douban":{"score":7.8},"imdb":{"score":7.7}},
                "share":{"fileCount":1,"totalBytes":59643596493,"totalSize":"55.55 GiB","quality":"2160p BluRay Remux"}
              },
              {
                "id":"tmdb-tv-2",
                "titleZh":"测试番剧",
                "py":"csfj",
                "year":2025,
                "mediaType":"tv",
                "cat":"anime",
                "episodes":12,
                "addedAt":"2026-12-19",
                "addedAtTs":1700000500,
                "ratings":{"douban":{"score":8.5}},
                "share":{"fileCount":12,"totalSize":"20 GiB","quality":"1080p"}
              }
            ]
        """.trimIndent()
        val items = LumenApi.parseCatalogJson(catalogRaw)
        assertEquals(2, items.size)
        assertEquals("天堂之日", items[0].displayTitle)
        assertEquals("豆瓣 7.8", items[0].ratings.primaryLabel)
        assertEquals("2160p BluRay Remux", items[0].share.quality)

        // 拼音搜索与分类过滤
        val byPinyin = LumenApi.filterAndSort(items, LumenCategory.ALL, "ttzr", LumenSort.NEWEST)
        assertEquals(1, byPinyin.size)
        assertEquals("tmdb-movie-1", byPinyin.first().id)

        val animeOnly = LumenApi.filterAndSort(items, LumenCategory.ANIME, "", LumenSort.RATING)
        assertEquals(1, animeOnly.size)
        assertEquals("tmdb-tv-2", animeOnly.first().id)

        val byRating = LumenApi.filterAndSort(items, LumenCategory.ALL, "", LumenSort.RATING)
        assertEquals("tmdb-tv-2", byRating.first().id)

        val detail = LumenApi.parseDetailJson(
            """{"overview":"简介","originCountryLabel":"美国","mediaInfo":{"fileName":"a.mkv","note":"代表文件实测","rows":[["容器","MKV"],["总码率","84.58 Mbps"]]}}""",
        )
        assertEquals("简介", detail.overview)
        assertEquals(2, detail.mediaInfo?.rows?.size)
        assertEquals("容器" to "MKV", detail.mediaInfo?.rows?.first())

        val transfer = LumenApi.parseTransferJson("""{"url":"https://www.123865.com/s/demo?pwd=ABCD","reused":false}""")
        assertEquals("https://www.123865.com/s/demo?pwd=ABCD", transfer.url)
        assertFalse(transfer.reused)

        val reused = LumenApi.parseTransferJson("""{"url":"https://www.123865.com/s/demo?pwd=ABCD","reused":true}""")
        assertTrue(reused.reused)
    }

    @Test(expected = IllegalStateException::class)
    fun parseTransferThrowsOnErrorPayload() {
        LumenApi.parseTransferJson("""{"error":"分享已失效"}""")
    }

    @Test
    fun resolvesDefaultTargetFolderLabel() {
        assertEquals("全部文件", resolveLumenTargetLabel("0", ""))
        assertEquals("全部文件", resolveLumenTargetLabel("0", "  "))
        assertEquals("光影阁", resolveLumenTargetLabel("12345", " 光影阁 "))
        assertEquals("目录 999", resolveLumenTargetLabel("999", ""))
    }
}
