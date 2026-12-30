package com.cloud123.app.data.baidu

import com.cloud123.app.auth.BaiduAuthRepository
import com.cloud123.app.auth.buildTokenExportJson
import com.cloud123.app.auth.parseTokenImportPayload
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.BaiduCredential
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.data.ShareExport
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.isShareRecordFolder
import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.model.PanFile
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.net.InetSocketAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaiduBackendTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun obj(raw: String): JsonObject = json.parseToJsonElement(raw) as JsonObject

    @Test
    fun `credential parses full cookie header, multiline and bare bduss`() {
        val full = BaiduCredential.fromCookieString("Cookie: BAIDUID=abc123:FG=1; BDUSS=my_bduss_value_12345; STOKEN=my_stoken_999")
        assertNotNull(full)
        assertEquals("my_bduss_value_12345", full!!.bduss)
        assertEquals("my_stoken_999", full.stoken)
        assertEquals("abc123:FG=1", full.baiduid)
        assertTrue(full.toCookieHeader(mapOf("BDCLND" to "rand_key")).contains("BDCLND=rand_key"))

        val multiline = BaiduCredential.fromCookieString("BDUSS=line_bduss\nSTOKEN=line_stoken")
        assertNotNull(multiline)
        assertEquals("line_bduss", multiline!!.bduss)
        assertEquals("line_stoken", multiline.stoken)

        val bare = BaiduCredential.fromCookieString("A1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q7R8")
        assertNotNull(bare)
        assertEquals("A1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q7R8", bare!!.bduss)
        assertEquals("", bare.stoken)

        assertNull(BaiduCredential.fromCookieString("STOKEN=only_stoken_no_bduss"))
        assertNull(BaiduCredential.fromCookieString("short"))
    }

    @Test
    fun `share key normalization and api surl handling`() {
        assertEquals("1abcDEF", BaiduConfig.normalizeShareKey("abcDEF"))
        assertEquals("1abcDEF", BaiduConfig.normalizeShareKey("1abcDEF"))
        assertEquals("abcDEF", BaiduConfig.toApiSurl("1abcDEF"))
        assertEquals("abcDEF", BaiduConfig.toApiSurl("abcDEF"))
        assertEquals("https://pan.baidu.com/s/1abcDEF", BaiduConfig.sharePageUrl("abcDEF"))
    }

    @Test
    fun `http helpers strip jsonp, extract bdstoken and parse set-cookie`() {
        assertEquals("""{"errno":0}""", BaiduHttpClient.stripJsonp("""bd__cbs__abc({"errno":0})"""))
        assertEquals("""{"errno":1}""", BaiduHttpClient.stripJsonp("""{"errno":1}"""))
        assertEquals(
            "abcdef1234567890abcdef1234567890",
            BaiduHttpClient.extractBdsTokenFromHtml("""var x = {"bdstoken":"abcdef1234567890abcdef1234567890"};"""),
        )
        val cookies = BaiduHttpClient.parseCookiesFromSetCookieHeaders(
            listOf(
                "BDUSS=val1; Path=/; Domain=.baidu.com; HttpOnly",
                "STOKEN=val2; Path=/",
                "PTOKEN=deleted; Max-Age=0",
            ),
        )
        assertEquals("val1", cookies["BDUSS"])
        assertEquals("val2", cookies["STOKEN"])
        assertFalse("PTOKEN" in cookies)
        assertTrue(BaiduHttpClient().isBaiduUrl("https://d11.baidupcs.com/file/123"))
    }

    @Test
    fun `qr init normalizes imgurl scheme`() {
        val init = BaiduAuthRepository.parseQrInit(
            obj("""{"imgurl":"passport.baidu.com/v2/api/qrcode?sign=sig123","sign":"sig123","errno":0}"""),
            gid = "GID-1",
        )
        assertEquals("sig123", init.sign)
        assertEquals("https://passport.baidu.com/v2/api/qrcode?sign=sig123", init.imgUrl)
    }

    @Test
    fun `path helpers and validCloudFileId enforce baidu path rules`() {
        assertEquals("/", BaiduMappers.normalizeDirPath("0"))
        assertEquals("/", BaiduMappers.normalizeDirPath(""))
        assertEquals("/电影/动画", BaiduMappers.normalizeDirPath("/电影//动画/"))
        assertEquals("0", BaiduMappers.parentDirOf("/电影"))
        assertEquals("/电影", BaiduMappers.parentDirOf("/电影/柯南.mkv"))
        assertEquals("/电影/柯南.mkv", BaiduMappers.joinPath("/电影", "柯南.mkv"))
        assertEquals("/电影", BaiduMappers.joinPath("0", "电影"))

        assertTrue(validCloudFileId("0", CloudProvider.BAIDU, rootAllowed = true))
        assertTrue(validCloudFileId("/", CloudProvider.BAIDU, rootAllowed = true))
        assertFalse(validCloudFileId("0", CloudProvider.BAIDU, rootAllowed = false))
        assertTrue(validCloudFileId("/电影/柯南.mkv", CloudProvider.BAIDU))
        assertTrue(validCloudFileId("987654321", CloudProvider.BAIDU))
        assertFalse(validCloudFileId("/电影/../secret", CloudProvider.BAIDU))
        assertFalse(validCloudFileId("""/电影\bad""", CloudProvider.BAIDU))
    }

    @Test
    fun `mappers convert file, trash, profile, share record and shared link item`() {
        val file = BaiduMappers.toPanFile(
            obj(
                """{
                    "fs_id": 123456789012,
                    "path": "/电影/名侦探柯南.mkv",
                    "server_filename": "名侦探柯南.mkv",
                    "isdir": 0,
                    "size": 2147483648,
                    "server_mtime": 1735000000,
                    "server_ctime": 1734000000,
                    "md5": "0123456789abcdef0123456789abcdef",
                    "thumbs": {"url3": "https://img.example/thumb.jpg"}
                }""",
            ),
        )
        assertNotNull(file)
        assertEquals("/电影/名侦探柯南.mkv", file!!.id)
        assertEquals("/电影", file.parentId)
        assertEquals("123456789012", file.s3KeyFlag)
        assertEquals("0123456789abcdef0123456789abcdef", file.etag)
        assertEquals("https://img.example/thumb.jpg", file.thumbnail)
        assertFalse(file.isFolder)

        val trash = BaiduMappers.toTrashFile(
            obj("""{"fs_id": 555666, "path": "/旧目录/测试", "server_filename": "测试", "isdir": 1, "delete_time": 1735100000}"""),
        )
        assertNotNull(trash)
        assertEquals("555666", trash!!.id)
        assertTrue(trash.isFolder)
        assertTrue(trash.trashed)

        val profile = BaiduMappers.toUserProfile(
            obj("""{"uk": 99887766, "netdisk_name": "测试用户", "vip_type": 2, "avatar_url": "https://img.example/a.png"}"""),
            obj("""{"total": 5497558138880, "used": 107374182400}"""),
        )
        assertEquals(CloudProvider.BAIDU, profile.provider)
        assertEquals("99887766", profile.stableUid)
        assertEquals("超级会员", profile.vipLabel)
        assertTrue(profile.isVip)
        assertEquals(5497558138880L, profile.spaceTotal)

        val folderShare = BaiduMappers.toShareRecord(
            obj(
                """{
                    "shareId": 889900,
                    "typicalPath": "/[名侦探柯南].Conan.1996.2Audio",
                    "typicalCategory": -1,
                    "shortlink": "https://pan.baidu.com/s/1abcXYZ",
                    "passwd": "a1b2",
                    "ctime": 1735000000,
                    "expiredType": 0,
                    "status": 0,
                    "fsIds": [1001]
                }""",
            ),
        )
        assertNotNull(folderShare)
        assertTrue(isShareRecordFolder(folderShare!!))
        assertEquals("1abcXYZ", folderShare.shareKey)
        assertEquals("a1b2", folderShare.sharePwd)

        val fileShare = BaiduMappers.toShareRecord(
            obj(
                """{
                    "shareId": 889901,
                    "typicalPath": "/电影/预告片.mkv",
                    "typicalCategory": 1,
                    "shortlink": "https://pan.baidu.com/s/1defXYZ",
                    "passwd": "c3d4",
                    "ctime": 1735000000,
                    "expiredType": 7,
                    "status": 0,
                    "fsIds": [1002]
                }""",
            ),
        )
        assertNotNull(fileShare)
        assertFalse(isShareRecordFolder(fileShare!!))

        val sentinelShare = BaiduMappers.toShareRecord(
            obj(
                """{
                    "shareId": 889902,
                    "title": 0,
                    "name": "0",
                    "typicalPath": "/资料/归档包.zip",
                    "typicalCategory": 6,
                    "shortlink": "https://pan.baidu.com/s/1ghiXYZ",
                    "passwd": "0",
                    "ctime": 1735000000,
                    "expiredType": -1,
                    "status": 0,
                    "fsIds": [1003]
                }""",
            ),
        )
        assertNotNull(sentinelShare)
        assertEquals("归档包.zip", sentinelShare!!.shareName)
        assertEquals("", sentinelShare.sharePwd)
        assertTrue(sentinelShare.expired)

        val permanentActive = BaiduMappers.toShareRecord(
            obj(
                """{
                    "shareId": 889903,
                    "name": 0,
                    "typicalPath": "/文档/永久分享",
                    "typicalCategory": -1,
                    "shortlink": "https://pan.baidu.com/s/1jklXYZ",
                    "ctime": 1735000000,
                    "expiredType": 1,
                    "expiredTime": 0,
                    "status": 0,
                    "fsIds": [1004]
                }""",
            ),
        )
        assertNotNull(permanentActive)
        assertEquals("永久分享", permanentActive!!.shareName)
        assertFalse(permanentActive.expired)
        assertEquals("2099-12-31", permanentActive.expiration)

        val deletedShare = BaiduMappers.toShareRecord(
            obj(
                """{
                    "shareId": 889904,
                    "name": 0,
                    "typicalPath": "/分享的文件已被删除",
                    "typicalCategory": -1,
                    "ctime": 1735000000,
                    "expiredType": 1,
                    "status": 0,
                    "fsIds": [1005]
                }""",
            ),
        )
        assertNotNull(deletedShare)
        assertTrue(deletedShare!!.expired)
    }

    @Test
    fun `baidu share cancel sends shareid_list form parameter`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        var capturedQuery = ""
        var capturedBody = ""
        server.createContext("/share/cancel") { ex ->
            capturedQuery = ex.requestURI.rawQuery.orEmpty()
            capturedBody = ex.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val bytes = """{"errno":0}""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/gettemplatevariable") { ex ->
            val bytes = """{"errno":0,"result":{"bdstoken":"test_token_1234567890"}}""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val http = BaiduHttpClient().apply {
                credentialProvider = { BaiduCredential(bduss = "bduss_test_1234567890", stoken = "stoken_test") }
            }
            runBlocking {
                // 直接验证 cancel 表单协议字段名与 JSON 数组格式
                val form = BaiduShareBackend.buildCancelForm("889900")
                http.postForm(
                    url = "http://127.0.0.1:$port/share/cancel",
                    query = mapOf("channel" to "chunlei", "web" to "1", "app_id" to BaiduConfig.APP_ID, "clienttype" to "0"),
                    form = form,
                )
            }
            assertTrue(capturedQuery.contains("channel=chunlei"))
            assertTrue(java.net.URLDecoder.decode(capturedBody, "UTF-8").contains("shareid_list=[889900]"))
            assertFalse(capturedBody.contains("filelist"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `locate download urls prefer https and streaming fallbacks only apply to videos`() {
        val urls = BaiduFileBackend.extractLocateDownloadUrls(
            obj(
                """{
                    "urls": [
                        {"url": "http://d1.baidupcs.com/file/aaa"},
                        {"url": "https://d2.baidupcs.com/file/aaa"}
                    ]
                }""",
            ),
        )
        assertEquals("https://d2.baidupcs.com/file/aaa", urls.first())
        assertTrue("https://d1.baidupcs.com/file/aaa" in urls)

        val backend = BaiduFileBackend(BaiduHttpClient())
        val videoFile = PanFile(
            id = "/视频/My Demo 01.mkv", name = "My Demo 01.mkv", isFolder = false, size = 100, downloadSize = 100,
            modifiedAt = 0, createdAt = 0, isSystem = false, parentId = "/视频", etag = "", s3KeyFlag = "1",
            downloadUrl = "", thumbnail = "", directLink = 0, liveSize = 0, liveLink = "",
        )
        val docFile = videoFile.copy(id = "/文档/a.pdf", name = "a.pdf")
        val streamingUrls = backend.videoStreamingFallbackUrls(videoFile)
        assertEquals(3, streamingUrls.size)
        assertTrue(streamingUrls.first().contains("M3U8_AUTO_1080"))
        assertTrue(streamingUrls.first().contains("My%20Demo%2001.mkv"))
        assertFalse(streamingUrls.first().contains("My+Demo+01.mkv"))
        assertTrue(backend.videoStreamingFallbackUrls(docFile).isEmpty())

        val http = BaiduHttpClient().apply {
            credentialProvider = { BaiduCredential(bduss = "bduss_test_1234567890", stoken = "stoken_test") }
        }
        assertEquals(BaiduConfig.DOWNLOAD_USER_AGENT, http.downloadHeaders()["User-Agent"])
        assertEquals(BaiduConfig.USER_AGENT, http.downloadHeaders(forStreaming = true)["User-Agent"])
        assertEquals(BaiduConfig.PAN_USER_AGENT, http.downloadHeaders(userAgentOverride = BaiduConfig.PAN_USER_AGENT)["User-Agent"])
    }

    @Test
    fun `shared link parser detects baidu urls without colliding with 123`() {
        val text1 = "通过网盘分享的文件：测试合集\n链接: https://pan.baidu.com/s/1AbCdEfGh123456?pwd=9k2m 提取码: 9k2m"
        assertEquals(CloudProvider.BAIDU, detectSharedLinkProvider(text1))
        val parsed1 = parseSharedLink(text1)
        assertNotNull(parsed1)
        assertEquals("1AbCdEfGh123456", parsed1!!.shareKey)
        assertEquals("9k2m", parsed1.sharePwd)
        assertNull(parseSharedLinkForProvider(text1, CloudProvider.CLOUD123))

        val text2 = "链接：https://pan.baidu.com/wap/init?surl=XyZ98765 提取码：a8b9"
        assertEquals(CloudProvider.BAIDU, detectSharedLinkProvider(text2))
        val parsed2 = parseSharedLinkForProvider(text2, CloudProvider.BAIDU)
        assertNotNull(parsed2)
        assertEquals("1XyZ98765", parsed2!!.shareKey)
        assertEquals("a8b9", parsed2.sharePwd)

        val htmlMeta = BaiduSharedLinkBackend.parseShareHtmlMeta(
            """{"shareid":123456,"uk":654321,"title":"测试分享","uname":"张三","photo":"https:\/\/img.example\/p.jpg"}""",
        )
        assertEquals("123456", htmlMeta.shareId)
        assertEquals("654321", htmlMeta.uk)
        assertEquals("测试分享", htmlMeta.title)
        assertEquals("https://img.example/p.jpg", htmlMeta.sharerAvatar)
    }

    @Test
    fun `token manager parses and exports baidu cookies and offline backend rejects cleanly`() {
        val parsedRaw = parseTokenImportPayload("BDUSS=abc1234567890; STOKEN=def456")
        assertEquals(CloudProvider.BAIDU, parsedRaw.providerHint)
        assertNull(parsedRaw.expiresAtMillis)

        val exported = buildTokenExportJson(
            provider = CloudProvider.BAIDU,
            accessToken = "BDUSS=abc1234567890; STOKEN=def456",
            expiresAtMillis = Long.MAX_VALUE / 2,
        )
        assertTrue(exported.contains(""""provider": "baidu""""))
        assertTrue(exported.contains(""""cookie":"""))
        assertFalse(exported.contains("expires_at"))

        assertEquals("baidu_my_shares.csv", ShareExport.fileNameFor(CloudProvider.BAIDU))

        val offline = BaiduOfflineBackend()
        runBlocking {
            assertTrue(offline.listAll().isEmpty())
            val err = runCatching { offline.resolve("magnet:?xt=urn:btih:1234567890123456789012345678901234567890") }.exceptionOrNull()
            assertTrue(err is ApiException)
            assertTrue(err!!.message!!.contains("不支持离线下载"))
        }
    }

    @Test
    fun `isBaiduUrl rejects spoofed domains and query substrings`() {
        val http = BaiduHttpClient()
        assertTrue(http.isBaiduUrl("https://pan.baidu.com/api/list"))
        assertTrue(http.isBaiduUrl("https://d1.baidupcs.com/file/abc"))
        assertTrue(http.isBaiduUrl("https://yun.baidu.com/s/123"))
        assertFalse(http.isBaiduUrl("https://evil.com/?next=pan.baidu.com"))
        assertFalse(http.isBaiduUrl("https://pan.baidu.com.evil.com/api/list"))
        assertFalse(http.isBaiduUrl("https://notpan.baidu.com/api/list"))
        assertFalse(http.isBaiduUrl("not-a-url"))
    }

    @Test
    fun `formatIdListJson and checkInfoErrors handle edge cases safely`() {
        assertEquals(
            """[12345,"0123","a\"b"]""",
            BaiduFileBackend.formatIdListJson(listOf("", "  ", "12345", "0123", """a"b""")),
        )
        // 全部成功不应抛出
        BaiduFileBackend.checkInfoErrors(obj("""{"errno":0,"info":[{"errno":0,"path":"/ok"}]}"""), "移动")
        // 存在单项 errno 非 0 必须抛出 ApiException
        val err = runCatching {
            BaiduFileBackend.checkInfoErrors(
                obj("""{"errno":0,"info":[{"errno":0,"path":"/ok"},{"errno":-8,"path":"/dup"}]}"""),
                "移动",
            )
        }.exceptionOrNull()
        assertTrue(err is ApiException)
        assertTrue(err!!.message!!.contains("/dup"))
        assertTrue(err.message!!.contains("-8"))
    }

    @Test
    fun `activeOwnerKey isolates accounts without leaking raw bduss`() {
        val http = BaiduHttpClient()
        val secretA = "SECRET_BDUSS_VALUE_ACCOUNT_A_123456"
        val secretB = "SECRET_BDUSS_VALUE_ACCOUNT_B_654321"
        http.credentialProvider = { BaiduCredential(bduss = secretA) }
        val keyA = http.activeOwnerKey()
        http.credentialProvider = { BaiduCredential(bduss = secretB) }
        val keyB = http.activeOwnerKey()
        assertTrue(keyA.isNotBlank() && keyB.isNotBlank())
        assertTrue(keyA != keyB)
        assertFalse(keyA.contains("SECRET"))
        http.credentialProvider = { null }
        assertEquals("", http.activeOwnerKey())
    }

    @Test
    fun `http errno 110 and 111 and credentialOverride never expire active session`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        var responseBody = """{"errno":110,"errmsg":"too frequent"}"""
        server.createContext("/test") { ex ->
            val bytes = responseBody.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val activeCred = BaiduCredential(bduss = "active_bduss_1234567890")
            val overrideCred = BaiduCredential(bduss = "override_bduss_9876543210")
            val expiredCookies = mutableListOf<String>()
            val http = BaiduHttpClient().apply {
                credentialProvider = { activeCred }
                onSessionExpired = { expiredCookies += it }
            }
            runBlocking {
                // 110 不触发掉登录
                responseBody = """{"errno":110,"errmsg":"too frequent"}"""
                val e110 = runCatching { http.getJson("http://127.0.0.1:$port/test") }.exceptionOrNull()
                assertTrue(e110 is ApiException && e110 !is AuthExpiredException)
                assertTrue(expiredCookies.isEmpty())

                // 111 不触发掉登录
                responseBody = """{"errno":111}"""
                val e111 = runCatching { http.getJson("http://127.0.0.1:$port/test") }.exceptionOrNull()
                assertTrue(e111 is ApiException && e111 !is AuthExpiredException)
                assertTrue(expiredCookies.isEmpty())

                // credentialOverride 收到 -6 不触发当前会话失效回调
                responseBody = """{"errno":-6}"""
                val eOverride = runCatching {
                    http.getJson("http://127.0.0.1:$port/test", credentialOverride = overrideCred)
                }.exceptionOrNull()
                assertTrue(eOverride is ApiException && eOverride !is AuthExpiredException)
                assertTrue(expiredCookies.isEmpty())

                // 真实当前会话收到 -6 时，传递精准的 Cookie 给回调并抛 AuthExpiredException
                val eActive = runCatching { http.getJson("http://127.0.0.1:$port/test") }.exceptionOrNull()
                assertTrue(eActive is AuthExpiredException)
                assertEquals(listOf(activeCred.toCookieHeader()), expiredCookies)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `baidu quota query includes web params and falls back to pcs quota schema`() {
        val query = BaiduUserBackend.buildWebQuotaQuery("bds_token_123")
        assertEquals("1", query["checkfree"])
        assertEquals("1", query["checkexpire"])
        assertEquals("chunlei", query["channel"])
        assertEquals("1", query["web"])
        assertEquals(BaiduConfig.APP_ID, query["app_id"])
        assertEquals("0", query["clienttype"])
        assertEquals("bds_token_123", query["bdstoken"])

        val pcsProfile = BaiduMappers.toUserProfile(
            obj("""{"uk": 1001, "netdisk_name": "测试", "vip_type": 2}"""),
            obj("""{"quota": 5497558138880, "used": 2199023255552}"""),
        )
        assertEquals(5497558138880L, pcsProfile.spaceTotal)
        assertEquals(2199023255552L, pcsProfile.spaceUsed)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        var webCalls = 0
        var pcsCalls = 0
        var pcsStatus = 200
        var pcsBody = """{"quota":5497558138880,"used":1099511627776,"request_id":1}"""
        var capturedPcsQuery = ""
        var capturedWebQuery = ""
        server.createContext("/api/quota") { ex ->
            webCalls++
            capturedWebQuery = ex.requestURI.rawQuery.orEmpty()
            val bytes = """{"errno":0,"total":10995116277760,"used":3298534883328}""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/rest/2.0/pcs/quota") { ex ->
            pcsCalls++
            capturedPcsQuery = ex.requestURI.rawQuery.orEmpty()
            val bytes = pcsBody.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(pcsStatus, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val http = BaiduHttpClient().apply {
                credentialProvider = { BaiduCredential(bduss = "bduss_quota_fallback_123456", stoken = "stoken_test") }
            }
            val backend = BaiduUserBackend(
                http = http,
                webQuotaUrl = "http://127.0.0.1:$port/api/quota",
                pcsQuotaUrl = "http://127.0.0.1:$port/rest/2.0/pcs/quota",
                bdsTokenProvider = { "mock_bds_token" },
            )
            // 1) 首选 PCS app_id=266719 一次命中，不触发冗余 Web 请求
            val primary = runBlocking { backend.fetchQuota() }
            assertNotNull(primary)
            assertEquals(1, pcsCalls)
            assertEquals(0, webCalls)
            assertTrue(capturedPcsQuery.contains("method=info"))
            assertTrue(capturedPcsQuery.contains("app_id=266719"))
            assertEquals(5497558138880L, BaiduMappers.extractQuotaTotal(primary!!))
            assertEquals(1099511627776L, BaiduMappers.extractQuotaUsed(primary))

            // 2) PCS 不可用时自动回退到带完整参数的 Web /api/quota
            pcsStatus = 400
            pcsBody = """{"error_code":31023,"error_msg":"param error"}"""
            val fallback = runBlocking { backend.fetchQuota() }
            assertNotNull(fallback)
            assertEquals(2, pcsCalls)
            assertEquals(1, webCalls)
            assertTrue(capturedWebQuery.contains("channel=chunlei"))
            assertTrue(capturedWebQuery.contains("bdstoken=mock_bds_token"))
            assertEquals(10995116277760L, BaiduMappers.extractQuotaTotal(fallback!!))
            assertEquals(3298534883328L, BaiduMappers.extractQuotaUsed(fallback))
        } finally {
            server.stop(0)
        }
    }
}
