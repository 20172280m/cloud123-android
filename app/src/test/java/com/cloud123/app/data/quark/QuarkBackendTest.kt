package com.cloud123.app.data.quark

import com.cloud123.app.auth.AuthState
import com.cloud123.app.auth.QuarkAuthRepository
import com.cloud123.app.auth.QuarkSessionPersistence
import com.cloud123.app.auth.QuarkStoredSession
import com.cloud123.app.auth.buildTokenExportJson
import com.cloud123.app.auth.parseTokenImportPayload
import com.cloud123.app.core.AccountStorageKeys
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.core.QuarkCredential
import com.cloud123.app.core.Session
import com.cloud123.app.core.VerifiedAccountBinding
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.data.ShareExport
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.pikpak.PikPakFileBackend
import com.cloud123.app.data.remote.QuarkHttpClient
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress

class QuarkBackendTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun obj(raw: String): JsonObject = json.parseToJsonElement(raw) as JsonObject

    @Test
    fun `credential parses pus puus cookies and merges set-cookie refresh`() {
        val full = QuarkCredential.fromCookieString("Cookie: __kps=kps1; __pus=pus_abc; __puus=puus_old; __uid=12345")
        assertNotNull(full)
        assertTrue(full!!.isValid)
        assertEquals("pus_abc", full.pus)
        assertEquals("puus_old", full.puus)
        assertTrue(full.toCookieHeader().contains("__kps=kps1"))

        val refreshed = full.mergeSetCookies(
            listOf(
                "__puus=puus_new; Path=/; Domain=.quark.cn; HttpOnly",
                "ctoken=ct_999; Path=/",
                "expired_key=deleted; Max-Age=0",
            ),
        )
        assertEquals("pus_abc", refreshed.pus)
        assertEquals("puus_new", refreshed.puus)
        assertTrue(refreshed.toCookieHeader().contains("ctoken=ct_999"))
        assertFalse(refreshed.toCookieHeader().contains("expired_key"))

        val puusOnly = QuarkCredential.fromCookieString("__puus=only_puus_token")
        assertNotNull(puusOnly)
        assertTrue(puusOnly!!.isValid)

        assertNull(QuarkCredential.fromCookieString("foo=bar; baz=qux"))
        assertNull(QuarkCredential.fromCookieString("   "))
    }

    @Test
    fun `provider enum ordinal storage keys bindings and share export stay isolated`() {
        assertEquals(5, CloudProvider.QUARK.ordinal)
        assertEquals(CloudProvider.QUARK, CloudProvider.fromId("quark"))
        assertEquals("quark_my_shares.csv", ShareExport.fileNameFor(CloudProvider.QUARK))

        val quarkNs = AccountStorageKeys.namespace(CloudProvider.QUARK, "u9988")
        val baiduNs = AccountStorageKeys.namespace(CloudProvider.BAIDU, "u9988")
        assertNotEquals(quarkNs, baiduNs)

        val now = System.currentTimeMillis()
        val session = Session(token = "__pus=abc; __puus=def", expiresAt = now + 3600_000L, loginUuid = "uuid-q1")
        val binding = VerifiedAccountBinding.verified(CloudProvider.QUARK, session, "u9988", now)
        assertTrue(binding.matches(session, now + 1000L))
        assertFalse(binding.matches(session.copy(token = "__pus=xyz"), now + 1000L))

        assertTrue(validCloudFileId("0", CloudProvider.QUARK, rootAllowed = true))
        assertFalse(validCloudFileId("0", CloudProvider.QUARK, rootAllowed = false))
        assertTrue(validCloudFileId("6c8a2f4b109d4a7c8b2f", CloudProvider.QUARK))
        assertFalse(validCloudFileId("bad/id", CloudProvider.QUARK))
        assertFalse(validCloudFileId("..", CloudProvider.QUARK))
        assertFalse(validCloudFileId("*", CloudProvider.QUARK))

        assertFalse(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.QUARK, pikpakLoggedIn = true, etag = "0123456789abcdef0123456789abcdef01234567", fileId = "fid1"))
    }

    @Test
    fun `share link parser detects quark links with query pwd and chinese passcode`() {
        val text1 = "我用夸克网盘分享了「测试合集」，点击链接即可保存。链接：https://pan.quark.cn/s/9a8b7c6d5e4f?pwd=xy12"
        assertEquals(CloudProvider.QUARK, detectSharedLinkProvider(text1))
        val ref1 = parseSharedLink(text1)
        assertNotNull(ref1)
        assertEquals("9a8b7c6d5e4f", ref1!!.shareKey)
        assertEquals("xy12", ref1.sharePwd)

        val text2 = "链接：https://pan.quark.cn/s/AbCd1234EfGh 提取码：7k8m"
        val ref2 = parseSharedLinkForProvider(text2, CloudProvider.QUARK)
        assertNotNull(ref2)
        assertEquals("AbCd1234EfGh", ref2!!.shareKey)
        assertEquals("7k8m", ref2.sharePwd)

        val baiduFirst = "https://pan.baidu.com/s/1abcd1234 和 https://pan.quark.cn/s/9a8b7c6d5e4f"
        assertEquals(CloudProvider.BAIDU, detectSharedLinkProvider(baiduFirst))

        assertEquals("https://pan.quark.cn/s/9a8b7c6d5e4f", QuarkConfig.sharePageUrl("9a8b7c6d5e4f"))
        assertTrue(QuarkConfig.qrScanUrl("tok123").contains("token=tok123"))
    }

    @Test
    fun `token import and export recognize quark cookie and json payload`() {
        val rawParsed = parseTokenImportPayload("__pus=abc123; __puus=def456")
        assertEquals(CloudProvider.QUARK, rawParsed.providerHint)
        assertEquals("__pus=abc123; __puus=def456", rawParsed.accessToken)
        assertNull(rawParsed.expiresAtMillis)

        val exported = buildTokenExportJson(
            provider = CloudProvider.QUARK,
            accessToken = "__pus=abc123; __puus=def456",
            userId = "q123",
            label = "主号",
            pretty = false,
        )
        assertTrue(exported.contains("\"provider\":\"quark\""))
        assertTrue(exported.contains("\"cookie\":"))
        assertFalse(exported.contains("expires_at"))

        val jsonParsed = parseTokenImportPayload(exported)
        assertEquals(CloudProvider.QUARK, jsonParsed.providerHint)
        assertEquals("__pus=abc123; __puus=def456", jsonParsed.accessToken)
        assertEquals("q123", jsonParsed.userId)
        assertEquals("主号", jsonParsed.label)

        val structuredParsed = parseTokenImportPayload("""{"__pus":"p1","__puus":"p2","label":"备用"}""")
        assertEquals(CloudProvider.QUARK, structuredParsed.providerHint)
        assertEquals("__pus=p1; __puus=p2", structuredParsed.accessToken)
    }

    @Test
    fun `mappers convert file trash profile share record and shared link item`() {
        assertEquals("0", QuarkMappers.normalizeDirId(""))
        assertEquals("0", QuarkMappers.normalizeDirId("/"))
        assertEquals("dir123", QuarkMappers.normalizeDirId("dir123"))
        assertEquals("file_type:asc,size:desc", QuarkMappers.sortExpr(SortKey.SIZE, ascending = false))

        val normal = QuarkMappers.toPanFile(
            obj("""{"fid":"f1","file_name":"movie.mkv","file_type":1,"dir":false,"size":2048,"pdir_fid":"p0","updated_at":1700000000000,"created_at":1699999000,"md5":"abcd"}"""),
        )
        assertNotNull(normal)
        assertEquals("f1", normal!!.id)
        assertEquals("movie.mkv", normal.name)
        assertFalse(normal.isFolder)
        assertEquals(2048L, normal.size)
        assertEquals("p0", normal.parentId)
        assertEquals(1700000000000L, normal.modifiedAt)
        assertEquals(1699999000000L, normal.createdAt)
        assertFalse(normal.trashed)

        val trashed = QuarkMappers.toPanFile(
            obj("""{"record_id":"rec_99","fid":"f99","file_name":"old.mp4","file_type":1,"size":512,"deleted_at":1700000010}"""),
            trashed = true,
        )
        assertNotNull(trashed)
        assertEquals("rec_99", trashed!!.id)
        assertEquals("f99", trashed.s3KeyFlag)
        assertTrue(trashed.trashed)

        val profile = QuarkMappers.toUserProfile(
            account = obj("""{"success":true,"data":{"uid":"10086","nickname":"测试夸克","avatarUri":"https://img/a.png"}}"""),
            member = obj("""{"status":200,"code":0,"data":{"member_type":"SUPER_VIP","total_capacity":6597069766656,"use_capacity":1024}}"""),
        )
        assertEquals(CloudProvider.QUARK, profile.provider)
        assertEquals("10086", profile.stableUid)
        assertEquals("测试夸克", profile.nickname)
        assertTrue(profile.isVip)
        assertEquals("SVIP", profile.vipLabel)
        assertEquals(1024L, profile.spaceUsed)
        assertEquals(6597069766656L, profile.spaceTotal)

        val share = QuarkMappers.toShareRecord(
            obj("""{"share_id":"s1","pwd_id":"pw1","title":"资源包","passcode":"8888","share_url":"https://pan.quark.cn/s/pw1","created_at":1700000000000,"expired_type":1,"status":1,"click_pv":12,"save_pv":3,"download_pv":5,"file_num":2}"""),
        )
        assertNotNull(share)
        assertEquals("s1", share!!.shareId)
        assertEquals("pw1", share.shareKey)
        assertEquals("8888", share.sharePwd)
        assertFalse(share.expired)
        assertEquals(12, share.previewCount)
        assertEquals(5, share.downloadCount)
        assertEquals(3, share.saveCount)
        assertEquals(true, share.isFolder)

        val shareNegativeClick = QuarkMappers.toShareRecord(
            obj("""{"share_id":"s2","pwd_id":"pw2","title":"单文件","click_pv":-1,"visit_user_count":7,"save_pv":2,"download_pv":1,"expired_type":1,"status":1,"file_num":1,"first_file":{"dir":false,"file_type":1}}"""),
        )!!
        assertEquals(7, shareNegativeClick.previewCount)
        assertEquals(1, shareNegativeClick.downloadCount)
        assertEquals(2, shareNegativeClick.saveCount)
        assertEquals(false, shareNegativeClick.isFolder)

        val (slFile, fidToken) = QuarkMappers.toSharedLinkFile(
            obj("""{"fid":"sf1","file_name":"ep1.mkv","file_type":1,"dir":false,"size":4096,"share_fid_token":"tok_abc"}"""),
        )!!
        assertEquals("sf1", slFile.id)
        assertEquals("ep1.mkv", slFile.name)
        assertEquals(4096L, slFile.size)
        assertEquals("tok_abc", fidToken)
    }

    @Test
    fun `streaming and share helpers rank hls resolutions and format urls`() {
        val dlUrls = QuarkFileBackend.extractDownloadUrls(
            obj("""{"status":200,"code":0,"data":[{"fid":"f1","download_url":"https://dl-pc.drive.quark.cn/a.mp4"}]}"""),
        )
        assertEquals(listOf("https://dl-pc.drive.quark.cn/a.mp4"), dlUrls)

        val streamUrls = QuarkFileBackend.extractStreamingUrls(
            obj(
                """{
                    "status":200,"code":0,
                    "data":{"video_list":[
                        {"resolution":"high","video_info":{"url":"https://video.quark.cn/high.mp4"}},
                        {"resolution":"low","video_info":{"url":"https://video.quark.cn/low.m3u8?k=1"}},
                        {"resolution":"4k","video_info":{"url":"https://video.quark.cn/4k.m3u8?k=2"}},
                        {"resolution":"super","video_info":{"url":"https://video.quark.cn/super.m3u8?k=3"}}
                    ]}
                }""",
            ),
        )
        assertEquals(
            listOf(
                "https://video.quark.cn/4k.m3u8?k=2",
                "https://video.quark.cn/super.m3u8?k=3",
                "https://video.quark.cn/low.m3u8?k=1",
                "https://video.quark.cn/high.mp4",
            ),
            streamUrls,
        )

        assertEquals(1, QuarkShareBackend.mapExpirationDays(-1))
        assertEquals(2, QuarkShareBackend.mapExpirationDays(1))
        assertEquals(3, QuarkShareBackend.mapExpirationDays(7))
        assertEquals(4, QuarkShareBackend.mapExpirationDays(30))
        assertEquals("https://pan.quark.cn/s/abc?pwd=1234", QuarkShareBackend.appendPwdIfNeeded("https://pan.quark.cn/s/abc", "1234"))
        assertEquals("https://pan.quark.cn/s/abc?pwd=1234", QuarkShareBackend.appendPwdIfNeeded("https://pan.quark.cn/s/abc?pwd=1234", "9999"))
    }

    @Test
    fun `offline backend honestly reports unsupported magnet offline`() = runBlocking {
        val backend = QuarkOfflineBackend()
        assertTrue(backend.listAll().isEmpty())
        try {
            backend.resolve("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message.orEmpty().contains("暂不支持"))
        }
    }

    @Test
    fun `http client refreshes set-cookie preserves 23018 and maps 31001 to auth expired`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var capturedQuery = ""
        var capturedCookie = ""
        var refreshedCookie: QuarkCredential? = null
        var expiredCalled = false

        server.createContext("/refresh") { ex ->
            capturedQuery = ex.requestURI.rawQuery.orEmpty()
            capturedCookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            ex.responseHeaders.add("Set-Cookie", "__puus=new_puus_val; Path=/; HttpOnly")
            val body = """{"status":200,"code":0,"data":{"ok":true}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/restricted") { ex ->
            val body = """{"status":400,"code":23018,"message":"file too large"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/expired") { ex ->
            val body = """{"status":401,"code":31001,"message":"require login"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val port = server.address.port
            val http = QuarkHttpClient().apply {
                credentialProvider = { QuarkCredential(pus = "p_init", puus = "u_init") }
                onCookiesRefreshed = { _, refreshed -> refreshedCookie = refreshed }
                onSessionExpired = { expiredCalled = true }
            }
            assertTrue(http.isQuarkUrl("https://dl-pc-zb.drive.quark.cn/file/test.mp4"))
            assertFalse(http.isQuarkUrl("https://evil.example.com/file/test.mp4"))

            val resp = http.getJson("http://127.0.0.1:$port/refresh", query = mapOf("pdir_fid" to "0"))
            assertEquals(0, resp["code"]?.toString()?.toInt())
            assertTrue(capturedQuery.contains("pr=ucpro"))
            assertTrue(capturedQuery.contains("fr=pc"))
            assertTrue(capturedCookie.contains("__pus=p_init"))
            assertNotNull(refreshedCookie)
            assertEquals("new_puus_val", refreshedCookie!!.puus)

            try {
                http.postJson("http://127.0.0.1:$port/restricted", buildJsonObject { put("fids", "[]") })
                fail("expected ApiException 23018")
            } catch (e: ApiException) {
                assertEquals(23018, e.code)
            }

            try {
                http.getJson("http://127.0.0.1:$port/expired")
                fail("expected AuthExpiredException")
            } catch (_: AuthExpiredException) {
                assertTrue(expiredCalled)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `mergeSetCookies deletes cookies on Max-Age=0 and empty values`() {
        val base = QuarkCredential.fromCookieString("__pus=p1; __puus=u1; k1=v1; k2=v2")!!
        val updated = base.mergeSetCookies(
            listOf(
                "k1=oldval; Max-Age=0; Path=/",
                "k2=; Path=/",
                "__puus=u2; Path=/",
            ),
        )
        assertEquals("p1", updated.pus)
        assertEquals("u2", updated.puus)
        assertFalse(updated.toCookieHeader().contains("k1="))
        assertFalse(updated.toCookieHeader().contains("k2="))
    }

    @Test
    fun `stale cookie refresh never overwrites switched account and mapper leaves blank uid empty`() = runBlocking {
        val memStore = object : QuarkSessionPersistence {
            var saved = QuarkStoredSession()
            override suspend fun load(): QuarkStoredSession = saved
            override suspend fun save(stored: QuarkStoredSession) { saved = stored }
            override suspend fun clear() { saved = QuarkStoredSession() }
        }
        val http = QuarkHttpClient()
        val auth = QuarkAuthRepository(memStore, http)
        val acctA = QuarkStoredSession(
            credential = QuarkCredential(pus = "pusA", puus = "puusA"),
            loginUuid = "uuid-a",
            cachedUserId = "uid-a",
            cachedName = "账号A",
        )
        val acctB = QuarkStoredSession(
            credential = QuarkCredential(pus = "pusB", puus = "puusB"),
            loginUuid = "uuid-b",
            cachedUserId = "uid-b",
            cachedName = "账号B",
        )
        memStore.saved = acctA
        auth.restore()
        val cookieA = auth.currentTokenOrNull()!!

        // 模拟切到账号 B 后，账号 A 的在途响应才返回 Set-Cookie
        memStore.saved = acctB
        auth.restore()
        http.onCookiesRefreshed?.invoke(cookieA, QuarkCredential(pus = "pusA", puus = "puusA_new"))
        assertEquals("pusB", auth.currentCredentialOrNull()?.pus)
        assertEquals("puusB", auth.currentCredentialOrNull()?.puus)
        assertEquals("uid-b", auth.cachedUserId())
        assertEquals("账号B", auth.cachedName())

        // 缺少 uid 时绝不能兜底成固定字符串 "quark-user" 导致多号串号
        val anonProfile = QuarkMappers.toUserProfile(
            account = null,
            member = obj("""{"status":200,"code":0,"data":{"member_type":"NORMAL"}}"""),
        )
        assertEquals("", anonProfile.rawUid)

        // 真实夸克 /account/info 常仅返回 nickname/avatarUri，UID 在 __uid Cookie 中
        val credWithUid = QuarkCredential.fromCookieString("__pus=secret_p1; __puus=u1; __uid=987654321")!!
        assertEquals("987654321", credWithUid.cookieValue("__uid"))
        assertEquals("987654321", credWithUid.stableFallbackUid())
        val cookieUidProfile = QuarkMappers.toUserProfile(
            account = obj("""{"success":true,"data":{"nickname":"小明","avatarUri":"https://img/u.png","config":{"id":"plan-99"}}}"""),
            member = obj("""{"status":200,"code":0,"data":{"member_type":"NORMAL","total_capacity":10737418240}}"""),
            cookieUid = credWithUid.cookieValue("__uid"),
            fallbackUid = credWithUid.stableFallbackUid(),
        )
        assertEquals("987654321", cookieUidProfile.rawUid)
        assertEquals("小明", cookieUidProfile.nickname)

        // 若 JSON 与 Cookie 均无 __uid，但服务端已返回已登录资料/容量，则生成稳定哈希标识（隔离多号且不泄露令牌原文）
        val credA = QuarkCredential.fromCookieString("__pus=token_alpha; __puus=u_a")!!
        val credB = QuarkCredential.fromCookieString("__pus=token_beta; __puus=u_b")!!
        assertTrue(credA.stableFallbackUid().startsWith("qk_"))
        assertFalse(credA.stableFallbackUid().contains("token_alpha"))
        assertTrue(credA.stableFallbackUid() != credB.stableFallbackUid())
        val digestProfile = QuarkMappers.toUserProfile(
            account = obj("""{"success":true,"data":{"nickname":"小红","config":{"id":"cfg-1"}}}"""),
            member = obj("""{"status":200,"code":0,"data":{"member_type":"VIP","total_capacity":21474836480}}"""),
            cookieUid = credA.cookieValue("__uid"),
            fallbackUid = credA.stableFallbackUid(),
        )
        assertEquals(credA.stableFallbackUid(), digestProfile.rawUid)
        assertEquals(1, digestProfile.vipLevel)

        // 未登录空 data={} 且容量为 0 时绝不生成伪 UID
        val guestProfile = QuarkMappers.toUserProfile(
            account = obj("""{"success":true,"data":{},"code":"OK"}"""),
            member = obj("""{"status":200,"code":0,"data":{"member_type":"NORMAL"}}"""),
            cookieUid = "",
            fallbackUid = credA.stableFallbackUid(),
        )
        assertEquals("", guestProfile.rawUid)
    }

    @Test
    fun cookieRefreshKeepsSessionTokenValidAndPreventsBlankGate() = runBlocking {
        val store = object : QuarkSessionPersistence {
            var saved = QuarkStoredSession(
                credential = QuarkCredential.fromCookieString("__pus=p1; __puus=u1; ctoken=old_c")!!,
                loginUuid = "uuid-quark-1",
                cachedUserId = "98765",
                cachedName = "测试",
            )
            override suspend fun load(): QuarkStoredSession = saved
            override suspend fun save(stored: QuarkStoredSession) { saved = stored }
            override suspend fun clear() { saved = QuarkStoredSession() }
        }
        val http = QuarkHttpClient()
        val auth = QuarkAuthRepository(store, http)
        auth.restore()
        val initialToken = auth.currentTokenOrNull()!!

        // 模拟服务端 Set-Cookie 滚动续期 __puus 与 ctoken
        val refreshed = QuarkCredential.fromCookieString("__pus=p1; __puus=u2; ctoken=new_c")!!
        http.onCookiesRefreshed?.invoke(initialToken, refreshed)

        // 请求侧拿到新 Cookie，但会话令牌校验依然通过，不会触发白屏卡死
        assertEquals(refreshed.toCookieHeader(), http.currentCookieHeader())
        assertEquals(refreshed.toCookieHeader(), auth.requireToken())
        auth.ensureCurrent(initialToken)
        auth.ensureCurrent(refreshed.toCookieHeader())

        // 旧 Cookie 的 401 不会误踢已续期的新会话；新 Cookie 或会话令牌均可正常退出失效
        http.onSessionExpired?.invoke(initialToken)
        assertTrue(auth.state.value is AuthState.LoggedIn)
        auth.invalidate(initialToken)
        assertTrue(auth.state.value is AuthState.LoggedOut)
    }

    @Test
    fun `backends clear pending on done or failed, surface errors and propagate auth expired`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var tokenResp = """{"status":200,"code":0,"data":{"stoken":"stk_1","title":"测试分享"}}"""
        var accountStatus = 200
        var memberBody = """{"status":200,"code":0,"data":{"member_type":"NORMAL"}}"""
        var taskStatus = 2
        var taskMsg = ""
        var shareListCode = 0
        var playCode = 31001
        var expiredCalls = 0
        var nextTaskId = "t_1"

        server.createContext("/account/info") { ex ->
            val body = """{"success":false,"message":"err"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(accountStatus, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/member") { ex ->
            val body = memberBody.toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/share/sharepage/token") { ex ->
            val body = tokenResp.toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/share/sharepage/detail") { ex ->
            val body = """{"status":200,"code":0,"data":{"list":[{"fid":"f1","file_name":"a.mp4","file_type":1,"size":10,"share_fid_token":"ft1"}]},"metadata":{"_total":1}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/share/sharepage/save") { ex ->
            val body = """{"status":200,"code":0,"data":{"task_id":"$nextTaskId"}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/task") { ex ->
            val body = """{"status":200,"code":0,"data":{"status":$taskStatus,"message":"$taskMsg"}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/file/v2/play") { ex ->
            val body = """{"status":${if (playCode == 31001) 401 else 200},"code":$playCode,"message":"expired"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/1/clouddrive/share/mypage/detail") { ex ->
            val body = """{"status":${if (shareListCode == 31001) 401 else 200},"code":$shareListCode,"message":"expired","data":{"list":[]}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val http = QuarkHttpClient().apply {
                credentialProvider = { QuarkCredential(pus = "p", puus = "u") }
                onSessionExpired = { expiredCalls++ }
                endpointRewriter = { raw ->
                    val path = java.net.URI(raw).rawPath
                    "$base$path"
                }
            }
            val userBackend = QuarkUserBackend(http)
            val fileBackend = QuarkFileBackend(http)
            val shareBackend = QuarkShareBackend(http)
            val sharedLinkBackend = QuarkSharedLinkBackend(http)

            // 1) QuarkUserBackend：account/info 失败且 member 无 uid 时报错，不落回固定 "quark-user"
            accountStatus = 500
            try {
                userBackend.profile()
                fail("expected ApiException when uid missing")
            } catch (_: ApiException) {
            }

            // 2) QuarkAuthRepository.loginWithCookie：兜底 member 报错时保留真实错误，不返回虚假账号（使用独立 http 实例避免 init 覆盖回调）
            val memStore = object : QuarkSessionPersistence {
                var saved = QuarkStoredSession()
                override suspend fun load(): QuarkStoredSession = saved
                override suspend fun save(stored: QuarkStoredSession) { saved = stored }
                override suspend fun clear() { saved = QuarkStoredSession() }
            }
            val httpForLogin = QuarkHttpClient().apply {
                endpointRewriter = { raw -> "$base${java.net.URI(raw).rawPath}" }
            }
            accountStatus = 200
            memberBody = """{"status":400,"code":99001,"message":"bad cookie detail"}"""
            try {
                QuarkAuthRepository(memStore, httpForLogin).loginWithCookie("__pus=p; __puus=u")
                fail("expected ApiException with server error")
            } catch (e: ApiException) {
                assertTrue(e.message.orEmpty().contains("bad cookie detail"))
            }

            // 3) QuarkSharedLinkBackend：非密码错误直接抛 ApiException，不缓存空上下文
            val badRef = SharedLinkRef(shareKey = "pw_err", sharePwd = "")
            tokenResp = """{"status":500,"code":50000,"message":"server error"}"""
            try {
                sharedLinkBackend.info(badRef)
                fail("expected ApiException 50000")
            } catch (e: ApiException) {
                assertEquals(50000, e.code)
            }

            // 4) QuarkSharedLinkBackend：带提取码但返回 41005 时报提取码错误
            tokenResp = """{"status":400,"code":41005,"message":"提取码错误"}"""
            try {
                sharedLinkBackend.info(SharedLinkRef(shareKey = "pw_wrong", sharePwd = "9999"))
                fail("expected ApiException 41005")
            } catch (e: ApiException) {
                assertEquals(41005, e.code)
            }

            // 5) QuarkSharedLinkBackend：save → awaitSave(DONE / FAILED) 均清理 pendingSaves
            tokenResp = """{"status":200,"code":0,"data":{"stoken":"stk_1","title":"测试分享"}}"""
            val okRef = SharedLinkRef(shareKey = "pw_ok", sharePwd = "1234")
            val items = sharedLinkBackend.list(okRef, "0", 1, 100).files
            nextTaskId = "t_done"
            taskStatus = 2
            val doneTask = sharedLinkBackend.save(okRef, items, "0", "acct1")
            assertTrue(sharedLinkBackend.isSavePending("pw_ok", "acct1"))
            sharedLinkBackend.awaitSave(doneTask)
            assertFalse(sharedLinkBackend.isSavePending("pw_ok", "acct1"))

            nextTaskId = "t_fail"
            taskStatus = 3
            taskMsg = "空间不足"
            val failTask = sharedLinkBackend.save(okRef, items, "0", "acct1")
            assertTrue(sharedLinkBackend.isSavePending("pw_ok", "acct1"))
            try {
                sharedLinkBackend.awaitSave(failTask)
                fail("expected ApiException 空间不足")
            } catch (e: ApiException) {
                assertTrue(e.message.orEmpty().contains("空间不足"))
            }
            assertFalse(sharedLinkBackend.isSavePending("pw_ok", "acct1"))

            // 6) QuarkSharedLinkBackend.info & QuarkFileBackend.videoStreamingFallbackUrls 遇 31001 均触发 onSessionExpired
            tokenResp = """{"status":401,"code":31001,"message":"expired"}"""
            expiredCalls = 0
            try {
                sharedLinkBackend.info(SharedLinkRef(shareKey = "pw_exp", sharePwd = ""))
                fail("expected AuthExpiredException")
            } catch (_: AuthExpiredException) {
                assertEquals(1, expiredCalls)
            }
            playCode = 31001
            try {
                fileBackend.videoStreamingFallbackUrls(
                    PanFile(
                        id = "f1",
                        name = "v.mp4",
                        isFolder = false,
                        size = 100L,
                        downloadSize = 100L,
                        modifiedAt = 0L,
                        createdAt = 0L,
                        isSystem = false,
                        parentId = "0",
                        etag = "",
                        s3KeyFlag = "",
                        downloadUrl = "",
                        thumbnail = "",
                        directLink = 0,
                        liveSize = 0L,
                        liveLink = "",
                    ),
                )
                fail("expected AuthExpiredException")
            } catch (_: AuthExpiredException) {
                assertEquals(2, expiredCalls)
            }

            // 7) QuarkShareBackend.listAll 遇 31001 必须抛 AuthExpiredException 而非返回 complete=false
            shareListCode = 31001
            try {
                shareBackend.listAll()
                fail("expected AuthExpiredException")
            } catch (_: AuthExpiredException) {
                assertEquals(3, expiredCalls)
            }
        } finally {
            server.stop(0)
        }
    }
}
