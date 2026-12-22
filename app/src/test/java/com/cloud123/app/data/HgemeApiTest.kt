package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HgemeApiTest {

    @Test
    fun buildsMagnetFromHashWithTitle() {
        val magnet = HgemeApi.buildMagnet("ABCDEF0123", "奥德赛 2026 4K")
        assertEquals("magnet:?xt=urn:btih:ABCDEF0123&dn=%E5%A5%A5%E5%BE%B7%E8%B5%9B%202026%204K", magnet)
        assertEquals("magnet:?xt=urn:btih:ABCDEF0123", HgemeApi.buildMagnet("ABCDEF0123"))
        assertEquals("magnet:?xt=urn:btih:ABCDEF0123", HgemeApi.buildMagnet("magnet:?xt=urn:btih:ABCDEF0123"))
    }

    @Test
    fun buildsCoverAndBackdropUrls() {
        assertEquals("https://img.1234cdn.com/img/mv/rwLxv/384.webp", HgemeApi.coverUrl("mv", "rwLxv"))
        assertEquals("https://img.1234cdn.com/img/tv/eWGg_i/1100.webp", HgemeApi.backdropUrl("tv", "eWGg"))
        assertEquals("", HgemeApi.coverUrl("", "rwLxv"))
    }

    @Test
    fun detectsNavAndContentBase() {
        assertTrue(HgemeApi.isNavBase("https://www.xn--ykq321c.com/"))
        assertFalse(HgemeApi.isNavBase("https://www.xn--wcv59z.com/"))
        assertTrue(HgemeApi.isContentBase("https://www.xn--wcv59z.com/"))
        assertFalse(HgemeApi.isContentBase("https://www.xn--ykq321c.com/"))
    }

    @Test
    fun parsesHomePageBannerAndSections() {
        val html = """
            <script>
            _obj.header={"q":"","t":"","ty":"","l":"home","n":1,"u":{"n":"过往当年","u":"1234567890","t":1}};
            _obj.banner={"t":["奥德赛"],"n":["The Odyssey"],"i":["rwLxv"],"y":["mv"],"j":["史诗归乡"],"d":["美国"],"c":["电影"],"l":[["剧情","动作"]]};
            _obj.inlist=[{"g":["","全30集"],"t":["罗摩衍那：传奇崛起","此刻的生活"],"a":[[2026,60,3,5,8],[2026,1,3,36]],"r":[5.7,1.1],"z":[7,11],"b":[24,17],"w":[125,147],"d":[8.5,0],"im":[8.1,7.5],"i":["mpXex","eWGg"],"q":[["4K"],[]],"ty":"mv","h2":1,"ht":"最近更新的电影"}];
            _obj.footer={t:''};
            </script>
        """.trimIndent()
        val home = HgemeApi.parseHomeHtml(html, "https://www.xn--wcv59z.com")
        assertEquals("过往当年", home.nickname)
        assertEquals(1, home.banners.size)
        val banner = home.banners.single()
        assertEquals("rwLxv", banner.id)
        assertEquals("The Odyssey", banner.name)
        assertEquals(listOf("剧情", "动作"), banner.genres)
        assertEquals("https://img.1234cdn.com/img/mv/rwLxv_i/1100.webp", banner.backdropUrl)

        val section = home.sections.single()
        assertEquals("最近更新的电影", section.title)
        assertEquals("mv", section.dir)
        assertEquals(2, section.items.size)
        val first = section.items[0]
        assertEquals("2026 / 印度 / 剧情 / 动作 / 冒险", first.metaText)
        assertEquals("8.5", first.scoreText)
        assertEquals("", first.statusText)
        assertEquals(listOf("4K"), first.qualityTags)
        assertEquals(24, first.magnetCount)
        assertEquals(125, first.panCount)
        assertEquals(7, first.playCount)
        assertEquals("https://img.1234cdn.com/img/mv/mpXex/384.webp", first.coverUrl)

        val second = section.items[1]
        assertEquals("2026 / 大陆 / 剧情 / 女性", second.metaText)
        assertEquals("7.5", second.scoreText)
        assertEquals("全30集", second.statusText)
    }

    @Test
    fun parsesListPageWithNumericStatusAndPagination() {
        val html = """
            _obj.header={"l":"mv","n":1,"u":{"n":"user","u":"1","t":1}};
            _obj.inlist={"g":[0,1,2,-5],"t":["A","B","C","D"],"a":[[2026,0,3],[2025,56,4],[2024,2,16],[2026,0,6]],"r":[1,2,3,4],"z":[0,0,0,0],"b":[1,1,1,1],"w":[0,0,0,0],"d":[7.2,0,0,6.1],"im":[0,6.6,5.5,0],"i":["id1","id2","id3","id4"],"q":[[],["4K"],[],[]],"ty":"tv","h2":0,"cg":1,"ht":"剧集"};
            _obj.page={"pages":50,"curr":1,"set":9};
        """.trimIndent()
        val page = HgemeApi.parseListHtml(html, "https://www.xn--wcv59z.com", "tv")
        assertEquals("tv", page.dir)
        assertEquals(1, page.page)
        assertEquals(50, page.totalPages)
        assertEquals(4, page.items.size)
        assertEquals("预告", page.items[0].statusText)
        assertEquals("更至5集", page.items[3].statusText)
        assertEquals("6.6", page.items[1].scoreText)
        assertEquals("5.5", page.items[2].scoreText)
        assertEquals("2025 / 加拿大 / 科幻", page.items[1].metaText)
        assertEquals("https://img.1234cdn.com/img/tv/id2/384.webp", page.items[1].coverUrl)
    }

    @Test
    fun parsesSearchResults() {
        val html = """
            _obj.header={"q":"奥德赛","l":"","u":{"n":"u","u":"1","t":1}};
            _obj.search={"q":"x","l":{"daoyan":["a","b"],"info":["英国 / 惊悚 / 恐怖","法国 / 传记"],"pf":{"db":{"s":[0,7.4,6.2],"r":[0,486,23]},"im":{"s":[5.4,6.6,0],"r":[468,6636,0]}},"title":["奥德赛","奥德赛"],"name":["Odyssey","L'odyssée"],"year":[2025,2016],"d":["mv","mv"],"i":["xjgw","bBAy"]}};
        """.trimIndent()
        val items = HgemeApi.parseSearchHtml(html, "https://www.xn--wcv59z.com")
        assertEquals(2, items.size)
        assertEquals("xjgw", items[0].id)
        assertEquals("5.4", items[0].scoreText)
        assertEquals("英国 / 惊悚 / 恐怖", items[0].metaText)
        assertEquals("2016", items[1].year)
        assertEquals("7.4", items[1].scoreText)
        assertEquals("mv", items[1].dir)
    }

    @Test
    fun parsesDetailWithHtmlStatusAndScores() {
        val html = """
            _obj.header={"l":"mv","u":{"n":"u","u":"1","t":1}};
            _obj.d={"title":"奥德赛","name":" The Odyssey","year":2026,"dir":"mv","status":"<span class=\"meta-tags\"><span class=\"meta-tag\">4K<\/span><span class=\"meta-tag\">原盘<\/span><\/span><span class=\"meta-sep\">·<\/span>更新于 今天","daoyan":["克里斯托弗·诺兰"],"bianju":["诺兰"],"zhuyan":["马特·达蒙","汤姆·霍兰德"],"leixing":["剧情","动作"],"diqu":["美国"],"yuyan":["英语"],"stime":"2026-08-14(美国)","times":"173分钟","pf":{"db":{"id":"1","s":"8.6","r":605754},"im":{"id":"tt1","s":"8.3","r":632547}},"summary":"改编自同名荷马史诗","id":"rwLxv","dname":"电影","wp_pans":["115网盘","迅雷网盘"]};
            _obj.cblist={"t":["推荐"],"u":["abc"]};
        """.trimIndent()
        val detail = HgemeApi.parseDetailHtml(html, "https://www.xn--wcv59z.com", "mv", "rwLxv")
        assertEquals("奥德赛", detail.title)
        assertEquals("The Odyssey", detail.name)
        assertEquals("2026", detail.year)
        assertEquals("电影", detail.dname)
        assertEquals("4K原盘·更新于今天", detail.statusText.replace(" ", ""))
        assertEquals(listOf("克里斯托弗·诺兰"), detail.directors)
        assertEquals(listOf("马特·达蒙", "汤姆·霍兰德"), detail.actors)
        assertEquals("8.6", detail.doubanScore)
        assertEquals("8.3", detail.imdbScore)
        assertEquals("173分钟", detail.duration)
        assertEquals(listOf("115网盘", "迅雷网盘"), detail.panTypes)
        assertEquals("https://img.1234cdn.com/img/mv/rwLxv/384.webp", detail.coverUrl)
    }

    @Test
    fun parsesDownloadMagnetsAndPans() {
        val json = """
            {"code":"200","downlist":{"type":{"a":["4K","1080P"],"b":["i12","i6"]},"hex":"HEX","list":{
              "m":["hash1","hash2"],"t":["奥德赛 4K 原盘","奥德赛 1080P"],"z":[1,0],"s":["82.59G","12.5G"],
              "e":[19,5],"d":[3,1],"c":[2,0],"p":["i12","i6"],"u":["u1","u2"],"j":["0","1"],"k":["0","1"],"n":["今天","昨天"]
            }},"panlist":{
              "id":["p1","p2"],"name":["网盘资源A","网盘资源B"],"p":["abcd",""],"url":["https://pan.xunlei.com/s/a?pwd=abcd",""],
              "type":["0","1"],"user":["用户A","用户B"],"gid":["2","6"],"uid":["u","u"],"time":["今天","昨天"],"e":["0","0"],"heart":["0","0"],"tname":["迅雷网盘","夸克网盘"]
            },"playlist":[{"i":"NOO9ej","t":"暴风线路(1)","list":["第1集","第2集"]}]}
        """.trimIndent()
        val data = HgemeApi.parseDownloadJson(json)
        assertEquals(2, data.magnets.size)
        val m0 = data.magnets[0]
        assertEquals("hash1", m0.hash)
        assertEquals("u1", m0.resourceId)
        assertEquals("82.59GB", m0.sizeText)
        assertEquals("简体", m0.subtitleLabel)
        assertEquals("4K", m0.qualityLabel)
        assertEquals("i12", m0.qualityKey)
        assertEquals(19, m0.seeds)
        assertEquals(3, m0.peers)
        assertEquals(2, m0.completed)
        assertFalse(m0.isSpam)
        assertFalse(m0.isFolder)
        assertTrue(data.magnets[1].isSpam)
        assertTrue(data.magnets[1].isFolder)
        assertEquals(listOf("4K", "1080P"), data.qualityChoices.map { it.label })
        assertEquals(listOf(1, 1), data.qualityChoices.map { it.count })

        assertEquals(1, data.pans.size)
        val pan = data.pans.single()
        assertEquals("p1", pan.id)
        assertEquals("迅雷网盘", pan.panName)
        assertEquals("abcd", pan.password)
        assertEquals("用户A", pan.user)
    }

    @Test
    fun parsesMagnetEndpointResponses() {
        assertEquals("magnet:?xt=urn:btih:abcdef", HgemeApi.parseMagnetJson("""{"code":200,"hash":"abcdef"}"""))
        assertEquals("magnet:?xt=urn:btih:abc&dn=t", HgemeApi.parseMagnetJson("""{"code":"200","magnet":"magnet:?xt=urn:btih:abc&dn=t"}"""))
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.parseMagnetJson("""{"code":401,"msg":"请先登录"}""")
        }
    }

    @Test
    fun parsesMoreListJson() {
        val json = """{"g":["",""],"t":["A","B"],"a":[[2026,0,3],[2026,2,6]],"r":[1,2],"z":[0,0],"b":[0,1],"w":[0,0],"d":[7.0,8.0],"im":[0,0],"i":["x1","x2"],"q":[[],["4K"]],"ty":"mv","h2":0,"cg":1,"ht":"更多"}"""
        val section = HgemeApi.parseMoreJson(json, "mv")
        assertEquals(2, section.items.size)
        assertEquals("8", section.items[1].scoreText)
        assertEquals("剧情", section.items[0].metaText.substringAfterLast(" / "))
    }

    @Test
    fun requiresLoginAndRejectsChallengePages() {
        val challenge = """<html><title>浏览器安全验证</title><script>window.powChallengeId="x";</script></html>"""
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.parseHomeHtml(challenge, "https://www.xn--wcv59z.com")
        }
        val loggedOut = """_obj.header={"q":"","t":"","ty":"","l":"home","n":1};_obj.inlist=[];"""
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.parseHomeHtml(loggedOut, "https://www.xn--wcv59z.com")
        }
        val missingHeader = """<html><body>no data</body></html>"""
        assertThrows(Exception::class.java) {
            HgemeApi.parseHomeHtml(missingHeader, "https://www.xn--wcv59z.com")
        }
        val data = HgemeApi.parseDownloadJson("""{"code":200,"downlist":{"type":{"a":[],"b":[]},"list":{"m":[],"t":[]}},"panlist":{"id":[],"name":[]},"playlist":[]}""")
        assertTrue(data.magnets.isEmpty())
        assertNull(data.qualityChoices.firstOrNull { it.key.isBlank() })
    }

    @Test
    fun extractsOriginProperlyAndAllowsBenignText() {
        assertEquals("https://www.xn--kivn76b41nnhi.com", HgemeApi.originOf("https://www.xn--kivn76b41nnhi.com/mv/123?a=1"))
        assertEquals("http://127.0.0.1:8080", HgemeApi.originOf("http://127.0.0.1:8080/path"))
        assertEquals("", HgemeApi.originOf("javascript:alert(1)"))

        val loggedInWithHint = """<html><title>挂了</title><p>若遇安全验证请刷新</p><script>_obj.header={"l":"home","u":{"n":"ok","u":"1","t":1}};_obj.inlist=[];</script></html>"""
        val home = HgemeApi.parseHomeHtml(loggedInWithHint, "https://www.xn--kivn76b41nnhi.com")
        assertEquals("ok", home.nickname)

        val realPow = """<html><head><title>浏览器安全验证</title><script src="/static/cache/js/pow.core-x.js"></script></head><body><div class="verify-card"></div></body></html>"""
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.ensureNotChallenge(realPow)
        }
    }

    @Test
    fun sortsSpeedTestNodesByReachabilityThenLatency() {
        val nodes = listOf(
            "A" to "https://a.example/",
            "B" to "https://b.example/",
            "C" to "https://c.example/",
            "D" to "https://d.example/",
        )
        val results = mapOf(
            "https://a.example/" to HgemePingResult(error = "超时"),
            "https://b.example/" to HgemePingResult(latencyMs = 420),
            "https://d.example/" to HgemePingResult(latencyMs = 180),
        )
        val sorted = sortHgemeSpeedNodes(nodes, results)
        assertEquals(listOf("D", "B", "C", "A"), sorted.map { it.first })
    }

    @Test
    fun parsesLiveWindowObjSnapshotAndAvoidsPowFalsePositive() {
        val snap = """
            {
              "path": "/",
              "header": {"l": "home", "u": {"n": "测试号", "u": "100", "t": 1}},
              "banner": {"t": ["奥德赛"], "n": ["Odyssey"], "i": ["rwLxv"], "y": ["mv"], "j": ["简介"], "d": ["美国"], "c": ["电影"], "l": [["剧情"]]},
              "inlist": [{"g": ["高清"], "t": ["电影A"], "a": [[2026, 0, 3]], "r": [1], "z": [0], "b": [2], "w": [1], "d": [8.1], "im": [7.5], "i": ["m1"], "q": [["4K"]], "ty": "mv", "ht": "最近更新"}]
            }
        """.trimIndent()
        val home = HgemeApi.parseLiveHomeSnapshotJson(snap)
        assertEquals("测试号", home.nickname)
        assertEquals(1, home.banners.size)
        assertEquals("电影A", home.sections.single().items.single().title)

        val loggedOutSnap = """{"path":"/user/login","header":{"l":"login","u":null},"banner":null,"inlist":null}"""
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.parseLiveHomeSnapshotJson(loggedOutSnap)
        }

        val guestHomeWithContent = """
            {
              "path": "/",
              "header": {"l": "home", "u": null},
              "banner": null,
              "inlist": [{"g": ["高清"], "t": ["电影B"], "a": [[2026, 0, 3]], "r": [1], "z": [0], "b": [2], "w": [1], "d": [7.9], "im": [7.2], "i": ["m2"], "q": [["4K"]], "ty": "mv", "ht": "最近更新的电影"}]
            }
        """.trimIndent()
        val guestHome = HgemeApi.parseLiveHomeSnapshotJson(guestHomeWithContent)
        assertEquals("", guestHome.nickname)
        assertEquals("电影B", guestHome.sections.single().items.single().title)

        val emptyHomeWithNullUser = """{"path":"/","header":{"l":"home","u":null},"banner":null,"inlist":[]}"""
        assertThrows(HgemeAuthRequiredException::class.java) {
            HgemeApi.parseLiveHomeSnapshotJson(emptyHomeWithNullUser)
        }

        val loggedInMentioningPow = """<html><head><script src="/js/powSolve.js"></script></head><script>_obj.header={"l":"home","u":{"n":"ok","u":"1"}};_obj.inlist=[];</script></html>"""
        assertEquals("ok", HgemeApi.parseHomeHtml(loggedInMentioningPow, "https://www.xn--wcv59z.com").nickname)
    }

    @Test
    fun buildsFilteredAndPaginatedListUrls() {
        assertEquals("https://www.hgeme.net/mv", HgemeApi.buildListUrl("https://www.hgeme.net/", "mv"))
        assertEquals(
            "https://www.hgeme.net/mv?sort=score&res=%E7%A3%81%E5%8A%9B&quality=4K&page=3",
            HgemeApi.buildListUrl("https://www.hgeme.net", "mv", page = 3, sort = "score", res = "磁力", quality = "4K"),
        )
        assertEquals(
            "https://www.hgeme.net/tv?sort=bt",
            HgemeApi.buildListUrl("https://www.hgeme.net", "tv", page = 1, sort = "bt"),
        )
        assertFalse(HgemeApi.SORT_OPTIONS.any { it.value == "zx" })
        assertFalse(HgemeApi.RES_FILTER_OPTIONS.any { it.value == "在线" })
    }
}
