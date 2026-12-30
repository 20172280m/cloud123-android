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
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference

class ExtSourcePluginTest {

    private fun md5(text: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun parsesValidPluginAndRejectsUnsafeOrInvalidConfigs() {
        val valid = ExtSourcePluginEngine.parse(
            """
            {
              "schemaVersion": 1,
              "id": "demo-json",
              "name": "示例插件",
              "version": "1.2.0",
              "baseUrl": "https://api.example.test/",
              "fallbackBaseUrls": ["https://backup.example.test/"],
              "mode": "json",
              "signature": {
                "type": "timestamp_md5_dot",
                "header": "X-Demo-Sig",
                "middle": "mid123",
                "salt": "salt456"
              },
              "image": {
                "mirrorPrefix": "https://img.example.test/p/",
                "xorDecode": true
              },
              "sections": [
                { "label": "电影", "value": "movie" },
                { "label": "剧集", "value": "series" }
              ],
              "rankingPeriods": [
                { "label": "日榜", "value": "day" },
                { "label": "周榜", "value": "week" },
                { "label": "月榜", "value": "month" }
              ],
              "endpoints": {
                "latest": { "path": "/api/latest?type={section}&page={page}", "itemsPath": "data.movies" },
                "rankings": { "path": "/api/rankings?type={section}&period={period}", "itemsPath": "data.movies" }
              }
            }
            """.trimIndent(),
        )
        assertEquals("示例插件", valid.name)
        assertEquals("https://api.example.test", valid.baseUrl)
        assertEquals(listOf("https://api.example.test", "https://backup.example.test"), valid.allBaseUrls)
        assertEquals(ExtPluginMode.JSON, valid.mode)
        assertTrue(valid.image.xorDecode)
        assertEquals("https://img.example.test/p", valid.image.mirrorPrefix)

        val headers = ExtSourcePluginEngine.extraRequestHeaders(valid, nowSeconds = 1700000000L)
        assertEquals("1700000000.mid123.${md5("1700000000salt456")}", headers["X-Demo-Sig"])

        val badCases = listOf(
            """{"schemaVersion":2,"name":"x","baseUrl":"https://a.example.test","endpoints":{"latest":{"path":"/l"}}}""",
            """{"schemaVersion":1,"name":"x","baseUrl":"ftp://a.example.test","endpoints":{"latest":{"path":"/l"}}}""",
            """{"schemaVersion":1,"name":"x","baseUrl":"https://a.example.test","signature":{"type":"js_eval"},"endpoints":{"latest":{"path":"/l"}}}""",
            """{"schemaVersion":1,"name":"x","baseUrl":"https://a.example.test","endpoints":{}}""",
        )
        badCases.forEach { bad ->
            try {
                ExtSourcePluginEngine.parse(bad)
                fail("Expected IllegalArgumentException for: $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun jsonPluginFetchesRankingsDetailsMagnetsReviewsAndHandlesFallbackBaseUrl() = runBlocking {
        val seenRankQuery = AtomicReference("")
        val seenSigHeader = AtomicReference("")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/primary") { ex ->
            ex.sendResponseHeaders(502, 0)
            ex.responseBody.close()
        }
        server.createContext("/backup/api/rankings") { ex ->
            seenRankQuery.set(ex.requestURI.rawQuery.orEmpty())
            seenSigHeader.set(ex.requestHeaders.getFirst("X-Demo-Sig").orEmpty())
            val body = """
                {
                  "success": 1,
                  "data": {
                    "movies": [
                      {
                        "id": "m-1",
                        "number": "RNK-001",
                        "title": "榜单第一测试片",
                        "release_date": "2026-12-20",
                        "thumb_url": "/covers/r1.png",
                        "preview_images": [{"large_url": "/stills/r1_1.png"}],
                        "score": 9.5,
                        "reviews_count": 320,
                        "has_cnsub": true,
                        "has_magnet": 2
                      },
                      {
                        "id": "m-2",
                        "number": "RNK-002",
                        "title": "榜单第二测试片",
                        "release_date": "2026-12-19",
                        "thumb_url": "/covers/r2.png",
                        "score": 8.9,
                        "reviews_count": 180
                      }
                    ]
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/backup/api/detail/m-1") { ex ->
            val body = """
                {
                  "success": 1,
                  "data": {
                    "movie": {
                      "id": "m-1",
                      "number": "RNK-001",
                      "title": "榜单第一测试片",
                      "summary": "插件详情简介",
                      "tags": [{"name": "科幻"}, {"name": "4K"}],
                      "actors": [{"id": "a-9", "name": "示例演员", "avatar_url": "/avatars/a9.png"}],
                      "maker": {"id": "mk-1", "name": "示例制片"},
                      "preview_images": [{"large_url": "/stills/r1_1.png"}, {"large_url": "/stills/r1_2.png"}],
                      "actor_movies": [
                        {"id": "m-1", "number": "RNK-001", "title": "当前影片应排除"},
                        {"id": "am-1", "number": "ACT-001", "title": "同演员代表作", "thumb_url": "/covers/am1.png"}
                      ],
                      "relative_movies": [
                        {"id": "rm-1", "number": "SIM-001", "title": "相似推荐作品", "thumb_url": "/covers/rm1.png"}
                      ]
                    }
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/backup/api/detail/m-1/magnets") { ex ->
            val body = """
                {
                  "success": 1,
                  "data": {
                    "magnets": [
                      {
                        "name": "RNK-001 4K",
                        "link": "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
                        "size_label": "6.2 GB",
                        "time": "2026-12-21",
                        "hd": true,
                        "cnsub": true
                      }
                    ]
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/backup/api/detail/m-1/reviews") { ex ->
            val body = """
                {
                  "success": 1,
                  "data": {
                    "reviews": [
                      { "username": "测试观众", "content": "画质清晰", "score": 5, "created_at": "2026-12-22", "likes_count": 7 }
                    ]
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/plugin.json") { ex ->
            val body = """
                {
                  "schemaVersion": 1,
                  "id": "mock-json-plugin",
                  "name": "模拟JSON插件",
                  "version": "1.0.0",
                  "baseUrl": "http://127.0.0.1:$port/primary",
                  "fallbackBaseUrls": ["http://127.0.0.1:$port/backup"],
                  "mode": "json",
                  "signature": { "type": "timestamp_md5_dot", "header": "X-Demo-Sig", "middle": "m", "salt": "s" },
                  "sections": [{ "label": "电影", "value": "0" }, { "label": "剧集", "value": "1" }],
                  "rankingPeriods": [{ "label": "日榜", "value": "day" }, { "label": "周榜", "value": "week" }, { "label": "月榜", "value": "month" }],
                  "endpoints": {
                    "latest": { "path": "/api/rankings?type={section}&period=day", "itemsPath": "data.movies" },
                    "rankings": { "path": "/api/rankings?type={section}&period={period}", "itemsPath": "data.movies", "pageSize": 10 },
                    "detail": { "path": "/api/detail/{id}", "rootPath": "data.movie" },
                    "magnets": { "path": "/api/detail/{id}/magnets", "itemsPath": "data.magnets" },
                    "reviews": { "path": "/api/detail/{id}/reviews?page={page}", "itemsPath": "data.reviews" }
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val client = OkHttpClient()
            val plugin = ExtSourcePluginEngine.fetchPluginFromUrl("http://127.0.0.1:$port/plugin.json", client)
            val rankPage = ExtSourcePluginEngine.fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.RANKING,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.WEEK,
                query = "",
                page = 1,
                sectionValue = "1",
                client = client,
            )
            assertEquals("type=1&period=week", seenRankQuery.get())
            assertTrue(seenSigHeader.get().contains(".m."))
            assertEquals(2, rankPage.items.size)
            assertEquals("RNK-001", rankPage.items[0].code)
            assertEquals("RNK-002", rankPage.items[1].code)
            assertFalse(rankPage.hasNext)
            assertEquals(2, rankPage.sectionLinks.size)

            val detail = ExtSourcePluginEngine.fetchDetail(plugin, rankPage.items[0], client)
            assertEquals("插件详情简介", detail.description)
            assertEquals(1, detail.magnets.size)
            assertEquals("6.2 GB", detail.magnets[0].sizeText)
            assertEquals(1, detail.comments.size)
            assertEquals("测试观众", detail.comments[0].author)
            assertEquals("示例演员", detail.actors[0].name)
            assertEquals(2, detail.item.stillUrls.size)
            assertEquals(1, detail.actorItems.size)
            assertEquals("ACT-001", detail.actorItems[0].code)
            assertEquals(1, detail.relatedItems.size)
            assertEquals("SIM-001", detail.relatedItems[0].code)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun htmlPluginOverridesCustomRankingEndpointPath() = runBlocking {
        val seenPath = AtomicReference("")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/custom-top") { ex ->
            seenPath.set("${ex.requestURI.path}?${ex.requestURI.rawQuery}")
            val html = """
                <html><body><div class="movie-list">
                  <div class="item" data-rating="9.4" data-rating-count="500">
                    <a href="/v/top-1">
                      <img src="http://127.0.0.1:$port/c1.png" alt="TOP-101 HTML排行榜测试" />
                      <div class="video-title">TOP-101 HTML排行榜测试</div>
                      <div class="meta">2026-12-28</div>
                    </a>
                  </div>
                </div></body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            val plugin = ExtSourcePluginEngine.parse(
                """
                {
                  "schemaVersion": 1,
                  "name": "HTML榜单源",
                  "baseUrl": "http://127.0.0.1:$port",
                  "mode": "html",
                  "rankingPeriods": [{ "label": "日榜", "value": "d" }, { "label": "周榜", "value": "w" }, { "label": "月榜", "value": "m" }],
                  "endpoints": {
                    "rankings": { "path": "/custom-top?p={period}&t={section}&page={page}" }
                  }
                }
                """.trimIndent(),
            )
            val res = ExtSourcePluginEngine.fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.RANKING,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.MONTH,
                query = "",
                page = 2,
                sectionValue = "featured",
                client = OkHttpClient(),
            )
            assertEquals("/custom-top?p=m&t=featured&page=2", seenPath.get())
            assertEquals(1, res.items.size)
            assertEquals("TOP-101", res.items[0].code)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun htmlPluginDetailUsesRealPathIdFromDetailUrlInsteadOfHashCode() = runBlocking {
        val seenDetailPath = AtomicReference("")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/list") { ex ->
            val html = """
                <html><body><div class="movie-list">
                  <div class="item">
                    <a href="/v/RealCode9">
                      <img src="http://127.0.0.1:$port/c.png" alt="DEMO-901 详情ID测试" />
                      <div class="video-title">DEMO-901 详情ID测试</div>
                    </a>
                  </div>
                </div></body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.createContext("/v/RealCode9") { ex ->
            seenDetailPath.set(ex.requestURI.path)
            val html = """
                <html><body>
                  <h2 class="title">DEMO-901 详情ID测试</h2>
                  <div class="panel-block"><strong>日期:</strong><span class="value">2026-12-28</span></div>
                </body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            val plugin = ExtSourcePluginEngine.parse(
                """
                {
                  "schemaVersion": 1,
                  "name": "HTML详情测试",
                  "baseUrl": "http://127.0.0.1:$port",
                  "mode": "html",
                  "endpoints": {
                    "latest": { "path": "/list?page={page}" },
                    "detail": { "path": "/v/{id}" }
                  }
                }
                """.trimIndent(),
            )
            val listPage = ExtSourcePluginEngine.fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.DISCOVER,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.WEEK,
                query = "",
                page = 1,
                client = OkHttpClient(),
            )
            val item = listPage.items.single()
            assertEquals(item.detailUrl.hashCode().toString(), item.id)
            assertEquals("RealCode9", ExtSourcePluginEngine.resolveDetailId(plugin, item))
            val detail = ExtSourcePluginEngine.fetchDetail(plugin, item, OkHttpClient())
            assertEquals("/v/RealCode9", seenDetailPath.get())
            assertTrue(detail.item.title.contains("DEMO-901"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun jsonPluginSynthesizesMagnetFromInfoHashAndMergesCookiesAndDetectsGeoBlock() {
        val plugin = ExtSourcePluginEngine.parse(
            """
            {
              "schemaVersion": 1,
              "name": "哈希磁力测试",
              "baseUrl": "https://api.example.test",
              "mode": "json",
              "endpoints": {
                "latest": { "path": "/latest" },
                "magnets": { "path": "/magnets/{id}", "itemsPath": "data.magnets" }
              },
              "fields": {
                "magnetUrl": ["link", "hash"],
                "magnetTitle": ["name"],
                "magnetSize": ["size"],
                "magnetDate": ["created_at"]
              }
            }
            """.trimIndent(),
        )
        val raw = """
            {
              "success": 1,
              "data": {
                "magnets": [
                  {
                    "hash": "0123456789abcdef0123456789abcdef01234567",
                    "name": "Sample HD",
                    "size": "4.1 GB",
                    "created_at": "2026-12-28T00:00:00Z",
                    "hd": true,
                    "cnsub": true
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = ExtSourcePluginEngine.parseMagnetsJson(plugin, plugin.endpoints.magnets!!, raw)
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].magnet.startsWith("magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567"))
        assertEquals("2026-12-28", parsed[0].dateText)
        assertEquals("a=1; b=3; c=4", ExtSourcePluginEngine.mergeCookies("a=1; b=2", "b=3; c=4"))
        assertTrue(ResourceSearchService.isGeoBlockedResponse("Due to copyright restrictions, access to this site is prohibited in the country where your internet is located."))
        assertTrue(ResourceSearchService.isGeoBlockedResponse("由於版權限制，本站禁止了你的網路所在國家的訪問。"))
        assertFalse(ResourceSearchService.isGeoBlockedResponse("<html><title>Normal Page</title></html>"))
    }

    @Test
    fun htmlPluginHeadersRespectCookieRotationAndLoginRedirectDoesNotPoisonSession() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val base = "http://127.0.0.1:$port"
        val seenPaths = mutableListOf<String>()

        server.createContext("/") { ex ->
            ex.responseHeaders.add("Set-Cookie", "_jdb_session=guest_initial; path=/")
            val body = "<html><body>ok</body></html>".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/uncensored") { ex ->
            ex.responseHeaders.add("Set-Cookie", "_jdb_session=anon_redirect_poison; path=/")
            ex.responseHeaders.add("Location", "/login")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/login") { ex ->
            ex.responseHeaders.add("Set-Cookie", "_jdb_session=login_page_poison; path=/")
            val body = "<html><title>Sign In</title><body><form action='/auth/signin'></form></body></html>".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/actors") { ex ->
            seenPaths += ex.requestURI.path + (ex.requestURI.rawQuery?.let { "?$it" }.orEmpty())
            val html = if (ex.requestURI.path == "/actors") {
                """
                <html><body><section><div class="container">
                  <h3 class="title is-4">New Actresses</h3>
                  <div id="actors" class="actors">
                    <div class="box actor-box"><a href="/actors/x1"><strong>Actor One</strong><img src="$base/a1.jpg"/></a></div>
                  </div>
                </div></section></body></html>
                """.trimIndent()
            } else {
                """
                <html><body><section><div class="container">
                  <div id="actors" class="actors">
                    <div class="box actor-box"><a href="/actors/x2"><strong>Actor Two</strong><img src="$base/a2.jpg"/></a></div>
                  </div>
                  <nav class="pagination"><a class="pagination-next" href="/actors/censored?page=3" rel="next">Next</a></nav>
                </div></section></body></html>
                """.trimIndent()
            }.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            ExtSessionCookieStore.clear(base)
            val plugin = ExtSourcePluginEngine.parse(
                """
                {
                  "schemaVersion": 1,
                  "name": "HTML登录与女优测试",
                  "baseUrl": "$base",
                  "mode": "html",
                  "endpoints": {
                    "latest": { "path": "/{section}?page={page}" },
                    "actor": { "path": "/actors/{id}?page={page}" }
                  }
                }
                """.trimIndent(),
            )

            // 1) HTML 默认补齐 over18=1 与 list_mode=v，且较新的用户登录 Cookie 优先覆盖旧会话
            ExtSessionCookieStore.updateFromResponse(base, "", listOf("_jdb_session=old_guest; path=/"))
            val freshLogin = com.cloud123.app.core.SiteVerificationData(
                cookie = "_jdb_session=logged_in_token; remember_token=abc",
                userAgent = "CustomUA",
                updatedAt = System.currentTimeMillis() + 5_000L,
            )
            val headersFresh = ExtSourcePluginEngine.buildHeadersFor(plugin, "$base/uncensored", null, freshLogin)
            val cookieFresh = headersFresh["Cookie"].orEmpty()
            assertTrue(cookieFresh.contains("over18=1"))
            assertTrue(cookieFresh.contains("list_mode=v"))
            assertTrue(cookieFresh.contains("_jdb_session=logged_in_token"))

            // 2) 登录后服务端轮换了新的会话 Cookie（updatedAt 晚于 savedCreds），轮换后的新值应优先生效
            val olderLogin = com.cloud123.app.core.SiteVerificationData(
                cookie = "_jdb_session=initial_login; remember_token=abc",
                userAgent = "CustomUA",
                updatedAt = 1_000L,
            )
            ExtSessionCookieStore.updateFromResponse(base, "", listOf("_jdb_session=rotated_logged_in; path=/"))
            val headersRotated = ExtSourcePluginEngine.buildHeadersFor(plugin, "$base/uncensored", null, olderLogin)
            val cookieRotated = headersRotated["Cookie"].orEmpty()
            assertTrue(cookieRotated.contains("_jdb_session=rotated_logged_in"))
            assertTrue(cookieRotated.contains("remember_token=abc"))

            // 3) 302 -> /login 抛 ExtLoginRequiredException 且不污染 ExtSessionCookieStore
            val client = OkHttpClient()
            ExtSessionCookieStore.updateFromResponse(base, "", listOf("_jdb_session=valid_session; path=/"))
            try {
                ExtSourcePluginEngine.fetchList(
                    plugin = plugin,
                    tab = ExtCatalogTab.DISCOVER,
                    sort = ExtCatalogSort.DEFAULT,
                    period = ExtCatalogPeriod.DAY,
                    query = "",
                    page = 1,
                    sectionValue = "uncensored",
                    client = client,
                )
                fail("Expected ExtLoginRequiredException")
            } catch (e: ExtLoginRequiredException) {
                assertTrue(e.loginUrl.endsWith("/login"))
            }
            val storedAfterRedirect = ExtSessionCookieStore.cookieHeaderFor(base)
            assertFalse(storedAfterRedirect.contains("anon_redirect_poison"))
            assertFalse(storedAfterRedirect.contains("login_page_poison"))

            // 4) 未显式配置 endpoints.actors 时，从 endpoints.actor 自动推导 /actors 与 /actors/{section}?page={page}
            val recActors = ExtSourcePluginEngine.fetchActorsBrowse(plugin, sectionValue = "", page = 1, client = client)
            assertEquals(1, recActors.groups.size)
            assertEquals("新晋女优", recActors.groups[0].title)
            assertEquals("Actor One", recActors.actors.single().name)

            val catActors = ExtSourcePluginEngine.fetchActorsBrowse(plugin, sectionValue = "censored", page = 2, client = client)
            assertTrue(catActors.groups.isEmpty())
            assertEquals("Actor Two", catActors.actors.single().name)
            assertTrue(catActors.hasNext)
            assertTrue("/actors" in seenPaths)
            assertTrue("/actors/censored?page=2" in seenPaths)
        } finally {
            ExtSessionCookieStore.clear(base)
            server.stop(0)
        }
    }
}
