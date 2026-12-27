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
        assertEquals(setOf("btsow", "dmhy", "bangumi_moe", "nyaa", "cilimao", "zhongzisou", "heimacili", "btdigg"), ids)
        assertFalse(ids.any { it in setOf("u3c3", "u9a9", "sukebei") })
        val btdigg = ResourceSourcePrefs.DEFAULT_BUILT_INS.first { it.id == "btdigg" }
        assertFalse(btdigg.enabled)
    }

    @Test
    fun parsesBtDiggHtmlAndBuildsZeroIndexedUrl() {
        val source = ResourceSource("btdigg", "BTDigg", "https://btdig.com", ResourceSiteParser.BTDIGG_HTML, enabled = true)
        assertEquals(
            "https://btdig.com/search?q=big+buck+bunny&p=1&order=0",
            ResourceSearchService.buildSearchUrl(source, "big buck bunny", 2),
        )
        val html = """
            <div class="one_result">
              <div class="torrent_name"><a href="/abcdef">Big Buck Bunny 1080p</a></div>
              <div class="torrent_files">3 files</div>
              <div class="torrent_size">263.6 MB</div>
              <div class="torrent_age">found 2 days ago</div>
              <div class="torrent_magnet"><a href="magnet:?xt=urn:btih:DD8255ECDC7CA55FB0BBF81323D87062DB1F6D1C">magnet</a></div>
            </div>
            <a href="/search?q=big+buck+bunny&p=2">Next →</a>
        """.trimIndent()
        val res = ResourceSearchService.parseBtDiggHtml(html, source, "https://btdig.com/search?q=big+buck+bunny&p=1", 2)
        assertEquals(1, res.items.size)
        assertTrue(res.hasNext)
        assertEquals("Big Buck Bunny 1080p", res.items[0].title)
        assertEquals("263.6 MB", res.items[0].sizeText)
        assertEquals(3, res.items[0].fileCount)
        assertEquals("2 days ago", res.items[0].dateText)
        assertTrue(ResourceSearchService.isRateLimitedResponse("<h1>Too Many Requests</h1>"))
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

    @Test
    fun buildSearchUrlUsesRealPaginatedRoutesForDmhyNyaaAndCilimao() {
        val dmhy = ResourceSource("dmhy", "动漫花园", "https://share.dmhy.org", ResourceSiteParser.DMHY_RSS)
        val nyaa = ResourceSource("nyaa", "Nyaa", "https://nyaa.si", ResourceSiteParser.NYAA_RSS)
        val cilimao = ResourceSource("cilimao", "磁力猫", "https://clmclm.com", ResourceSiteParser.CILIMAO_HTML)

        assertEquals("https://share.dmhy.org/topics/list/page/2?keyword=Frieren", ResourceSearchService.buildSearchUrl(dmhy, "Frieren", 2))
        assertEquals("https://nyaa.si/?f=0&c=0_0&q=Frieren&p=3", ResourceSearchService.buildSearchUrl(nyaa, "Frieren", 3))
        assertEquals("https://clmclm.com/search-Frieren-0-0-2.html", ResourceSearchService.buildSearchUrl(cilimao, "Frieren", 2))
    }

    @Test
    fun parsesDmhyHtmlNyaaHtmlAndCilimaoHtmlWithPagination() {
        val dmhy = ResourceSource("dmhy", "动漫花园", "https://share.dmhy.org", ResourceSiteParser.DMHY_RSS)
        val dmhyHtml = """
            <table>
              <tr>
                <td>2026/08/11 05:51</td>
                <td>季度全集</td>
                <td class="title"><a href="/topics/view/724610.html">[ACG] Demo Movie 1080p</a></td>
                <td><a class="arrow-magnet" href="magnet:?xt=urn:btih:EIR4OPTTBSTGLD2KXK6TFTG2QRRZNKSI&amp;dn=Demo">磁力</a></td>
                <td>6.0GB</td>
                <td>12</td>
                <td>3</td>
                <td>41</td>
              </tr>
            </table>
            <a href="/topics/list/page/2?keyword=Demo">下一頁</a>
        """.trimIndent()
        val dmhyRes = ResourceSearchService.parseDmhyHtml(dmhyHtml, dmhy, "https://share.dmhy.org/topics/list/page/1?keyword=Demo", 1)
        assertEquals(1, dmhyRes.items.size)
        assertTrue(dmhyRes.hasNext)
        assertEquals("6.0GB", dmhyRes.items[0].sizeText)
        assertEquals(12, dmhyRes.items[0].seeders)
        assertEquals(3, dmhyRes.items[0].leechers)
        assertEquals("2026/08/11 05:51", dmhyRes.items[0].dateText)
        assertEquals("EIR4OPTTBSTGLD2KXK6TFTG2QRRZNKSI", ResourceSearchService.extractInfoHash(dmhyRes.items[0].magnet))

        val nyaa = ResourceSource("nyaa", "Nyaa", "https://nyaa.si", ResourceSiteParser.NYAA_RSS)
        val nyaaHtml = """
            <table><tbody>
              <tr>
                <td>cat</td>
                <td colspan="2">
                  <a href="/view/2192311#comments" class="comments">1</a>
                  <a href="/view/2192311" title="[AI-Raws] Frieren S1-S2">Short</a>
                </td>
                <td>
                  <a href="/download/2192311.torrent">dl</a>
                  <a href="magnet:?xt=urn:btih:26d677d7163e1441f8f60bf365e0ac8dbeedc237">mag</a>
                </td>
                <td>70.2 GiB</td>
                <td data-timestamp="1796097285">2026-12-01 03:54</td>
                <td>6</td>
                <td>2</td>
                <td>257</td>
              </tr>
            </tbody></table>
            <a href="/?f=0&amp;c=0_0&amp;q=Frieren&amp;p=2">&raquo;</a>
        """.trimIndent()
        val nyaaRes = ResourceSearchService.parseNyaaHtml(nyaaHtml, nyaa, "https://nyaa.si/?f=0&c=0_0&q=Frieren&p=1", 1)
        assertEquals(1, nyaaRes.items.size)
        assertTrue(nyaaRes.hasNext)
        assertEquals("[AI-Raws] Frieren S1-S2", nyaaRes.items[0].title)
        assertEquals("70.2 GiB", nyaaRes.items[0].sizeText)
        assertEquals(6, nyaaRes.items[0].seeders)
        assertEquals(2, nyaaRes.items[0].leechers)
        assertEquals("26D677D7163E1441F8F60BF365E0AC8DBEEDC237", ResourceSearchService.extractInfoHash(nyaaRes.items[0].magnet))

        val cilimao = ResourceSource("cilimao", "磁力猫", "https://clmclm.com", ResourceSiteParser.CILIMAO_HTML)
        val cilimaoHtml = """
            <article class="zsky-result-row">
              <div class="zsky-result-body">
                <a class="zsky-result-link" href="/hash/190c63a0241c3a846b2bc4509632c6eff2fc448f.html">
                  <span class="zsky-result-category magcat-category"><span class="magcat-category-label">影视</span></span>
                  <mark>进击的巨人</mark>.E01.1080p.mkv
                </a>
                <div class="zsky-result-meta">
                  <span>添加时间：2020-12-10</span>
                  <span>大小：965.3 MB</span>
                </div>
              </div>
            </article>
            <a href="/search-demo-0-0-2.html">2</a>
        """.trimIndent()
        val cilimaoRes = ResourceSearchService.parseCilimaoHtml(cilimaoHtml, cilimao, "https://clmclm.com/search-demo-0-0-1.html", 1)
        assertEquals(1, cilimaoRes.items.size)
        assertTrue(cilimaoRes.hasNext)
        assertFalse(cilimaoRes.items[0].title.startsWith("影视"))
        assertTrue(cilimaoRes.items[0].title.contains("进击的巨人"))
        assertEquals("965.3 MB", cilimaoRes.items[0].sizeText)
        assertEquals("2020-12-10", cilimaoRes.items[0].dateText)
        assertTrue(cilimaoRes.items[0].magnet.contains("190C63A0241C3A846B2BC4509632C6EFF2FC448F"))
    }

    @Test
    fun detectsCloudflareRateLimitAndJsRedirectGates() {
        val btsowShell = "<html><head><title>Loading...</title></head><body><script>window.location.replace('https://btsow.lol/search/a/page/1?ch=1&js=eyJhbGciOi');</script></body></html>"
        assertTrue(ResourceSearchService.isAntiBotResponse(200, btsowShell))
        assertTrue(ResourceSearchService.isAntiBotResponse(429, "<html><body>请完成安全验证后继续</body></html>"))
        assertTrue(ResourceSearchService.isAntiBotResponse(503, "<html><body>hCaptcha verification required</body></html>"))
        assertFalse(ResourceSearchService.isAntiBotResponse(200, "<html><title>Normal Search</title><body><a href='magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567'>ok</a></body></html>"))
    }

    @Test
    fun splitBatchKeywordsDedupesAndCaps() {
        val kws = ResourceSearchService.splitBatchKeywords(" 芙莉莲 \n进击的巨人, 芙莉莲，排球少年; 鬼灭之刃；Frieren\nfrieren")
        assertEquals(listOf("芙莉莲", "进击的巨人", "排球少年", "鬼灭之刃", "Frieren"), kws)
        val many = (1..30).joinToString("\n") { "kw$it" }
        assertEquals(ResourceSearchService.MAX_BATCH_KEYWORDS, ResourceSearchService.splitBatchKeywords(many).size)
    }

    @Test
    fun batchSearchDeduplicatesIsolatesVerificationAndReplaysCredentials() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        var seenCookie = ""
        var seenUa = ""
        try {
            server.createContext("/ok1/topics/list/page/1") { ex ->
                seenCookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
                seenUa = ex.requestHeaders.getFirst("User-Agent").orEmpty()
                val html = """
                    <table>
                      <tr>
                        <td>2026-12-20</td><td>cat</td>
                        <td class="title"><a href="/topics/view/1.html">Shared Item</a></td>
                        <td><a class="arrow-magnet" href="magnet:?xt=urn:btih:1111111111111111111111111111111111111111">m</a></td>
                        <td>1.5 GB</td><td>10</td><td>1</td><td>20</td>
                      </tr>
                    </table>
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/ok2/") { ex ->
                val html = """
                    <table><tbody>
                      <tr>
                        <td>cat</td>
                        <td><a href="/view/2">Shared Item Copy</a></td>
                        <td><a href="magnet:?xt=urn:btih:1111111111111111111111111111111111111111">m</a></td>
                        <td>1.5 GB</td><td>2026-12-20</td><td>35</td><td>2</td><td>90</td>
                      </tr>
                      <tr>
                        <td>cat</td>
                        <td><a href="/view/3">Unique Item</a></td>
                        <td><a href="magnet:?xt=urn:btih:2222222222222222222222222222222222222222">m</a></td>
                        <td>2.0 GB</td><td>2026-12-21</td><td>8</td><td>0</td><td>15</td>
                      </tr>
                    </tbody></table>
                    <a href="/?f=0&amp;c=0_0&amp;q=a&amp;p=2">&raquo;</a>
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/cf/list/") { ex ->
                val html = "<html><title>Just a moment...</title><script src='https://challenges.cloudflare.com/turnstile'></script></html>"
                    .toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(403, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.start()

            val src1 = ResourceSource("s1", "站点1", "http://127.0.0.1:$port/ok1", ResourceSiteParser.DMHY_RSS)
            val src2 = ResourceSource("s2", "站点2", "http://127.0.0.1:$port/ok2", ResourceSiteParser.NYAA_RSS)
            val src3 = ResourceSource("s3", "站点3", "http://127.0.0.1:$port/cf", ResourceSiteParser.ZHONGZISOU_HTML)

            val res = ResourceSearchService.batchSearch(
                sources = listOf(src1, src2, src3),
                keywords = listOf("demo", "other"),
                page = 1,
                concurrency = 2,
                client = OkHttpClient(),
                credentialsProvider = { src ->
                    if (src.id == "s1") SiteRequestCredentials(cookie = "cf_clearance=ok", userAgent = "CustomWebViewUA/1.0")
                    else SiteRequestCredentials()
                },
            )
            // 3 sites * 2 keywords = 6 statuses
            assertEquals(6, res.statuses.size)
            assertTrue(res.hasNext)
            assertEquals(2, res.statuses.count { it.needsVerification && it.source.id == "s3" })
            assertEquals("cf_clearance=ok", seenCookie)
            assertEquals("CustomWebViewUA/1.0", seenUa)
            // Deduped by infohash across s1/s2 and keeps higher seeder count (35 vs 10)
            assertEquals(2, res.items.size)
            val shared = res.items.first { it.magnet.contains("1111111111111111111111111111111111111111") }
            assertEquals(35, shared.seeders)
            assertTrue(shared.matchedKeyword.isNotBlank())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun parsesHeimaciliHtmlAndAppliesSortSizeAndTimeFilters() {
        val heimacili = ResourceSource("heimacili", "黑马磁力", "https://heimacili.org", ResourceSiteParser.HEIMACILI_HTML)
        assertEquals(
            "https://heimacili.org/search?keyword=Frieren&page=2",
            ResourceSearchService.buildSearchUrl(heimacili, "Frieren", 2),
        )
        val html = """
            <div class="result-item">
              <a href="/hash/1111111111111111111111111111111111111111">Demo A</a>
              <p>文件大小：1.83 GB 文件数量：615 收录时间：2026-12-20 08:44:52</p>
            </div>
            <div class="result-item">
              <a href="/hash/2222222222222222222222222222222222222222">Demo B</a>
              <p>文件大小：500.0 MB 文件数量：12 收录时间：2026-12-26 20:00:00</p>
            </div>
            <div class="result-item">
              <a href="/hash/3333333333333333333333333333333333333333">Demo C</a>
              <p>文件大小：6.50 GB 文件数量：0 收录时间：2024-01-01 00:00:00</p>
            </div>
            <a href="/search?keyword=Demo&amp;page=2">下一页</a>
        """.trimIndent()
        val parsed = ResourceSearchService.parseHeimaciliHtml(html, heimacili, "https://heimacili.org/search?keyword=Demo&page=1", 1)
        assertEquals(3, parsed.items.size)
        assertTrue(parsed.hasNext)
        assertEquals(615, parsed.items[0].fileCount)
        assertEquals("1.83 GB", parsed.items[0].sizeText)
        assertEquals("2026-12-20 08:44:52", parsed.items[0].dateText)

        // Size & date parsing
        assertEquals((1.5 * 1024 * 1024 * 1024).toLong(), ResourceSearchService.parseSizeBytes("1.5 GiB"))
        assertEquals(-1L, ResourceSearchService.parseSizeBytes("未知"))
        assertTrue(ResourceSearchService.parseDateMillis("2026-12-26 20:00:00") > ResourceSearchService.parseDateMillis("2026-12-20 08:44:52"))

        val nowMs = ResourceSearchService.parseDateMillis("2026-12-27 12:00:00")
        // Sort by size desc
        val bySize = ResourceSearchService.applyFiltersAndSort(parsed.items, ResourceSortMode.SIZE_DESC, ResourceSizeFilter.ALL, ResourceTimeFilter.ALL, nowMs)
        assertEquals(listOf("Demo C", "Demo A", "Demo B"), bySize.map { it.title })
        // Sort by file count desc
        val byCount = ResourceSearchService.applyFiltersAndSort(parsed.items, ResourceSortMode.FILE_COUNT_DESC, ResourceSizeFilter.ALL, ResourceTimeFilter.ALL, nowMs)
        assertEquals(listOf("Demo A", "Demo B", "Demo C"), byCount.map { it.title })
        // Sort by date desc
        val byDate = ResourceSearchService.applyFiltersAndSort(parsed.items, ResourceSortMode.DATE_DESC, ResourceSizeFilter.ALL, ResourceTimeFilter.ALL, nowMs)
        assertEquals(listOf("Demo B", "Demo A", "Demo C"), byDate.map { it.title })
        // Filter size >= 1 GB
        val ge1g = ResourceSearchService.applyFiltersAndSort(parsed.items, ResourceSortMode.DEFAULT, ResourceSizeFilter.GE_1G, ResourceTimeFilter.ALL, nowMs)
        assertEquals(listOf("Demo A", "Demo C"), ge1g.map { it.title })
        // Filter time within 7 days
        val recent7d = ResourceSearchService.applyFiltersAndSort(parsed.items, ResourceSortMode.DEFAULT, ResourceSizeFilter.ALL, ResourceTimeFilter.DAY_7, nowMs)
        assertEquals(listOf("Demo B"), recent7d.map { it.title })
    }
}
