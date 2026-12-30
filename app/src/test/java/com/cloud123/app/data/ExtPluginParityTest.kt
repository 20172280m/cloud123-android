package com.cloud123.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class ExtPluginParityTest {

    private fun buildHtmlPlugin(port: Int, latestPath: String = "/censored?vft=1&vst=2&page={page}") =
        ExtSourcePluginEngine.parse(
            """
            {
              "schemaVersion": 1,
              "id": "parity-test",
              "name": "HTML对齐测试",
              "baseUrl": "http://127.0.0.1:$port",
              "webBaseUrl": "http://127.0.0.1:$port",
              "mode": "html",
              "image": {
                "mirrorPrefix": "https://mirror.example.test/prefix",
                "xorDecode": true,
                "pathReplacements": { "/thumbs/": "/small_covers/" }
              },
              "endpoints": {
                "latest": { "path": "$latestPath", "pageSize": 40 },
                "search": { "path": "/search?q={query}&f=all&page={page}" },
                "detail": { "path": "/v/{id}" },
                "actor": { "path": "/actors/{id}?page={page}" },
                "actorSearch": { "path": "/search?q={query}&f=actor&page={page}" },
                "actorRanking": { "path": "/rankings/actors?t={section}" }
              }
            }
            """.trimIndent(),
        )

    @Test
    fun htmlPluginWarmsUpSessionAndUnlocksSearchWithoutHardcodingDomain() = runBlocking {
        val portHolder = AtomicInteger(0)
        val searchRequests = AtomicInteger(0)
        val rootHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        portHolder.set(port)

        server.createContext("/") { ex ->
            if (ex.requestURI.path != "/") {
                ex.sendResponseHeaders(404, -1); ex.close(); return@createContext
            }
            rootHits.incrementAndGet()
            ex.responseHeaders.add("Set-Cookie", "_session_demo=sess123; Path=/; HttpOnly")
            val body = "<html><title>Home</title></html>".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/search") { ex ->
            searchRequests.incrementAndGet()
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            if (!cookie.contains("_session_demo=sess123")) {
                ex.responseHeaders.add("Location", "http://127.0.0.1:$port/login")
                ex.sendResponseHeaders(302, -1)
                ex.close()
                return@createContext
            }
            val cards = (1..3).joinToString("") { i ->
                """<div class="item"><a href="/v/id$i" class="box" title="CODE-00$i 标题$i"><div class="cover"><img src="https://img.test/thumbs/a/id$i.jpg"/></div><div class="video-title"><strong>CODE-00$i</strong> 标题$i</div><div class="meta">2026-01-0$i</div></a></div>"""
            }
            val html = """<html><body><div class="movie-list">$cards</div></body></html>""".toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            val plugin = buildHtmlPlugin(port)
            val page = ExtSourcePluginEngine.fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.SEARCH,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.DAY,
                query = "CODE",
                page = 1,
                client = OkHttpClient(),
            )
            assertTrue(rootHits.get() >= 1)
            assertEquals(1, searchRequests.get())
            assertEquals(3, page.items.size)
            assertEquals("CODE-001", page.items[0].code)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun htmlPluginThrowsLoginRequiredWhenProtectedSectionRedirectsToLogin() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/") { ex ->
            val body = "<html>ok</html>".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/uncensored") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:$port/login")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/login") { ex ->
            val body = """<html><head><title>登入</title></head><body><div class="auth-panel"><form action="/auth/signin" method="post"></form></div></body></html>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val plugin = buildHtmlPlugin(port, latestPath = "/uncensored?vft={filter}&page={page}")
            try {
                ExtSourcePluginEngine.fetchList(
                    plugin = plugin,
                    tab = ExtCatalogTab.DISCOVER,
                    sort = ExtCatalogSort.DEFAULT,
                    period = ExtCatalogPeriod.DAY,
                    query = "",
                    page = 1,
                    client = OkHttpClient(),
                )
                fail("Expected ExtLoginRequiredException")
            } catch (e: ExtLoginRequiredException) {
                assertTrue(e.loginUrl.contains("/login"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun htmlDetailParsesRecommendSectionsSeparatelyFromStillsAndNormalizesScore() {
        val html = """
            <html><body>
              <h2 class="title"><strong>DEMO-870</strong> <strong class="current-title">ムカツク【FANZA限定】上司 (ブルーレイディスク)</strong><span style="display:none" class="origin-title">orig</span></h2>
              <nav class="panel">
                <div class="panel-block"><strong>番號:</strong><span class="value">DEMO-870</span></div>
                <div class="panel-block"><strong>評分:</strong><span class="value">4.35分, 由799人評價</span></div>
                <div class="panel-block"><strong>演員:</strong><span class="value"><a class="actor-male" href="/actors/abc1">男優甲</a>, <a class="actor-female" href="/actors/xy9k">桃園怜奈</a></span></div>
              </nav>
              <div class="tile-images preview-images">
                <a class="preview-video-container" href="/login"><img src="https://img.test/covers/zz/ZZ1.jpg" class="video-cover"/></a>
                <a class="tile-item" href="https://img.test/samples/zz/ZZ1_l_0.jpg"><img src="https://img.test/samples/zz/ZZ1_s_0.jpg"/></a>
                <a class="tile-item" href="https://img.test/samples/zz/ZZ1_l_1.jpg"><img src="https://img.test/samples/zz/ZZ1_s_1.jpg"/></a>
              </div>
              <div id="magnets-content">
                <div class="item" data-type="magnet"><div class="magnet-name"><a href="magnet:?xt=urn:btih:6cedeac14f4fc4dcf74ff9d49052f89eeb7947fa&amp;dn=[tracker.example.test]demo-870.torrent"><span class="name">[tracker.example.test]demo-870.torrent</span><span class="meta">6.97GB, 1個文件</span></a></div><div class="date"><span class="time">2020-09-17</span></div></div>
              </div>
              <article class="message video-panel">
                <div class="message-header"><p> TA(們)還出演過</p></div>
                <div class="message-body"><div class="tile-images tile-small">
                  <a class="tile-item" href="/v/act1" title="作品A"><img src="https://img.test/thumbs/a/act1.jpg"/><div class="video-number">ACT-001</div><div class="video-title">作品A</div></a>
                  <a class="tile-item" href="/v/act2" title="作品B"><img src="https://img.test/thumbs/a/act2.jpg"/><div class="video-number">ACT-002</div><div class="video-title">作品B</div></a>
                </div></div>
              </article>
              <article class="message video-panel">
                <div class="message-header"><p>你可能也喜歡</p></div>
                <div class="message-body"><div class="tile-images tile-small">
                  <a class="tile-item" href="/v/rel1" title="推荐C"><img src="https://img.test/thumbs/r/rel1.jpg"/><div class="video-number">REL-001</div><div class="video-title">推荐C</div></a>
                </div></div>
              </article>
            </body></html>
        """.trimIndent()
        val item = ExtCatalogItem(id = "1", title = "DEMO-870", detailUrl = "https://site.example.test/v/ZZ1")
        val d = ExtCatalogService.parseDetailHtml(html, item, item.detailUrl, forPlugin = true)

        assertEquals(listOf("https://img.test/samples/zz/ZZ1_l_0.jpg", "https://img.test/samples/zz/ZZ1_l_1.jpg"), d.item.stillUrls)
        assertEquals(2, d.actorItems.size)
        assertEquals("ACT-001", d.actorItems[0].code)
        assertEquals(1, d.relatedItems.size)
        assertEquals("REL-001", d.relatedItems[0].code)
        assertEquals(8.7f, d.rating, 0.05f)
        assertEquals(799, d.ratingCount)
        assertTrue(d.actors.first().name.contains("桃園怜奈"))
        assertEquals(1, d.magnets.size)
        assertEquals("2020-09-17", d.magnets[0].dateText)
        assertEquals("6.97GB", d.magnets[0].sizeText)
        assertFalse(d.magnets[0].title.contains("[tracker.example.test]"))
        assertFalse(d.magnets[0].title.endsWith(".torrent"))
        assertEquals("https://img.test/avatars/xy/xy9k.jpg", d.actors.first().avatarUrl)
    }

    @Test
    fun mirrorPrefixAppliesPathReplacementsAndPreservesQuery() {
        val rewritten = ExtImageDecoder.rewriteWithMirrorPrefix(
            rawUrl = "https://cdn.example.test/thumbs/ab/Ab12.jpg?x=1",
            mirrorPrefix = "https://mirror.example.test/base",
            pathReplacements = mapOf("/thumbs/" to "/small_covers/"),
        )
        assertEquals("https://mirror.example.test/base/small_covers/ab/Ab12.jpg?x=1", rewritten)
    }

    @Test
    fun warmUpFollowsAgeGateLinkAndExchangesUpgradedSessionCookie() = runBlocking {
        var confirmHits = 0
        var searchHits = 0
        lateinit var port: String
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port.toString()

        server.createContext("/over18") { ex ->
            confirmHits++
            ex.responseHeaders.add("Set-Cookie", "upgraded=1; Path=/; HttpOnly")
            ex.responseHeaders.add("Location", "http://127.0.0.1:$port/")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/") { ex ->
            val body = """<html><body><div class="modal is-active over18-modal"><a class="button" href="/over18?respond=1&amp;token=ab">OK</a></div></body></html>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/search") { ex ->
            searchHits++
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            if (!cookie.contains("upgraded=1")) {
                ex.responseHeaders.add("Location", "http://127.0.0.1:$port/login")
                ex.sendResponseHeaders(302, -1)
                ex.close()
                return@createContext
            }
            val html = """<div class="movie-list"><div class="item"><a href="/v/abc" class="box"><div class="cover"><img src="https://img.test/covers/ab/abc.jpg"/></div><div class="video-title"><strong>DEMO-101</strong> Demo</div><div class="meta">11/25/2026</div><div class="tags has-addons"><span class="tag">CnSub DL</span><span class="tag is-warning">SUB</span></div><div class="score"><span class="value">4.25, by 120 users</span></div></a></div></div>"""
            val bytes = html.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val page = ExtSourcePluginEngine.fetchList(
                plugin = buildHtmlPlugin(port.toInt()),
                tab = ExtCatalogTab.SEARCH,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.DAY,
                query = "DEMO-101",
                page = 1,
                client = OkHttpClient(),
            )
            assertTrue(confirmHits >= 1)
            assertEquals(1, searchHits)
            assertEquals(1, page.items.size)
            assertEquals("2026-11-25", page.items[0].date)
            assertEquals("字幕", page.items[0].badge)
            assertEquals(8.5f, page.items[0].rating, 0.05f)
            assertEquals(120, page.items[0].ratingCount)
            assertTrue(page.items[0].coverUrl.contains("/small_covers/ab/abc.jpg"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun englishDetailAndActorRankingParseRecommendationsActorsAndAliases() {
        val detailHtml = """
            <html><head><title>DEMO-870 Sample</title></head><body>
              <h2 class="title is-4"><strong>DEMO-870</strong> <strong class="current-title">Sample Title</strong></h2>
              <nav class="panel movie-panel-info">
                <div class="panel-block"><strong>ID:</strong> <span class="value"><a href="/video_codes/DEMO">DEMO</a>-870</span></div>
                <div class="panel-block"><strong>Maker:</strong> <span class="value"><a href="/makers/m1">StudioX</a></span></div>
                <div class="panel-block"><strong>Rating:</strong> <span class="value">4.27, by 1023 users</span></div>
                <div class="panel-block"><strong>Tags:</strong> <span class="value"><a href="/tags?t=1">Drama</a></span></div>
                <div class="panel-block"><strong>Actor(s):</strong> <span class="value"><a class="actor-female" href="/actors/xy9k">桃園怜奈</a></span></div>
              </nav>
              <div class="tile-images preview-images">
                <a class="tile-item" href="https://img.test/samples/zz/ZZ_l_0.jpg"><img src="https://img.test/samples/zz/ZZ_s_0.jpg"/></a>
                <a class="tile-item" href="https://img.test/samples/zz/ZZ_l_1.jpg"><img src="https://img.test/samples/zz/ZZ_s_1.jpg"/></a>
              </div>
              <article class="message video-panel">
                <div class="message-header"><p> They are also starred</p></div>
                <div class="message-body"><div class="tile-images tile-small">
                  <a class="tile-item" href="/v/a1"><img src="https://img.test/thumbs/a/a1.jpg"/><div class="video-number">ACT-001</div><div class="video-title">Title A</div></a>
                </div></div>
              </article>
              <article class="message video-panel">
                <div class="message-header"><p>You may also like</p></div>
                <div class="message-body"><div class="tile-images tile-small">
                  <a class="tile-item" href="/v/r1"><img src="https://img.test/thumbs/r/r1.jpg"/><div class="video-number">REL-001</div><div class="video-title">Title R</div></a>
                </div></div>
              </article>
            </body></html>
        """.trimIndent()
        val item = ExtCatalogItem(id = "1", title = "DEMO-870", detailUrl = "https://site.example.test/v/ZZ1")
        val d = ExtCatalogService.parseDetailHtml(detailHtml, item, item.detailUrl, forPlugin = true)
        assertEquals(8.5f, d.rating, 0.05f)
        assertEquals(1023, d.ratingCount)
        assertEquals(1, d.actors.size)
        assertEquals("桃園怜奈", d.actors[0].name)
        assertEquals(2, d.galleryUrls.size)
        assertEquals(1, d.actorItems.size)
        assertEquals("ACT-001", d.actorItems[0].code)
        assertTrue(d.actorItems[0].coverUrl.contains("/small_covers/"))
        assertEquals(1, d.relatedItems.size)
        assertEquals("REL-001", d.relatedItems[0].code)

        val rankHtml = """
            <div id="actors" class="actors">
              <div class="box actor-box">
                <a href="/actors/83V" title="桃園怜奈">
                  <figure class="image"><img class="avatar" src="https://img.test/avatars/83/83V.jpg"/></figure>
                  <strong>桃園怜奈</strong>
                </a>
              </div>
            </div>
        """.trimIndent()
        val actors = ExtCatalogService.parseActorRankingHtml(rankHtml, "https://site.example.test/rankings/actors")
        assertEquals(1, actors.size)
        assertEquals("桃園怜奈", actors[0].name)
    }

    @Test
    fun htmlListAndDetailParseLtxSubHdAndResourceBadgesAndPersistCodec() {
        val listHtml = """
            <html><body>
              <div class="movie-list">
                <div class="item">
                  <a href="/v/m1" class="box">
                    <div class="cover">
                      <img src="https://img.test/thumbs/a/m1.jpg"/>
                      <div class="tag-can-play">LTX</div>
                    </div>
                    <div class="video-title"><strong>DEMO-501</strong> Sample One</div>
                    <div class="meta">2026-08-12</div>
                    <div class="tags has-addons"><span class="tag">含中字磁鏈</span><span class="tag">高清</span></div>
                  </a>
                </div>
                <div class="item">
                  <a href="/v/m2" class="box">
                    <div class="cover"><img src="https://img.test/thumbs/a/m2.jpg"/></div>
                    <div class="video-title"><strong>DEMO-502</strong> Sample Two</div>
                    <div class="meta">2026-08-11</div>
                    <div class="tags has-addons"><span class="tag">DL</span></div>
                  </a>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val page = ExtCatalogService.parseListHtml(listHtml, "https://site.example.test/", 1, forPlugin = true)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertTrue(first.isLtx)
        assertTrue(first.hasSub)
        assertTrue(first.isHd)
        assertTrue(first.hasMagnet)
        assertTrue(ExtCatalogService.matchesItemFilter(first, "LTX"))

        val second = page.items[1]
        assertFalse(second.isLtx)
        assertFalse(second.hasSub)
        assertFalse(second.isHd)
        assertTrue(second.hasMagnet)

        val roundTrip = ExtCatalogItemCodec.decodeList(ExtCatalogItemCodec.encodeList(page.items))
        assertEquals(2, roundTrip.size)
        assertTrue(roundTrip[0].isLtx)
        assertFalse(roundTrip[1].isLtx)

        val detailHtml = """
            <html><body>
              <h2 class="title"><strong>DEMO-501</strong> <strong class="current-title">Sample One</strong></h2>
              <div id="magnets-content">
                <div class="item" data-type="magnet">
                  <div class="magnet-name">
                    <a href="magnet:?xt=urn:btih:1111111111111111111111111111111111111111">
                      <span class="name">DEMO-501-UC.4K.LTX.mp4</span>
                      <span class="meta">8.40GB, 1個文件</span>
                      <div class="tags"><span>高清</span><span>字幕</span><span>LTX</span><span>无码</span></div>
                    </a>
                  </div>
                  <div class="date"><span class="time">2026-08-12</span></div>
                </div>
                <div class="item" data-type="magnet">
                  <div class="magnet-name">
                    <a href="magnet:?xt=urn:btih:2222222222222222222222222222222222222222">
                      <span class="name">DEMO-501-C.torrent</span>
                      <span class="meta">4.20GB</span>
                    </a>
                  </div>
                  <div class="date"><span class="time">2026-08-10</span></div>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(
            detailHtml,
            ExtCatalogItem(id = "m1", title = "DEMO-501", detailUrl = "https://site.example.test/v/m1"),
            "https://site.example.test/v/m1",
            forPlugin = true,
        )
        assertEquals(2, detail.magnets.size)
        assertTrue(detail.magnets[0].isHd)
        assertTrue(detail.magnets[0].hasSub)
        assertTrue(detail.magnets[0].isLtx)
        assertTrue("无码" in detail.magnets[0].tags)
        assertTrue(detail.magnets[1].hasSub)
        assertFalse(detail.magnets[1].isLtx)
        assertTrue(detail.item.isLtx)
        assertTrue(detail.item.isHd)
        assertTrue(detail.item.hasSub)
        assertTrue(detail.item.is4k)
    }

    @Test
    fun jsonPluginParsesCrackModelLtxAndMagnetFlags() {
        val plugin = ExtSourcePluginEngine.parse(
            """
            {
              "schemaVersion": 1,
              "id": "json-badge-test",
              "name": "JSON标识测试",
              "baseUrl": "https://api.example.test",
              "mode": "json",
              "endpoints": {
                "latest": { "path": "/list?page={page}", "itemsPath": "data.items" },
                "magnets": { "path": "/magnets/{id}", "itemsPath": "data.magnets" }
              }
            }
            """.trimIndent(),
        )
        val listJson = """
            {
              "success": true,
              "data": {
                "items": [
                  {
                    "id": "101",
                    "number": "TEST-101",
                    "title": "Demo Movie",
                    "release_date": "2026-09-01",
                    "has_cnsub": true,
                    "is_hd": true,
                    "crack_model": { "key": "ltx", "name": "LTX" }
                  }
                ]
              }
            }
        """.trimIndent()
        val page = ExtSourcePluginEngine.parseListJson(plugin, plugin.endpoints.latest!!, listJson, plugin.baseUrl, 1)
        assertEquals(1, page.items.size)
        assertTrue(page.items[0].isLtx)
        assertTrue(page.items[0].hasSub)
        assertTrue(page.items[0].isHd)
        assertTrue(page.items[0].hasMagnet)

        val magnetsJson = """
            {
              "success": true,
              "data": {
                "magnets": [
                  {
                    "name": "TEST-101-UC.mp4",
                    "link": "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "size_label": "6.5GB",
                    "time": "2026-09-01",
                    "hd": true,
                    "cnsub": true,
                    "crack_model": { "key": "ltx", "name": "LTX" }
                  }
                ]
              }
            }
        """.trimIndent()
        val magnets = ExtSourcePluginEngine.parseMagnetsJson(plugin, plugin.endpoints.magnets!!, magnetsJson)
        assertEquals(1, magnets.size)
        assertTrue(magnets[0].isHd)
        assertTrue(magnets[0].hasSub)
        assertTrue(magnets[0].isLtx)
        assertTrue("LTX" in magnets[0].tags)
    }

    @Test
    fun parseActorsPageHtmlSupportsGroupedRecommendAndPaginatedCategory() {
        val groupedHtml = """
            <html><body><section><div class="container">
              <h3 class="title main-title">Recommend</h3>
              <div class="tabs is-boxed"><ul><li>Recommend</li><li>Censored</li></ul></div>
              <h3 class="title is-4 mb-4">New Actresses</h3>
              <div id="actors" class="actors">
                <div class="box actor-box"><a href="/actors/a1" title="星野明"><figure><img src="https://img.test/avatars/a1.jpg"/></figure><strong>星野明</strong></a></div>
              </div>
              <h3 class="title is-4 mb-4">Monthly</h3>
              <div id="actors" class="actors">
                <div class="box actor-box"><a href="/actors/a2" title="青空ひかり"><figure><img src="https://img.test/avatars/a2.jpg"/></figure><strong>青空ひかり</strong></a></div>
              </div>
              <h3 class="title is-4 mb-4">Fanza(DMM) Recommend</h3>
              <div id="actors" class="actors">
                <div class="box actor-box"><a href="/actors/a3" title="瀬戸環奈"><figure><img src="https://img.test/avatars/a3.jpg"/></figure><strong>瀬戸環奈</strong></a></div>
              </div>
            </div></section></body></html>
        """.trimIndent()
        val grouped = ExtCatalogService.parseActorsPageHtml(groupedHtml, "https://site.example.test/actors", 1)
        assertEquals(3, grouped.groups.size)
        assertEquals("新晋女优", grouped.groups[0].title)
        assertEquals("星野明", grouped.groups[0].actors.single().name)
        assertEquals("月榜热门", grouped.groups[1].title)
        assertEquals("青空ひかり", grouped.groups[1].actors.single().name)
        assertEquals("热门推荐", grouped.groups[2].title)
        assertEquals("瀬戸環奈", grouped.groups[2].actors.single().name)
        assertEquals(3, grouped.actors.size)
        assertFalse(grouped.hasNext)

        val categoryHtml = """
            <html><body><section><div class="container">
              <h3 class="title main-title">Actors</h3>
              <div id="actors" class="actors">
                <div class="box actor-box"><a href="/actors/c1" title="田中レモン"><figure><img src="https://img.test/avatars/c1.jpg"/></figure><strong>田中レモン</strong></a></div>
                <div class="box actor-box"><a href="/actors/c2" title="波多野結衣"><figure><img src="https://img.test/avatars/c2.jpg"/></figure><strong>波多野結衣</strong></a></div>
              </div>
              <nav class="pagination"><a class="pagination-next" href="/actors/censored?page=2" rel="next">Next</a></nav>
            </div></section></body></html>
        """.trimIndent()
        val category = ExtCatalogService.parseActorsPageHtml(categoryHtml, "https://site.example.test/actors/censored?page=1", 1)
        assertTrue(category.groups.isEmpty())
        assertEquals(2, category.actors.size)
        assertEquals("田中レモン", category.actors[0].name)
        assertTrue(category.hasNext)
    }

    @Test
    fun fc2AndUncensoredCodesArePreservedInListAndDetailParsing() {
        val listHtml = """
            <html><body><div class="movie-list">
              <div class="item">
                <a href="/v/fc1" class="box">
                  <img src="https://img.test/thumbs/f/fc1.jpg"/>
                  <div class="video-title"><strong>FC2-4621893</strong> Sample FC2 Title</div>
                  <div class="meta">2026-10-01</div>
                </a>
              </div>
              <div class="item">
                <a href="/v/uc1" class="box">
                  <img src="https://img.test/thumbs/u/uc1.jpg"/>
                  <div class="video-title"><strong>122526_001</strong> Sample Uncensored Title</div>
                  <div class="meta">2026-10-02</div>
                </a>
              </div>
              <div class="item">
                <a href="/v/an1" class="box">
                  <img src="https://img.test/thumbs/a/an1.jpg"/>
                  <div class="video-title"><strong>1Pondo-101226_01</strong> Custom Code Title</div>
                  <div class="meta">2026-10-03</div>
                </a>
              </div>
            </div></body></html>
        """.trimIndent()
        val listPage = ExtCatalogService.parseListHtml(listHtml, "https://site.example.test/fc2", 1, forPlugin = true)
        assertEquals(3, listPage.items.size)
        assertEquals("FC2-4621893", listPage.items[0].code)
        assertEquals("122526_001", listPage.items[1].code)
        assertEquals("1Pondo-101226_01", listPage.items[2].code)

        val detailHtml = """
            <html><body>
              <h2 class="title is-4"><strong>FC2-4621893</strong> <strong class="current-title">Sample FC2 Detail</strong></h2>
              <nav class="panel movie-panel-info">
                <div class="panel-block"><strong>ID:</strong> <span class="value">FC2-4621893</span></div>
              </nav>
            </body></html>
        """.trimIndent()
        val detail = ExtCatalogService.parseDetailHtml(
            detailHtml,
            ExtCatalogItem(id = "fc1", title = "Sample FC2 Detail", detailUrl = "https://site.example.test/v/fc1"),
            "https://site.example.test/v/fc1",
            forPlugin = true,
        )
        assertEquals("FC2-4621893", detail.item.code)
    }
}
