package com.cloud123.app.data

import com.cloud123.app.core.ResourceSourcePrefs
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class ExtCatalogServiceTest {

    @Test
    fun defaultsStayCleanWithoutHardcodedAdultDomains() {
        assertFalse(ResourceSourcePrefs.isExtCatalogEnabled())
        assertEquals("", ResourceSourcePrefs.loadExtCatalogBaseUrl())
        assertFalse(ExtCatalogService.isConfigured(""))
        assertFalse(ExtCatalogService.isConfigured("ftp://example.com"))
        assertTrue(ExtCatalogService.isConfigured("https://catalog.example.test"))
    }

    @Test
    fun buildsExpectedUrlsForDiscoverRankingAndSearch() {
        val base = "https://catalog.example.test/"
        assertEquals(
            "https://catalog.example.test/",
            ExtCatalogService.buildListUrl(base, ExtCatalogTab.DISCOVER, ExtCatalogSort.DEFAULT, ExtCatalogPeriod.DAY, "", 1),
        )
        assertEquals(
            "https://catalog.example.test/?sort=hot&page=2",
            ExtCatalogService.buildListUrl(base, ExtCatalogTab.DISCOVER, ExtCatalogSort.HOT, ExtCatalogPeriod.DAY, "", 2),
        )
        assertEquals(
            "https://catalog.example.test/rankings?p=weekly&page=3",
            ExtCatalogService.buildListUrl(base, ExtCatalogTab.RANKING, ExtCatalogSort.DEFAULT, ExtCatalogPeriod.WEEK, "", 3),
        )
        assertEquals(
            "https://catalog.example.test/search?q=sample+film&page=1&sort=magnet",
            ExtCatalogService.buildListUrl(base, ExtCatalogTab.SEARCH, ExtCatalogSort.MAGNET, ExtCatalogPeriod.DAY, "sample film", 1),
        )
        assertEquals(
            "https://catalog.example.test/?cat=%E7%BA%AA%E5%BD%95%E7%89%87&page=2",
            ExtCatalogService.buildListUrl(base, ExtCatalogTab.DISCOVER, ExtCatalogSort.DEFAULT, ExtCatalogPeriod.DAY, "", 2, category = "纪录片"),
        )
    }

    @Test
    fun parsesLatestSectionRatingsAndSubtitleFlags() {
        val html = """
            <section class="latest-section" data-section="latest">
              <div class="poster-item" data-category="4K" data-rating="8.7" data-rating-count="512">
                <a href="/v/latest-001">
                  <img src="/img/l1.jpg" alt="LAT-001 航拍山河" />
                  <span class="badge">4K</span>
                  <div class="title">LAT-001 航拍山河</div>
                </a>
              </div>
            </section>
            <div class="movie-list">
              <div class="item" data-samples="/img/s1.jpg,/img/s2.jpg,/img/s3.jpg" data-category="纪录片">
                <a href="/v/rec-001">
                  <img src="/img/cover_r1.jpg" alt="REC-001 海洋深潜" />
                  <span class="badge">字幕</span>
                  <div class="video-title"><strong>REC-001</strong> 海洋深潜</div>
                  <div class="score">9.0</div>
                  <div class="rating-count">146人</div>
                  <div class="meta">2026-12-21</div>
                </a>
              </div>
            </div>
        """.trimIndent()
        val page = ExtCatalogService.parseListHtml(html, "https://catalog.example.test/", 1)
        assertEquals(1, page.latestItems.size)
        assertEquals("LAT-001", page.latestItems[0].code)
        assertEquals("4K", page.latestItems[0].category)
        assertEquals(8.7f, page.latestItems[0].rating, 0.01f)
        assertEquals(512, page.latestItems[0].ratingCount)
        assertTrue(page.latestItems[0].isLatest)

        assertEquals(1, page.items.size)
        val rec = page.items[0]
        assertEquals("REC-001", rec.code)
        assertEquals(9.0f, rec.rating, 0.01f)
        assertEquals(146, rec.ratingCount)
        assertTrue(rec.hasSub)
        assertEquals("纪录片", rec.category)
        assertEquals(3, rec.sidePreviews.size)
    }

    @Test
    fun roundTripsExtCatalogItemJsonForHistoryAndFavorites() {
        val original = listOf(
            ExtCatalogItem(
                id = "10",
                code = "DEMO-009",
                title = "城市光影延时",
                date = "2026-12-25",
                badge = "4K",
                coverUrl = "https://catalog.example.test/c.jpg",
                sampleUrls = listOf("https://catalog.example.test/s1.jpg", "https://catalog.example.test/s2.jpg"),
                detailUrl = "https://catalog.example.test/v/demo-009",
                referer = "https://catalog.example.test/",
                rating = 8.9f,
                ratingCount = 1066,
                hasSub = true,
                category = "纪录片",
                isLatest = false,
            ),
        )
        val encoded = ExtCatalogItemCodec.encodeList(original)
        val decoded = ExtCatalogItemCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(original[0].code, decoded[0].code)
        assertEquals(original[0].rating, decoded[0].rating, 0.01f)
        assertEquals(original[0].ratingCount, decoded[0].ratingCount)
        assertEquals(original[0].hasSub, decoded[0].hasSub)
        assertEquals(original[0].category, decoded[0].category)
        assertEquals(original[0].sampleUrls, decoded[0].sampleUrls)
    }

    @Test
    fun parsesCardListWithSamplePreviewsAndPagination() {
        val html = """
            <div class="movie-list">
              <div class="item" data-samples="/img/p1.jpg,/img/p2.jpg">
                <a href="/v/demo-001" title="DEMO-001 纪录片示例">
                  <img data-src="/img/cover1.jpg" alt="DEMO-001" />
                  <span class="badge">HD</span>
                  <div class="video-title"><strong>DEMO-001</strong> 纪录片示例</div>
                  <div class="meta">2026-12-20</div>
                </a>
              </div>
              <div class="item">
                <a href="https://catalog.example.test/v/demo-002">
                  <img src="https://cdn.example.test/c2.jpg" alt="DEMO-002 建筑摄影集" />
                  <div class="video-title">DEMO-002 建筑摄影集</div>
                  <div class="meta">2026-12-19</div>
                </a>
              </div>
            </div>
            <a class="pagination-next" href="/?page=2">下一页</a>
        """.trimIndent()
        val page = ExtCatalogService.parseListHtml(html, "https://catalog.example.test/", 1)
        assertEquals(2, page.items.size)
        assertTrue(page.hasNext)
        val first = page.items[0]
        assertEquals("DEMO-001", first.code)
        assertEquals("HD", first.badge)
        assertEquals("2026-12-20", first.date)
        assertEquals("https://catalog.example.test/img/cover1.jpg", first.coverUrl)
        assertEquals(
            listOf(
                "https://catalog.example.test/img/p1.jpg",
                "https://catalog.example.test/img/p2.jpg",
            ),
            first.sampleUrls,
        )
        assertEquals(3, first.previewImages.size)
    }

    @Test
    fun parsesDetailGalleryMetaTagsAndMagnets() {
        val fallback = ExtCatalogItem(
            id = "1",
            code = "DEMO-001",
            title = "Fallback",
            coverUrl = "https://catalog.example.test/img/cover1.jpg",
            detailUrl = "https://catalog.example.test/v/demo-001",
        )
        val html = """
            <html>
              <head><meta name="description" content="一部示例开源短片合集。" /></head>
              <body>
                <h1>DEMO-001 开源短片合集</h1>
                <div class="panel-block"><strong>发行日期</strong><span class="value">2026-12-20</span></div>
                <div class="panel-block"><strong>时长</strong><span class="value">120 分钟</span></div>
                <div class="panel-block"><strong>评分</strong><span class="value">9.0（共 2893 人评分）</span></div>
                <div class="tags"><a href="/tags/doc">纪录片</a><a href="/tags/4k">4K</a></div>
                <div class="actor-list">
                  <div class="actor"><a href="/actors/a1"><img src="/img/a1.jpg" /><span class="name">张三</span></a></div>
                  <div class="actor"><a href="/actors/a2"><span class="name">李四</span></a></div>
                </div>
                <div class="related-movies">
                  <div class="item">
                    <a href="https://catalog.example.test/v/rel-001">
                      <img src="/img/rel1.jpg" alt="REL-001 同系列作品" />
                      <div class="video-title">REL-001 同系列作品</div>
                    </a>
                  </div>
                </div>
                <div class="comments">
                  <div class="comment" data-rating="9.0" data-likes="146">
                    <span class="author">user***1</span>
                    <p class="content">画质清晰，音效很好。</p>
                    <span class="date">2026-12-21</span>
                  </div>
                </div>
                <div class="preview-images">
                  <a href="https://catalog.example.test/img/full1.jpg"><img src="https://catalog.example.test/img/thumb1.jpg" /></a>
                </div>
                <div id="magnets-content">
                  <div class="item">
                    <a href="magnet:?xt=urn:btih:1111111111111111111111111111111111111111">
                      <span class="name">DEMO-001.1080p.HD.CHS.mkv</span>
                    </a>
                    <span class="meta">4.2 GB</span>
                    <span class="tag">高清</span>
                    <span class="tag">中字</span>
                    <span class="time">2026-12-21</span>
                  </div>
                  <div class="item">
                    <a href="magnet:?xt=urn:btih:2222222222222222222222222222222222222222">
                      <span class="name">DEMO-001.720p.mkv</span>
                    </a>
                    <span class="meta">1.5 GB</span>
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(html, fallback, fallback.detailUrl)
        assertEquals("DEMO-001 开源短片合集", detail.item.title)
        assertEquals("一部示例开源短片合集。", detail.description)
        assertEquals(listOf("纪录片", "4K"), detail.tags)
        assertTrue(detail.metaPairs.any { it.first == "发行日期" && it.second == "2026-12-20" })
        assertTrue(detail.galleryUrls.contains("https://catalog.example.test/img/cover1.jpg"))
        assertTrue(detail.galleryUrls.contains("https://catalog.example.test/img/full1.jpg"))
        assertEquals(2, detail.magnets.size)
        assertTrue(detail.magnets[0].isHd)
        assertTrue(detail.magnets[0].hasSub)
        assertEquals("4.2 GB", detail.magnets[0].sizeText)
        assertEquals("2026-12-21", detail.magnets[0].dateText)
        assertEquals(9.0f, detail.rating, 0.01f)
        assertEquals(2893, detail.ratingCount)
        assertEquals(2, detail.actors.size)
        assertEquals("张三", detail.actors[0].name)
        assertEquals(1, detail.relatedItems.size)
        assertEquals("REL-001", detail.relatedItems[0].code)
        assertEquals(1, detail.comments.size)
        assertEquals("user***1", detail.comments[0].author)
        assertEquals(146, detail.comments[0].likes)
    }

    @Test
    fun ignoresNavLinksWhenExtractingActorsAndTagsAndFiltersPromoMeta() {
        val fallback = ExtCatalogItem(
            id = "2",
            code = "DEMO-469",
            title = "Fallback",
            coverUrl = "https://catalog.example.test/img/cover2.jpg",
            detailUrl = "https://catalog.example.test/v/demo-469",
        )
        val html = """
            <html>
              <body>
                <nav class="navbar">
                  <a href="/tags/uncensored">無碼</a>
                  <a href="/tags/western">歐美</a>
                  <a href="/tags/fc2">FC2</a>
                  <a href="/tags/anime">動漫</a>
                  <a href="/actors/censored">有碼</a>
                  <a href="/actors/uncensored">無碼</a>
                  <a href="/actors/western">歐美</a>
                </nav>
                <div class="movie-panel-info">
                  <div class="panel-block"><strong>番號:</strong><span class="value">DEMO-469</span></div>
                  <div class="panel-block"><strong>編號:</strong><span class="value">DEMO-469</span></div>
                  <div class="panel-block"><strong>日期:</strong><span class="value">2026-04-13</span></div>
                  <div class="panel-block"><strong>評分:</strong><span class="value">4.42分，由797人評價</span></div>
                  <div class="panel-block"><strong>類別:</strong><span class="value"><a href="/tags/t1">紀錄</a>, <a href="/tags/t2">航拍</a></span></div>
                  <div class="panel-block"><strong>演員:</strong><span class="value"><a href="/actors/act1">林夏 ♀</a>, <a href="/actors/act2">周明 ♂</a></span></div>
                  <div class="panel-block"><strong>名稱:</strong><span class="value">免費? 離線? 線上觀看? 無廣告? 審查?</span></div>
                </div>
              </body>
            </html>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(html, fallback, fallback.detailUrl)
        assertEquals(listOf("林夏", "周明"), detail.actors.map { it.name })
        assertEquals(
            listOf(
                "https://catalog.example.test/avatars/ac/act1.jpeg",
                "https://catalog.example.test/avatars/ac/act2.jpeg",
            ),
            detail.actors.map { it.avatarUrl },
        )
        assertEquals(listOf("紀錄", "航拍"), detail.tags)
        assertEquals(4.42f, detail.rating, 0.01f)
        assertEquals(797, detail.ratingCount)
        assertEquals(1, detail.metaPairs.count { it.first.contains("番號") || it.first.contains("編號") })
        assertFalse(detail.metaPairs.any { it.first == "名稱" })
    }

    @Test
    fun derivesActorAvatarAndParsesBackgroundImageAvatar() {
        val fallback = ExtCatalogItem(
            id = "3",
            code = "DEMO-900",
            title = "测试作品",
            coverUrl = "https://img.example.test:8443/thumbs/demo900.jpg",
            detailUrl = "https://catalog.example.test/v/demo-900",
        )
        val jpHtml = """
            <html>
              <body>
                <div class="movie-panel-info">
                  <div class="panel-block"><strong>發行:</strong><span class="value">サンプル</span></div>
                  <div class="panel-block"><strong>演員:</strong><span class="value"><a href="/actors/AbCdE">星野</a></span></div>
                </div>
              </body>
            </html>
        """.trimIndent()
        val jpDetail = ExtCatalogService.parseDetailHtml(jpHtml, fallback, fallback.detailUrl)
        assertEquals(1, jpDetail.actors.size)
        assertEquals("https://img.example.test:8443/avatars/ab/AbCdE.jpg", jpDetail.actors[0].avatarUrl)

        val bgHtml = """
            <html>
              <body>
                <div class="actors">
                  <a href="/actors/XyZ99">
                    <span class="avatar" style="background-image: url('/static/custom-avatar.webp')"></span>
                    <span class="name">陈岚</span>
                  </a>
                </div>
              </body>
            </html>
        """.trimIndent()
        val bgDetail = ExtCatalogService.parseDetailHtml(bgHtml, fallback, fallback.detailUrl)
        assertEquals(1, bgDetail.actors.size)
        assertEquals("https://catalog.example.test/static/custom-avatar.webp", bgDetail.actors[0].avatarUrl)

        assertEquals(
            "https://img.example.test:8443/avatars/ab/AbCdE.jpeg?v=1",
            ExtCatalogService.alternateAvatarUrl("https://img.example.test:8443/avatars/ab/AbCdE.jpg?v=1"),
        )
        assertEquals(
            "https://img.example.test/avatars/xy/XyZ12.jpg",
            ExtCatalogService.alternateAvatarUrl("https://img.example.test/avatars/xy/XyZ12.jpeg"),
        )
        assertEquals("", ExtCatalogService.alternateAvatarUrl("https://img.example.test/thumbs/demo900.jpg"))
        assertEquals("AbCdE", ExtCatalogService.extractActorId("https://catalog.example.test/actors/AbCdE/videos?p=2"))
        assertEquals("", ExtCatalogService.extractActorId("https://catalog.example.test/actors/censored"))
    }

    @Test
    fun detectsAntiBotChallengeFromLocalServer() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = "<html><title>Just a moment...</title><body>cloudflare cf-browser-verification</body></html>"
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(403, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            var threwVerify = false
            try {
                ExtCatalogService.fetchList(
                    baseUrl = base,
                    siteName = "测试片库",
                    tab = ExtCatalogTab.DISCOVER,
                    sort = ExtCatalogSort.DEFAULT,
                    period = ExtCatalogPeriod.DAY,
                    query = "",
                    page = 1,
                    client = OkHttpClient(),
                )
            } catch (_: ResourceVerificationRequiredException) {
                threwVerify = true
            }
            assertTrue(threwVerify)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun parsesMultiTagCardsFilterLinksAndFiltersHonestlyWithoutFallback() {
        val html = """
            <div class="tabs">
              <a href="/?t=c">含中字</a>
              <a href="/?q=hd">高清</a>
              <a href="/?q=4k">4K</a>
              <a href="/v/detail-ignore">高清</a>
              <a href="https://other.example.test/?t=c">中字</a>
            </div>
            <section class="latest-section" data-section="latest">
              <div class="poster-item">
                <a href="/v/n1"><img src="/n1.jpg" alt="NEW-001 普通样本" /><span class="tag">新片</span><div class="title">NEW-001 普通样本</div></a>
              </div>
            </section>
            <div class="movie-list">
              <div class="item">
                <a href="/v/h1">
                  <img src="/h1.jpg" alt="HD-001 城市夜景" />
                  <span class="tag">含磁力</span>
                  <span class="tag">HD</span>
                  <span class="tag">中字</span>
                  <div class="video-title">HD-001 城市夜景</div>
                </a>
              </div>
              <div class="item">
                <a href="/v/u1">
                  <img src="/u1.jpg" alt="UHD-001 星云纪录 2160p" />
                  <span class="tag">含磁力</span>
                  <div class="video-title">UHD-001 星云纪录 2160p</div>
                </a>
              </div>
            </div>
        """.trimIndent()
        val page = ExtCatalogService.parseListHtml(html, "https://catalog.example.test/", 1)
        assertEquals("https://catalog.example.test/?t=c", page.filterLinks["中字"])
        assertEquals("https://catalog.example.test/?q=hd", page.filterLinks["高清"])
        assertEquals("https://catalog.example.test/?q=4k", page.filterLinks["4K"])

        val hdItem = page.items.first { it.code == "HD-001" }
        assertTrue(hdItem.isHd)
        assertTrue(hdItem.hasSub)
        assertFalse(hdItem.is4k)
        assertEquals(listOf("含磁力", "HD", "中字"), hdItem.tags)

        val uhdItem = page.items.first { it.code == "UHD-001" }
        assertTrue(uhdItem.is4k)
        assertTrue(uhdItem.isHd)

        // 即使 latestItems 中无命中，也应从当前页完整 items 中准确筛选，绝不静默回退
        assertEquals(listOf("HD-001"), ExtCatalogService.filterLatestItems(page.latestItems, page.items, "中字").map { it.code })
        assertEquals(listOf("HD-001", "UHD-001"), ExtCatalogService.filterLatestItems(page.latestItems, page.items, "高清").map { it.code })
        assertEquals(listOf("UHD-001"), ExtCatalogService.filterLatestItems(page.latestItems, page.items, "4K").map { it.code })
        assertTrue(ExtCatalogService.filterLatestItems(page.latestItems, emptyList(), "4K").isEmpty())

        // 序列化往返保留 tags / isHd / is4k
        val roundTrip = ExtCatalogItemCodec.decodeList(ExtCatalogItemCodec.encodeList(listOf(hdItem, uhdItem)))
        assertEquals(listOf("含磁力", "HD", "中字"), roundTrip[0].tags)
        assertTrue(roundTrip[0].isHd)
        assertTrue(roundTrip[1].is4k)

        // 翻页参数拼接
        assertEquals("https://catalog.example.test/?t=c&page=2", ExtCatalogService.withPageParam("https://catalog.example.test/?t=c", 2))
        assertEquals("https://catalog.example.test/?t=c&page=3", ExtCatalogService.withPageParam("https://catalog.example.test/?t=c&page=1", 3))
    }

    @Test
    fun parsesDynamicSectionLinksAndSortLinksWithoutHardcodingDomains() {
        val html = """
            <nav class="navbar">
              <div class="navbar-start">
                <a href="/movies">电影</a>
                <a href="/sec-a">分区甲</a>
                <a href="/sec-b">分区乙</a>
                <a href="/sec-c">分区丙</a>
                <a href="/rankings">排行榜</a>
                <a href="/login">登录</a>
                <a href="/v/ignore-1">短片详情</a>
                <a href="/movies/detail-1">详情页</a>
                <a href="https://other.example.test/sec-x">外站分区</a>
              </div>
            </nav>
            <div class="filter-bar">
              <a href="/?t=d">可下载</a>
              <a href="/?t=c">含字幕</a>
            </div>
            <div class="sort-bar">
              <a href="/?sort=new">最新发布</a>
              <a href="/?sort=magnet">磁力更新</a>
            </div>
            <div class="movie-list">
              <div class="item">
                <a href="/v/m1">
                  <img src="/m1.jpg" alt="DL-101 航拍山川" />
                  <span class="tag">含磁力</span>
                  <div class="video-title">DL-101 航拍山川</div>
                </a>
              </div>
            </div>
        """.trimIndent()
        val page = ExtCatalogService.parseListHtml(html, "https://catalog.example.test/", 1)
        assertEquals(
            listOf("电影", "分区甲", "分区乙", "分区丙"),
            page.sectionLinks.map { it.label },
        )
        assertEquals("https://catalog.example.test/movies", page.sectionLinks.first().url)
        assertEquals("https://catalog.example.test/?t=d", page.filterLinks["可下载"])
        assertEquals("https://catalog.example.test/?t=c", page.filterLinks["中字"])
        assertEquals("https://catalog.example.test/?sort=magnet", page.sortLinks["磁力更新"])
        val item = page.items.single()
        assertTrue(item.hasMagnet)
        assertTrue(ExtCatalogService.matchesItemFilter(item, "可下载"))
        val roundTrip = ExtCatalogItemCodec.decodeList(ExtCatalogItemCodec.encodeList(listOf(item)))
        assertTrue(roundTrip.single().hasMagnet)
    }
}
