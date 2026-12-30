package com.cloud123.app.data.pan115

import com.cloud123.app.auth.Pan115AuthRepository
import com.cloud123.app.core.AccountStorageKeys
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.core.Pan115Credential
import com.cloud123.app.core.Pan115QrApp
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class Pan115IntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun credential_parsesCookieStringsAndExtractsNumericUid() {
        val raw = "Cookie: acw_tc=abc; UID=12345678_A1_1700000000; CID=cidval; SEID=seidval; KID=kidval"
        val cred = Pan115Credential.fromCookieString(raw)
        assertNotNull(cred)
        assertTrue(cred!!.isValid)
        assertEquals("12345678", cred.numericUserId)
        assertEquals("UID=12345678_A1_1700000000; CID=cidval; SEID=seidval; KID=kidval", cred.toCookieHeader())

        assertNull(Pan115Credential.fromCookieString("UID=123; CID=onlytwo"))
        val legacy = Pan115Credential.fromCookieString("uid=99_B1_123\ncid=cc\nseid=ss")
        assertNotNull(legacy)
        assertEquals("UID=99_B1_123; CID=cc; SEID=ss", legacy!!.toCookieHeader())
    }

    @Test
    fun cloudProvider_isolatesPan115NamespaceAndValidatesIds() {
        val ns123 = AccountStorageKeys.namespace(CloudProvider.CLOUD123, "12345")
        val ns115 = AccountStorageKeys.namespace(CloudProvider.PAN115, "12345")
        val nsGy = AccountStorageKeys.namespace(CloudProvider.GUANGYA, "12345")
        assertTrue(setOf(ns123, ns115, nsGy).size == 3)
        assertTrue(validCloudFileId("0", CloudProvider.PAN115, rootAllowed = true))
        assertFalse(validCloudFileId("0", CloudProvider.PAN115, rootAllowed = false))
        assertTrue(validCloudFileId("2948274629", CloudProvider.PAN115))
        assertFalse(validCloudFileId("abc", CloudProvider.PAN115))
    }

    @Test
    fun crypto_xorDeriveAndTransformAreReversible() {
        val key = ByteArray(16) { (it * 13 + 7).toByte() }
        val derived = Pan115Crypto.xorDeriveKey(key, 4)
        assertEquals(4, derived.size)
        val payload = "{\"pickcode\":\"abcdef12345\"}".toByteArray(Charsets.UTF_8)
        val work = payload.copyOf()
        Pan115Crypto.xorTransform(work, derived)
        Pan115Crypto.xorTransform(work, derived)
        assertArrayEquals(payload, work)

        val encoded = Pan115Crypto.encode(payload, key)
        val rawCipher = Base64.getDecoder().decode(encoded)
        assertEquals(128, rawCipher.size)
    }

    @Test
    fun mappers_mapFileFolderTrashOfflineAndShareCorrectly() {
        val fileObj = json.parseToJsonElement(
            """{"fid":"1001","cid":"200","n":"Demo.mkv","s":"4294967296","sha":"ABCDEF","pc":"pick123","t":"2026-12-01 10:30","tp":"1700000000"}""",
        ) as JsonObject
        val file = Pan115Mappers.toPanFile(fileObj)!!
        assertFalse(file.isFolder)
        assertEquals("1001", file.id)
        assertEquals("200", file.parentId)
        assertEquals("ABCDEF", file.etag)
        assertEquals("pick123", file.s3KeyFlag)
        assertEquals(4294967296L, file.size)
        assertTrue(file.modifiedAt > 0L)

        val folderObj = json.parseToJsonElement(
            """{"cid":"300","pid":"0","n":"电影","t":"1700000500","tp":"1700000000"}""",
        ) as JsonObject
        val folder = Pan115Mappers.toPanFile(folderObj)!!
        assertTrue(folder.isFolder)
        assertEquals("300", folder.id)
        assertEquals("0", folder.parentId)

        val offlineObj = json.parseToJsonElement(
            """{"info_hash":"abc123","name":"Linux.iso","size":"1024","status":2,"percentDone":100,"wp_path_id":"300"}""",
        ) as JsonObject
        val task = Pan115Mappers.toOfflineTask(offlineObj)!!
        assertEquals(2, task.status)
        assertEquals(100, task.progress)
        assertEquals("300", task.parentFileId)
    }

    @Test
    fun sharedLink_detectsAndParses115Urls() {
        val text = "分享给你 https://115cdn.com/s/sw3abc123?password=wxyz 快来看看"
        assertEquals(CloudProvider.PAN115, detectSharedLinkProvider(text))
        val ref = parseSharedLinkForProvider(text, CloudProvider.PAN115)
        assertNotNull(ref)
        assertEquals("sw3abc123", ref!!.shareKey)
        assertEquals("wxyz", ref.sharePwd)

        val text2 = "https://115.com/s/abcd9999 提取码：k8m2"
        val ref2 = parseSharedLinkForProvider(text2, CloudProvider.PAN115)
        assertEquals("abcd9999", ref2?.shareKey)
        assertEquals("k8m2", ref2?.sharePwd)
    }

    @Test
    fun parseSizeBytes_and_offlineFailReason_work() {
        assertEquals(0L, Pan115Mappers.parseSizeBytes("0"))
        assertEquals(0L, Pan115Mappers.parseSizeBytes("0B"))
        assertEquals(1048576L, Pan115Mappers.parseSizeBytes("1048576"))
        assertEquals(1536L, Pan115Mappers.parseSizeBytes("1.5 KB"))
        assertEquals((2.5 * 1024 * 1024).toLong(), Pan115Mappers.parseSizeBytes("2.5MB"))
        assertEquals((1.0 * 1024 * 1024 * 1024).toLong(), Pan115Mappers.parseSizeBytes("1GB"))
        assertTrue((Pan115Mappers.parseSizeBytes("1.25 TB") ?: 0L) > 1_000_000_000_000L)
        assertNull(Pan115Mappers.parseSizeBytes(""))
        assertNull(Pan115Mappers.parseSizeBytes("unknown"))

        val failedObj = json.parseToJsonElement(
            """{"info_hash":"fail1","name":"Bad.mkv","size":"0","status":-1,"err_msg":"资源链接无效"}""",
        ) as JsonObject
        val failed = Pan115Mappers.toOfflineTask(failedObj)!!
        assertEquals(1, failed.status)
        assertEquals("资源链接无效", failed.failReason)
    }

    @Test
    fun qrInit_supportsAll20AppsPreservesScanHostAndFallsBackWithoutQrcode() {
        val expectedKeys = setOf(
            "web", "alipaymini", "wechatmini",
            "tv", "apple_tv",
            "qandroid", "qios", "qipad", "qharmony",
            "android", "115android", "ios", "115ios", "ipad", "115ipad", "harmony",
            "os_windows", "os_mac", "os_linux", "os_harmony",
        )
        assertEquals(20, Pan115QrApp.entries.size)
        assertEquals(expectedKeys, Pan115QrApp.entries.map { it.key }.toSet())

        Pan115QrApp.entries.forEach { app ->
            assertEquals(app, Pan115QrApp.fromKey(app.key.uppercase()))
            assertEquals(
                "https://qrcodeapi.115.com/api/1.0/${app.key}/1.0/token",
                Pan115Config.API_QRCODE_TOKEN_FMT.format(app.key),
            )
            assertEquals(
                "https://passportapi.115.com/app/1.0/${app.key}/1.0/login/qrcode",
                Pan115Config.API_QRCODE_LOGIN_FMT.format(app.key),
            )
        }
        assertEquals(Pan115QrApp.WEB, Pan115QrApp.fromKey("unknown_app"))

        val noQrcodeApps = listOf(
            Pan115QrApp.TV, Pan115QrApp.APPLE_TV, Pan115QrApp.IPAD, Pan115QrApp.APP_115_IPAD,
            Pan115QrApp.QIPAD, Pan115QrApp.OS_WINDOWS, Pan115QrApp.OS_MAC,
            Pan115QrApp.OS_LINUX, Pan115QrApp.OS_HARMONY,
        )
        noQrcodeApps.forEach { app ->
            val raw = json.parseToJsonElement(
                """{"uid":"484ef9db93cc8f310288ea9379514ed210eaafb9","time":1798083100,"sign":"sig"}""",
            ) as JsonObject
            val init = Pan115AuthRepository.parseQrInit(raw, app)
            assertEquals(app, init.app)
            assertEquals("https://yun.115.com/scan/dg-484ef9db93cc8f310288ea9379514ed210eaafb9", init.qrPayload)
        }

        val webJson = json.parseToJsonElement(
            """{"uid":"0e64fe","time":1798083100,"sign":"sig-web","qrcode":"https://115.com/scan/dg-0e64fe"}""",
        ) as JsonObject
        val webInit = Pan115AuthRepository.parseQrInit(webJson, Pan115QrApp.WEB)
        assertEquals("https://115.com/scan/dg-0e64fe", webInit.qrPayload)
        Pan115QrApp.entries.forEach { app ->
            val init = Pan115AuthRepository.parseQrInit(webJson, app)
            assertEquals(app, init.app)
            assertEquals(webInit.qrPayload, init.qrPayload)
        }
    }
}
