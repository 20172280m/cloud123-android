package com.cloud123.app.data

import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class ResourceSearchServiceTest {

    @Test
    fun builtInSourcesMatchExpectedCleanListAndExcludeAdultSites() {
        val ids = ResourceSourcePrefs.DEFAULT_BUILT_INS.map { it.id }.toSet()
        assertEquals(setOf("btsow", "dmhy", "bangumi_moe", "nyaa", "cilimao", "zhongzisou"), ids)
        assertFalse(ids.any { it in setOf("u3c3", "u9a9", "sukebei") })
    }

    @Test
    fun parsesDmhyRssAndNyaaRssAndBangumiMoeJson() {
        val dmhy = ResourceSource("dmhy", "动漫花园", "https://share.dmhy.org", ResourceSiteParser.DMHY_RSS)
        val dmhyXml = """
            <rss version="2.0"><channel>
              <item>
                <title>[字幕组] 示例番剧 01 [1080p]</title>
                <link>https://share.dmhy.org/topics/view/123.html</link>
                <pubDate>Sun, 20 Dec 2026 10:00:00 +0800</pubDate>
                <enclosure url="magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567" type="application/x-bittorrent" />
                <description>Size: 450.2 MB</description>
              </item>
            </channel></rss>
        """.trimIndent()
        val dmhyItems = ResourceSearchService.parseDmhyRss(dmhyXml, dmhy)
        assertEquals(1, dmhyItems.size)
        assertTrue(dmhyItems[0].magnet.startsWith("magnet:?xt=urn:btih:0123456789ABCDEF"))
        assertEquals("450.2 MB", dmhyItems[0].sizeText)

        val nyaa = ResourceSource("nyaa", "Nyaa", "https://nyaa.si", ResourceSiteParser.NYAA_RSS)
        val nyaaXml = """
            <rss version="2.0" xmlns:nyaa="https://nyaa.si/xmlns/nyaa"><channel>
              <item>
                <title>Example Show - 01</title>
                <link>https://nyaa.si/download/999.torrent</link>
                <guid>https://nyaa.si/view/999</guid>
                <pubDate>Sun, 20 Dec 2026 09:00:00 -0000</pubDate>
                <nyaa:infoHash>aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa</nyaa:infoHash>
                <nyaa:size>1.4 GiB</nyaa:size>
                <nyaa:seeders>128</nyaa:seeders>
                <nyaa:leechers>12</nyaa:leechers>
              </item>
            </channel></rss>
        """.trimIndent()
        val nyaaItems = ResourceSearchService.parseNyaaRss(nyaaXml, nyaa)
        assertEquals(1, nyaaItems.size)
        assertTrue(nyaaItems[0].magnet.contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertEquals("1.4 GiB", nyaaItems[0].sizeText)
        assertEquals(128, nyaaItems[0].seeders)

        val bgm = ResourceSource("bangumi_moe", "萌番组", "https://bangumi.moe", ResourceSiteParser.BANGUMI_MOE_API)
        val bgmJson = """
            {
              "page_count": 3,
              "torrents": [
                {
                  "_id": "t99",
                  "title": "[Bangumi] Demo Movie 2160p",
                  "magnet": "magnet:?xt=urn:btih:BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB",
                  "size": "2147483648",
                  "publish_time": "2026-12-20T08:00:00Z",
                  "seeders": 55,
                  "leechers": 5
                }
              ]
            }
        """.trimIndent()
        val bgmRes = ResourceSearchService.parseBangumiMoeJson(bgmJson, bgm, 1, "https://bangumi.moe/api/v2/torrent/search")
        assertTrue(bgmRes.hasNext)
        assertEquals(1, bgmRes.items.size)
        assertEquals(55, bgmRes.items[0].seeders)
        assertTrue(bgmRes.items[0].sizeText.contains("GB"))
    }

    @Test
    fun parsesBtSowHtmlAndGenericHtmlAndDetectsAntiBotChallenges() {
        val btsow = ResourceSource("btsow", "BtSow", "https://btsow.lol", ResourceSiteParser.BTSOW_HTML)
        val btsowHtml = """
            <div class="data-list">
              <div class="row">
                <a href="https://btsow.lol/magnet/detail/hash/0123456789abcdef0123456789abcdef01234567" title="Demo.Film.2026.1080p">
                  <div class="file">Demo.Film.2026.1080p</div>
                  <div class="size">3.2 GB</div>
                  <div class="date">2026-12-19</div>
                </a>
              </div>
            </div>
        """.trimIndent()
        val items = ResourceSearchService.parseBtSowHtml(btsowHtml, btsow, "https://btsow.lol/search/demo/page/1")
        assertEquals(1, items.size)
        assertTrue(items[0].magnet.contains("0123456789ABCDEF0123456789ABCDEF01234567"))
        assertEquals("3.2 GB", items[0].sizeText)
        assertEquals("2026-12-19", items[0].dateText)

        val generic = ResourceSource("cilimao", "磁力猫", "https://clmclm.com", ResourceSiteParser.CILIMAO_HTML)
        val genericHtml = """
            <ul>
              <li>
                <a href="https://clmclm.com/detail/1">Sample.Doc.2026.mkv</a>
                <span>1.85 GB</span> <span>2026-12-18</span>
                <a href="magnet:?xt=urn:btih:CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC">Magnet</a>
              </li>
            </ul>
        """.trimIndent()
        val gItems = ResourceSearchService.parseGenericHtml(genericHtml, generic, "https://clmclm.com/search?word=sample")
        assertEquals(1, gItems.size)
        assertEquals("Sample.Doc.2026.mkv", gItems[0].title)
        assertEquals("1.85 GB", gItems[0].sizeText)
        assertTrue(gItems[0].magnet.startsWith("magnet:?xt=urn:btih:CCCC"))

        assertTrue(ResourceSearchService.isAntiBotResponse(403, "<html><title>Just a moment...</title><script src='https://challenges.cloudflare.com/turnstile'></script></html>"))
        assertFalse(ResourceSearchService.isAntiBotResponse(200, "<html><body>Normal results</body></html>"))
    }

    @Test
    fun endToEndSearchAndDetailMagnetExtractionViaMockServer() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/topics/rss/rss.xml") { ex ->
                val xml = """
                    <rss version="2.0"><channel>
                      <item>
                        <title>Mock Anime Episode</title>
                        <link>http://127.0.0.1:$port/detail/1</link>
                        <pubDate>Sun, 20 Dec 2026 10:00:00 +0800</pubDate>
                      </item>
                    </channel></rss>
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, xml.size.toLong())
                ex.responseBody.use { it.write(xml) }
            }
            server.createContext("/detail/1") { ex ->
                val html = """<html><body><a href="magnet:?xt=urn:btih:DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD">Get Magnet</a></body></html>"""
                    .toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.start()

            val src = ResourceSource("dmhy", "动漫花园", "http://127.0.0.1:$port", ResourceSiteParser.DMHY_RSS)
            val res = ResourceSearchService.search(src, "anime", 1, OkHttpClient())
            assertEquals(1, res.items.size)
            assertEquals("", res.items[0].magnet)
            val resolved = ResourceSearchService.resolveMagnetIfNeeded(res.items[0], OkHttpClient())
            assertEquals("magnet:?xt=urn:btih:DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD", resolved)
        } finally {
            server.stop(0)
        }
    }
}
