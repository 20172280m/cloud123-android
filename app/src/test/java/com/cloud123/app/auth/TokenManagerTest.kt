package com.cloud123.app.auth

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.Session
import com.cloud123.app.core.SessionPersistence
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.Executors

class TokenManagerTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun fakeJwt(expEpochSec: Long): String {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":$expEpochSec,"sub":"u42"}""".toByteArray())
        return "$header.$payload.sig"
    }

    @Test
    fun parsesJwtExpiryAndCommunityTokenPayloadsAndRoundtripsExport() {
        val futureSec = (System.currentTimeMillis() / 1000L) + 3600L
        val jwt = fakeJwt(futureSec)
        assertEquals(futureSec * 1000L, parseJwtExpiryMillis(jwt))
        assertNull(parseJwtExpiryMillis("not-a-jwt"))

        assertEquals("未设置", maskToken(""))
        val masked = maskToken("abcdef1234567890xyz999")
        assertTrue(masked.startsWith("abcdef12") && masked.endsWith("xyz999") && masked.contains("••••"))

        val gyJson = """
            {
              "provider": "guangya",
              "access_token": "Bearer $jwt",
              "refresh_token": "rt_secret_1",
              "device_id": "android-dev-9",
              "user_id": "gy_99",
              "phone_number": "+86 13800138000",
              "label": "主力光鸭"
            }
        """.trimIndent()
        val parsed = parseTokenImportPayload(gyJson)
        assertEquals(CloudProvider.GUANGYA, parsed.providerHint)
        assertEquals(jwt, parsed.accessToken)
        assertEquals("rt_secret_1", parsed.refreshToken)
        assertEquals("android-dev-9", parsed.deviceId)
        assertEquals("gy_99", parsed.userId)
        assertEquals("+86 13800138000", parsed.phone)
        assertEquals("主力光鸭", parsed.label)
        assertEquals(futureSec * 1000L, parsed.expiresAtMillis)

        // Export -> re-import roundtrip
        val exported = buildTokenExportJson(
            provider = CloudProvider.GUANGYA,
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            expiresAtMillis = parsed.expiresAtMillis ?: 0L,
            deviceId = parsed.deviceId,
            userId = parsed.userId,
            phone = parsed.phone,
            label = parsed.label,
        )
        val roundtrip = parseTokenImportPayload(exported)
        assertEquals(parsed.accessToken, roundtrip.accessToken)
        assertEquals(parsed.refreshToken, roundtrip.refreshToken)
        assertEquals(CloudProvider.GUANGYA, roundtrip.providerHint)

        // Plain Bearer token also works
        val rawParsed = parseTokenImportPayload("Bearer $jwt")
        assertEquals(jwt, rawParsed.accessToken)
        assertEquals(futureSec * 1000L, rawParsed.expiresAtMillis)
    }

    @Test
    fun pan115CookieExportImportAndExpiryGuardDoNotLeak123OrSentinelTimestamp() {
        val cookie = "UID=337191452_A1_1700000000; CID=abc123; SEID=xyz789; KID=cc1c9a"

        // Export -> re-import roundtrip for 115 omits sentinel expires_at and recognizes PAN115
        val exported = buildTokenExportJson(
            provider = CloudProvider.PAN115,
            accessToken = cookie,
            expiresAtMillis = Long.MAX_VALUE / 2,
            userId = "337191452",
            label = "115主号",
        )
        assertTrue(!exported.contains("expires_at"))
        assertTrue(exported.contains("\"cookie\""))

        val parsedJson = parseTokenImportPayload(exported)
        assertEquals(CloudProvider.PAN115, parsedJson.providerHint)
        assertEquals(cookie, parsedJson.accessToken)
        assertNull(parsedJson.expiresAtMillis)
        assertEquals("337191452", parsedJson.userId)
        assertEquals("115主号", parsedJson.label)

        // Raw cookie string (with optional Cookie: prefix) also infers PAN115
        val parsedRaw = parseTokenImportPayload("Cookie: $cookie")
        assertEquals(CloudProvider.PAN115, parsedRaw.providerHint)
        assertEquals(cookie, parsedRaw.accessToken)
        assertNull(parsedRaw.expiresAtMillis)

        // Structured UID/CID/SEID JSON also infers PAN115
        val parsedStruct = parseTokenImportPayload("""{"UID":"100_A1_1","CID":"c1","SEID":"s1","KID":"k1"}""")
        assertEquals(CloudProvider.PAN115, parsedStruct.providerHint)
        assertEquals("UID=100_A1_1; CID=c1; SEID=s1; KID=k1", parsedStruct.accessToken)

        // Expiry summary never formats sentinel timestamp as 53 billion days
        val pan115Expiry = com.cloud123.app.ui.settings.formatTokenExpirySummary(
            expiresAtMillis = Long.MAX_VALUE / 2,
            provider = CloudProvider.PAN115,
        )
        assertTrue(pan115Expiry.contains("无固定过期时间"))
        assertTrue(!pan115Expiry.contains("天"))

        val sentinel123 = com.cloud123.app.ui.settings.formatTokenExpirySummary(
            expiresAtMillis = Long.MAX_VALUE / 2,
            provider = CloudProvider.CLOUD123,
        )
        assertEquals("未知（未携带 exp）", sentinel123)
    }

    @Test
    fun profileStoreSavesDeduplicatesRenamesAndDeletes() {
        val backing = object : TokenProfileBacking {
            var data = ""
            override fun readRaw() = data
            override fun writeRaw(raw: String) { data = raw }
        }
        val store = TokenProfileStore(backing)
        val p1 = store.saveOrUpdate(TokenProfile("id1", CloudProvider.GUANGYA.id, "号A", "acc_1", "rt_1"))
        val p2 = store.saveOrUpdate(TokenProfile("id2", CloudProvider.CLOUD123.id, "123号", "acc_123"))
        assertEquals(2, store.list().size)
        assertEquals(1, store.list(CloudProvider.GUANGYA).size)

        // Deduplicates same provider + accessToken while updating label
        store.saveOrUpdate(TokenProfile("id_other", CloudProvider.GUANGYA.id, "号A新版", "acc_1", "rt_2"))
        assertEquals(1, store.list(CloudProvider.GUANGYA).size)
        assertEquals("号A新版", store.list(CloudProvider.GUANGYA).single().label)

        store.rename(p1.id, "号A重命名")
        assertEquals("号A重命名", store.list(CloudProvider.GUANGYA).single().label)
        store.delete(p2.id)
        assertTrue(store.list(CloudProvider.CLOUD123).isEmpty())
    }

    @Test
    fun authRepositoriesSupportTokenImportValidationAndManualRefresh() = runBlocking {
        val futureJwt = fakeJwt((System.currentTimeMillis() / 1000L) + 7200L)
        val expiredJwt = fakeJwt(1000L)

        // 123 AuthRepository import & expiry enforcement
        var saved123 = Session("", 0L)
        val repo123 = AuthRepository(object : SessionPersistence {
            override suspend fun load() = saved123
            override suspend fun save(session: Session) { saved123 = session }
            override suspend fun clear() { saved123 = Session("", 0L) }
        })
        repo123.restore()
        assertTrue(repo123.importToken(expiredJwt).isFailure)
        val ok123 = repo123.importToken(futureJwt)
        assertTrue(ok123.isSuccess)
        assertEquals(futureJwt, repo123.currentTokenOrNull())

        // Guangya AuthRepository import via refresh_token + manual refresh
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        var refreshRound = 0
        server.createContext("/v1/auth/token") { ex ->
            val raw = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val body = json.parseToJsonElement(raw) as JsonObject
            val rt = body["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            refreshRound++
            val resp = buildJsonObject {
                put("access_token", "acc_rotated_${rt}_$refreshRound")
                put("refresh_token", "rt_rotated_$refreshRound")
                put("expires_in", 3600L)
            }.toString().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            var storedGy = GuangyaCredentials(deviceId = "dev-gy")
            val gyHttp = GuangyaHttpClient(apiBase = baseUrl, accountBase = baseUrl) { "dev-gy" }
            val gyRepo = GuangyaAuthRepository(
                store = object : GuangyaSessionPersistence {
                    override suspend fun load() = storedGy
                    override suspend fun save(credentials: GuangyaCredentials) { storedGy = credentials }
                    override suspend fun ensureDeviceId() = "dev-gy"
                    override suspend fun clear() { storedGy = GuangyaCredentials(deviceId = "dev-gy") }
                },
                http = gyHttp,
            )
            gyHttp.tokenProvider = { gyRepo.currentCredentials().accessToken }
            gyRepo.restore()

            val imported = gyRepo.importTokenCredentials(accessToken = "", refreshToken = "rt_init")
            assertTrue(imported.isSuccess)
            assertEquals("acc_rotated_rt_init_1", gyRepo.currentCredentials().accessToken)
            assertEquals("rt_rotated_1", gyRepo.currentCredentials().refreshToken)

            val manuallyRefreshed = gyRepo.refreshSessionNow()
            assertTrue(manuallyRefreshed.isSuccess)
            assertEquals("acc_rotated_rt_rotated_1_2", manuallyRefreshed.getOrThrow().accessToken)
            assertEquals("rt_rotated_2", manuallyRefreshed.getOrThrow().refreshToken)
        } finally {
            server.stop(0)
        }
    }
}
