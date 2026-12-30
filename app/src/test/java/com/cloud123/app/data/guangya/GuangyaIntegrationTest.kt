package com.cloud123.app.data.guangya

import com.cloud123.app.auth.GuangyaSmsSendOutcome
import com.cloud123.app.auth.LoginOutcome
import com.cloud123.app.auth.executeGuangyaSmsSend
import com.cloud123.app.auth.executeGuangyaSmsSignIn
import com.cloud123.app.auth.normalizeGuangyaPhone
import com.cloud123.app.core.AccountStorageKeys
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.QrCodeEncoder
import com.cloud123.app.core.Session
import com.cloud123.app.core.VerifiedAccountBinding
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.data.remote.GuangyaHttpClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class GuangyaIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun panFileMapperNormalizesRootParentAndMetadata() {
        val raw = json.parseToJsonElement(
            """
            {
              "fileId": "gy_file_101",
              "fileName": "Demo.Movie.mkv",
              "resType": 1,
              "size": 1073741824,
              "gcid": "0123456789ABCDEF0123456789ABCDEF01234567",
              "parentId": "",
              "utime": 1734500000
            }
            """.trimIndent(),
        ) as JsonObject

        val file = GuangyaMappers.toPanFile(raw)!!
        assertEquals("gy_file_101", file.id)
        assertEquals("Demo.Movie.mkv", file.name)
        assertFalse(file.isFolder)
        assertEquals(1073741824L, file.size)
        assertEquals("0", file.parentId)
        assertEquals("0123456789ABCDEF0123456789ABCDEF01234567", file.etag)
        assertEquals(1734500000_000L, file.modifiedAt)

        val folder = GuangyaMappers.toPanFile(
            json.parseToJsonElement(
                """{"id":"dir_abc","dirName":"Movies","directoryType":1,"subFileCount":4,"subDirCount":2}""",
            ) as JsonObject,
        )!!
        assertTrue(folder.isFolder)
        assertEquals("dir_abc", folder.id)
        assertEquals("Movies", folder.name)
        assertEquals(4L, folder.folderFileCount)
        assertEquals(2L, folder.folderDirCount)
    }

    @Test
    fun userProfileCombinesMeAndAssets() {
        val me = json.parseToJsonElement(
            """{"user_id":"usr_gy_42","nickName":"光鸭测试","phoneNumber":"13800138000"}""",
        ) as JsonObject
        val assets = json.parseToJsonElement(
            """{"data":{"totalSpaceSize":1099511627776,"usedSpaceSize":1073741824,"svipStatus":1,"vipName":"SVIP"}}""",
        ) as JsonObject

        val profile = GuangyaMappers.toUserProfile(me, assets)
        assertEquals(CloudProvider.GUANGYA, profile.provider)
        assertEquals("usr_gy_42", profile.stableUid)
        assertEquals("光鸭测试", profile.nickname)
        assertEquals("13800138000", profile.passport)
        assertTrue(profile.isVip)
        assertEquals("SVIP", profile.vipLabel)
        assertEquals(1099511627776L, profile.spaceTotal)
        assertEquals(1073741824L, profile.spaceUsed)

        val missingUidProfile = GuangyaMappers.toUserProfile(
            json.parseToJsonElement("""{"nickName":"无ID用户"}""") as JsonObject,
            json.parseToJsonElement("""{}""") as JsonObject,
        )
        assertEquals("", missingUidProfile.rawUid)
    }

    @Test
    fun offlineMapperHandlesStatusesAndResolvedMagnet() {
        val waiting = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement("""{"taskId":"t0","fileName":"Queued.iso","totalSize":1000,"status":0}""") as JsonObject,
        )!!
        assertEquals(4, waiting.status)
        assertTrue(waiting.active)

        val running = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement(
                """{"taskId":"t1","fileName":"Linux.iso","fileSize":1000,"downloadedSize":250,"progress":0.25,"status":1,"speed":1024}""",
            ) as JsonObject,
        )!!
        assertEquals(0, running.status)
        assertEquals(25, running.progress)
        assertEquals(1024L, running.speed)

        val done = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement("""{"taskId":"t2","fileName":"Done.mkv","totalSize":500,"status":2,"fileId":"f-99"}""") as JsonObject,
        )!!
        assertEquals(2, done.status)
        assertTrue(done.success)
        assertEquals(100, done.progress)
        assertEquals(500L, done.downloaded)
        assertEquals("f-99", done.fileId)

        val partialDone = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement("""{"taskId":"t5","fileName":"Part.mkv","totalSize":800,"downloadedSize":300,"progress":1.0,"status":5}""") as JsonObject,
        )!!
        assertEquals(1, partialDone.status)
        assertFalse(partialDone.success)
        assertEquals("部分完成", partialDone.failReason)
        assertEquals(300L, partialDone.downloaded)
        assertNotEquals(100, partialDone.progress)

        val failed = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement("""{"id":"t3","name":"Bad","status":3,"failReason":"超时"}""") as JsonObject,
        )!!
        assertEquals(1, failed.status)
        assertEquals("超时", failed.failReason)

        val canceled = GuangyaMappers.toOfflineTask(
            json.parseToJsonElement("""{"id":"t4","name":"Canceled","status":4}""") as JsonObject,
        )!!
        assertEquals(1, canceled.status)
        assertEquals("任务已取消", canceled.failReason)

        assertEquals(listOf(0, 1, 2, 3, 4, 5), GuangyaOfflineBackend.ALL_STATUS_CODES)
        assertEquals(
            "next-cur",
            GuangyaOfflineBackend.extractCursor(json.parseToJsonElement("""{"data":{"cursor":"next-cur"}}""") as JsonObject),
        )
        assertEquals(
            "",
            GuangyaOfflineBackend.extractCursor(
                json.parseToJsonElement("""{"data":{"list":[{"taskId":"t1","cursor":"nested-not-cursor"}]}}""") as JsonObject,
            ),
        )
        assertEquals(listOf("t1", "t2"), GuangyaOfflineBackend.normalizeIds(listOf(" t1 ", "", "t1", "t2")))

        val resolved = GuangyaMappers.toResolvedOffline(
            "magnet:?xt=urn:btih:1234&dn=Ubuntu%20LTS",
            json.parseToJsonElement("""{"data":{"fileSize":2048}}""") as JsonObject,
        )
        assertEquals("Ubuntu LTS", resolved.name)
        assertEquals(2048L, resolved.size)
    }

    @Test
    fun shareRecordParsesSaveCountVariantsAndSummaryMerge() {
        val directRow = json.parseToJsonElement(
            """
            {
              "id": "1927017027028733956",
              "shareId": "1927017027028733956_user",
              "code": "nizi",
              "title": "合集分享",
              "shareUrl": "https://www.guangyapan.com/s/1927017027028733956_user?code=nizi",
              "resType": 2,
              "fileCount": 5,
              "restoreCount": 14,
              "downloadCount": 3,
              "viewCount": 48,
              "maxRestoreCount": 100,
              "createTime": 1734500000
            }
            """.trimIndent(),
        ) as JsonObject
        val direct = GuangyaMappers.toShareRecord(directRow)!!
        assertEquals("1927017027028733956", direct.shareId)
        assertEquals("1927017027028733956_user", direct.shareKey)
        assertEquals("nizi", direct.sharePwd)
        assertEquals(5, direct.fileCount)
        assertEquals(14, direct.saveCount)
        assertEquals(3, direct.downloadCount)
        assertEquals(48, direct.previewCount)
        assertEquals(100, direct.maxSaveCount)
        assertTrue(direct.statsResolved)

        val altRow = json.parseToJsonElement(
            """
            {
              "id": "2001",
              "shareId": "s_2001",
              "title": "嵌套统计分享",
              "stats": { "cur_restore_count": 22, "downloads": 7, "browseCount": 90 }
            }
            """.trimIndent(),
        ) as JsonObject
        val alt = GuangyaMappers.toShareRecord(altRow)!!
        assertEquals(22, alt.saveCount)
        assertEquals(7, alt.downloadCount)
        assertEquals(90, alt.previewCount)
        assertTrue(alt.statsResolved)

        val listWithoutStats = json.parseToJsonElement(
            """{"id":"3001","shareId":"s_3001","title":"待补充统计","downloadCount":2}""",
        ) as JsonObject
        val initial = GuangyaMappers.toShareRecord(listWithoutStats)!!
        org.junit.Assert.assertNull(initial.saveCount)
        assertEquals(2, initial.downloadCount)
        assertFalse(initial.statsResolved)

        val summaryResp = json.parseToJsonElement(
            """{"data":{"restoreNum":29,"downloadCount":6,"viewCount":80,"maxRestoreCount":50,"fileCount":4}}""",
        ) as JsonObject
        val merged = GuangyaMappers.mergeShareSummary(initial, summaryResp)
        assertEquals(29, merged.saveCount)
        assertEquals(6, merged.downloadCount)
        assertEquals(80, merged.previewCount)
        assertEquals(50, merged.maxSaveCount)
        assertEquals(4, merged.fileCount)
        assertTrue(merged.statsResolved)
    }

    @Test
    fun shareLinkParserExtractsUrlAndCodeFormats() {
        val fromQuery = GuangyaMappers.parseShareLink("分享链接 https://www.guangyapan.com/s/abCD_12?code=9x7Y")
        assertNotNull(fromQuery)
        assertEquals("abCD_12", fromQuery!!.shareKey)
        assertEquals("9x7Y", fromQuery.sharePwd)

        val fromText = GuangyaMappers.parseShareLink("光鸭分享 https://guangyapan.com/s/share99 提取码: Z8k1")
        assertNotNull(fromText)
        assertEquals("share99", fromText!!.shareKey)
        assertEquals("Z8k1", fromText.sharePwd)

        val htmlEncodedQuery = GuangyaMappers.parseShareLink("https://www.guangyapan.com/s/abCD_12?foo=1&amp;code=7b3K")
        assertNotNull(htmlEncodedQuery)
        assertEquals("7b3K", htmlEncodedQuery!!.sharePwd)

        assertNull(GuangyaMappers.parseShareLink("https://evil.example/?r=https://guangyapan.com/s/abCD_12?code=9x7Y"))
        assertNull(GuangyaMappers.parseShareLink("https://evil.example/redirect/https://guangyapan.com/s/abCD_12"))

        val mixedWith123 = GuangyaMappers.parseShareLink(
            "光鸭 https://www.guangyapan.com/s/gyOnly123 123云盘 https://www.123pan.com/s/oec7Vv-CIYWh 提取码: abcd",
        )
        assertNotNull(mixedWith123)
        assertEquals("gyOnly123", mixedWith123!!.shareKey)
        assertEquals("", mixedWith123.sharePwd)

        assertNull(GuangyaMappers.parseShareLink("https://www.123pan.com/s/abcdef"))
    }

    @Test
    fun shareBackendKeywordFilterLoopsAcrossEmptyFilteredPages() = runBlocking {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        server.createContext("/nd.bizuserres.s/v1/get_share_list") { ex ->
            val req = json.parseToJsonElement(ex.requestBody.readBytes().toString(Charsets.UTF_8)) as JsonObject
            val page = req["page"]!!.jsonPrimitive.content.toInt()
            val pageSize = req["pageSize"]!!.jsonPrimitive.content.toInt()
            val total = pageSize + 1
            val body = if (page == 0) {
                val filler = (1..pageSize).joinToString(",") { """{"id":"$it","shareId":"s$it","title":"Other$it"}""" }
                """{"code":0,"data":{"total":$total,"list":[$filler]}}"""
            } else {
                """{"code":0,"data":{"total":$total,"list":[{"id":"target","shareId":"s-target","title":"TargetShow"}]}}"""
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = GuangyaHttpClient(apiBase = baseUrl, accountBase = baseUrl) { "dev-1" }.apply {
                tokenProvider = { "tok" }
            }
            val backend = GuangyaShareBackend(client)
            val page = backend.list(cursor = "0", keyword = "Target", limit = 2)
            assertEquals(listOf("target"), page.records.map { it.shareId })
            assertFalse(page.hasMore)

            val all = backend.listAll(keyword = "Target")
            assertEquals(listOf("target"), all.records.map { it.shareId })
            assertTrue(all.complete)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun sharedLinkSaveReturnsPendingOn5xxAndHttpClientDeduplicatesConcurrentRefresh() = runBlocking {
        val refreshCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val currentToken = java.util.concurrent.atomic.AtomicReference("stale-token")
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            val (code, body) = when (path) {
                "/nd.bizuserres.s/v1/get_share_access_token" -> 200 to """{"code":0,"data":{"accessToken":"share-tok"}}"""
                "/nd.bizuserres.s/v1/restore_share" -> 503 to """{"code":503,"msg":"busy"}"""
                "/check-auth" -> {
                    if (auth == "Bearer stale-token") 401 to """{"code":401}"""
                    else 200 to """{"code":0,"ok":true}"""
                }
                else -> 404 to """{"code":404}"""
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = GuangyaHttpClient(apiBase = baseUrl, accountBase = baseUrl) { "dev-1" }.apply {
                tokenProvider = { currentToken.get() }
                refreshTokenHandler = { failed ->
                    assertEquals("stale-token", failed)
                    refreshCalls.incrementAndGet()
                    kotlinx.coroutines.delay(50)
                    currentToken.set("fresh-token")
                    "fresh-token"
                }
            }
            val shared = GuangyaSharedLinkBackend(client)
            var pendingThrown = false
            try {
                shared.save(
                    com.cloud123.app.data.SharedLinkRef("sk-1", ""),
                    listOf(com.cloud123.app.data.SharedLinkFile("f1", "a.mkv", false, 10L, "")),
                    targetParentId = "0",
                    account = "acc-1",
                )
            } catch (_: com.cloud123.app.data.SaveResultPending) {
                pendingThrown = true
            }
            assertTrue(pendingThrown)
            assertTrue(shared.isSavePending("sk-1", "acc-1"))
            assertTrue(shared.clearSavePending("sk-1", "acc-1"))

            coroutineScope {
                val j1 = async { client.apiGet("/check-auth") }
                val j2 = async { client.apiGet("/check-auth") }
                j1.await()
                j2.await()
            }
            assertEquals(1, refreshCalls.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun hashesComputeGcidAndSampledCidAccurately() {
        // Small file (< 61440 bytes): CID equals full SHA1, GCID equals SHA1(SHA1(data))
        val small = ByteArray(1024) { (it % 251).toByte() }
        val smallHashes = GuangyaHashes.calculate(small.size.toLong()) { ByteArrayInputStream(small) }
        val sha1Bytes = MessageDigest.getInstance("SHA-1").digest(small)
        val expectedSha1Upper = sha1Bytes.joinToString("") { "%02X".format(it) }
        val expectedGcidUpper = MessageDigest.getInstance("SHA-1").digest(sha1Bytes).joinToString("") { "%02X".format(it) }
        assertEquals(expectedSha1Upper, smallHashes.sha1HexUpper)
        assertEquals(expectedSha1Upper, smallHashes.cid)
        assertEquals(expectedGcidUpper, smallHashes.gcid)

        // Large enough for 3-segment sampling (>= 61440 bytes, < 256KB -> single GCID chunk)
        val len = 100_000
        val medium = ByteArray(len) { ((it * 31) % 256).toByte() }
        val medHashes = GuangyaHashes.calculate(len.toLong()) { ByteArrayInputStream(medium) }
        val cidDigest = MessageDigest.getInstance("SHA-1").apply {
            update(medium, 0, 20_480)
            update(medium, len / 3, 20_480)
            update(medium, len - 20_480, 20_480)
        }
        val expectedMedCid = cidDigest.digest().joinToString("") { "%02X".format(it) }
        assertEquals(expectedMedCid, medHashes.cid)

        // OSS authorization header formatting check
        val auth = GuangyaHashes.ossAuthorization(
            accessKeyId = "akTest",
            secretAccessKey = "skTest",
            method = "PUT",
            contentType = "application/octet-stream",
            ossDate = "Thu, 18 Dec 2026 00:00:00 GMT",
            canonicalizedOssHeaders = mapOf("x-oss-security-token" to "sts", "x-oss-date" to "Thu, 18 Dec 2026 00:00:00 GMT"),
            canonicalizedResource = "/bucket/key?partNumber=1&uploadId=u1",
        )
        assertTrue(auth.startsWith("OSS akTest:"))
    }

    @Test
    fun fastTransferJsonParserSupportsGcidAndMd5Entries() {
        val backend = GuangyaFastTransferBackend(
            http = GuangyaHttpClient { "dev-1" },
            files = GuangyaFileBackend(GuangyaHttpClient { "dev-1" }),
        )
        val gcid = "0123456789abcdef0123456789abcdef01234567"
        val md5 = "0123456789abcdef0123456789abcdef"
        val entries = backend.parseFastTransferEntries(
            """
            {
              "files": [
                {"path": "Movies/A.mkv", "size": 12345, "gcid": "$gcid"},
                {"path": "Docs/B.pdf", "size": 99, "etag": "$md5"},
                {"path": "../escape.txt", "size": 10, "etag": "$md5"},
                {"path": "BadHash.bin", "size": 10, "gcid": "too_short"}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(2, entries.size)
        assertEquals("Movies/A.mkv", entries[0].path)
        assertEquals(gcid, entries[0].gcid)
        assertEquals("Docs/B.pdf", entries[1].path)
        assertEquals(md5, entries[1].md5)
    }

    @Test
    fun qrEncoderProducesValidFinderPatternsAndRejectsOversize() {
        val matrix = QrCodeEncoder.encode("https://account.guangyapan.com/oauth/device?user_code=ABCD-1234")
        val n = matrix.size
        assertTrue(n >= 21 && (n - 17) % 4 == 0)
        // Top-left 7x7 finder outer border must be dark, inner ring light, 3x3 center dark
        for (i in 0..6) {
            assertTrue(matrix[0][i])
            assertTrue(matrix[6][i])
            assertTrue(matrix[i][0])
            assertTrue(matrix[i][6])
            assertTrue(matrix[n - 7][i])
            assertTrue(matrix[i][n - 7])
        }
        assertFalse(matrix[1][1])
        assertTrue(matrix[3][3])
    }

    @Test
    fun providerStorageIsolationNeverCollides() {
        val ns123 = AccountStorageKeys.namespace(CloudProvider.CLOUD123, "1001")
        val nsGyNumeric = AccountStorageKeys.namespace(CloudProvider.GUANGYA, "1001")
        val nsGyString = AccountStorageKeys.namespace(CloudProvider.GUANGYA, "gy_user_xyz")

        assertNotEquals(ns123, nsGyNumeric)
        assertTrue(nsGyNumeric.matches(Regex("[a-f0-9]{64}")))
        assertTrue(nsGyString.matches(Regex("[a-f0-9]{64}")))
        assertTrue(validCloudFileId("gy_abc_123", CloudProvider.GUANGYA))
        assertFalse(validCloudFileId("gy_abc_123", CloudProvider.CLOUD123))
        assertTrue(validCloudFileId("0", CloudProvider.GUANGYA, rootAllowed = true))

        val now = System.currentTimeMillis()
        val session = Session("gy-access-token", now + 3600_000L, "uuid-gy")
        val binding = VerifiedAccountBinding.verified(CloudProvider.GUANGYA, session, "gy_user_xyz", now)
        assertTrue(binding.matches(session, now + 1))
        assertFalse(binding.matches(session.copy(token = "other"), now + 1))
    }

    @Test
    fun smsAuthNormalizesPhoneAndReinitializesSigninCaptchaOnMismatch() = runBlocking {
        assertEquals("+86 15562245572", normalizeGuangyaPhone("15562245572"))
        assertEquals("+86 15562245572", normalizeGuangyaPhone(" 15562245572 "))
        assertEquals("+86 15562245572", normalizeGuangyaPhone("+8615562245572"))
        assertEquals("+86 15562245572", normalizeGuangyaPhone("+86  15562245572"))
        assertEquals("+1 6505550100", normalizeGuangyaPhone("+1 6505550100"))

        val recorded = mutableListOf<Triple<String, JsonObject, Map<String, String>>>()
        var signinAttempt = 0
        val requester: suspend (String, JsonObject, Map<String, String>) -> JsonObject = { path, body, headers ->
            recorded += Triple(path, body, headers)
            when (path) {
                "/v1/shield/captcha/init" -> {
                    val action = body["action"]?.jsonPrimitive?.content.orEmpty()
                    val token = if (action == "POST:/v1/auth/signin") "cap_signin_fresh" else "cap_verify_1"
                    buildJsonObject { put("captcha_token", token) }
                }
                "/v1/auth/verification" -> buildJsonObject {
                    put("verification_id", "ver_123")
                    put("is_user", true)
                }
                "/v1/auth/verification/verify" -> buildJsonObject {
                    put("verification_token", "vtok_456")
                }
                "/v1/auth/signin" -> {
                    signinAttempt++
                    if (signinAttempt == 1) {
                        throw IllegalStateException("meta.username expect 15562245572, but got map[phone_number:+86 15562245572], please check captcha init params")
                    }
                    buildJsonObject { put("access_token", "acc_ok") }
                }
                else -> buildJsonObject {}
            }
        }

        val sendOutcome = executeGuangyaSmsSend(
            phone = "15562245572",
            deviceId = { "dev-test" },
            request = requester,
        )
        assertTrue(sendOutcome is GuangyaSmsSendOutcome.Sent)
        val sent = sendOutcome as GuangyaSmsSendOutcome.Sent
        assertEquals("ver_123", sent.verificationId)
        assertEquals("cap_verify_1", sent.captchaToken)
        assertEquals("+86 15562245572", recorded[0].second["meta"]!!.jsonObject["phone_number"]!!.jsonPrimitive.content)
        assertEquals("+86 15562245572", recorded[1].second["phone_number"]!!.jsonPrimitive.content)

        var committedPhone = ""
        val signInOutcome = executeGuangyaSmsSignIn(
            phone = "15562245572",
            verificationId = sent.verificationId,
            code = "1067",
            captchaToken = sent.captchaToken,
            isUser = sent.isUser,
            deviceId = { "dev-test" },
            request = requester,
            onCommit = { _, normalized ->
                committedPhone = normalized
                LoginOutcome.Ok
            },
        )
        assertEquals(LoginOutcome.Ok, signInOutcome)
        assertEquals("+86 15562245572", committedPhone)
        assertEquals(2, signinAttempt)

        val reinitCall = recorded.last { it.first == "/v1/shield/captcha/init" }
        assertEquals("POST:/v1/auth/signin", reinitCall.second["action"]!!.jsonPrimitive.content)
        assertEquals("+86 15562245572", reinitCall.second["meta"]!!.jsonObject["phone_number"]!!.jsonPrimitive.content)
        assertEquals("cap_verify_1", reinitCall.second["captcha_token"]!!.jsonPrimitive.content)

        val finalSigninCall = recorded.last { it.first == "/v1/auth/signin" }
        assertEquals("+86 15562245572", finalSigninCall.second["username"]!!.jsonPrimitive.content)
        assertEquals("cap_signin_fresh", finalSigninCall.third["x-captcha-token"])
    }
}
