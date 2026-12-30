package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.supportsCloudOffline
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class CloudWebUploadsTest {
    @Test fun shortReadsYieldExactPartBoundariesAndWholeFileDigests() {
        val data = ByteArray(5 * 1024 * 1024) { (it % 251).toByte() }
        val input = object : ByteArrayInputStream(data) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 2131))
        }
        val result = webUploadMeta(input)
        assertEquals(data.size.toLong(), result.size)
        assertEquals(MessageDigest.getInstance("SHA-1").digest(data).asHexText(), result.sha1)
        assertEquals(MessageDigest.getInstance("MD5").digest(data).asHexText(), result.md5)
        fun block(start: Int, end: Int) = MessageDigest.getInstance("MD5").digest(data.copyOfRange(start, end)).asHexText()
        assertEquals(listOf(block(0, PCS_SLICE), block(PCS_SLICE, data.size)), result.blocks)
        assertEquals(1, webUploadMeta(ByteArrayInputStream(data, 0, PCS_SLICE)).blocks.size)
        assertEquals(1, webUploadMeta(ByteArray(0).inputStream()).blocks.size)
    }

    @Test fun hashingCanBeCancelled() {
        assertThrows(CancellationException::class.java) {
            webUploadMeta(ByteArray(1234).inputStream()) { throw CancellationException() }
        }
    }

    @Test fun preservesExtensionsAndRejectsUnsafeNamesAndOverwrite() {
        val existing = setOf("测试.bin", "测试 (1).bin")
        assertEquals("测试 (2).bin", webUploadName("测试.bin", existing, UploadConflictPolicy.KEEP_BOTH))
        assertThrows(ApiException::class.java) { webUploadName("测试.bin", existing, UploadConflictPolicy.OVERWRITE) }
        assertThrows(IllegalArgumentException::class.java) { webUploadName("../file", emptySet(), UploadConflictPolicy.ASK) }
    }

    @Test fun onlyTrustsUploadServiceHosts() {
        assertEquals("test.oss.aliyuncs.com", uploadObjectHost("https://oss.aliyuncs.com", "test").host)
        listOf("https://oss.aliyuncs.com.example.org", "https://example.org", "https://a.115.com:8010").forEach {
            assertThrows(IllegalArgumentException::class.java) { uploadObjectHost(it) }
        }
    }

    @Test fun baiduDistinguishesOpaqueIdentifiersFromMd5() {
        val digest = "a".repeat(32)
        assertTrue(baiduUploadDigestMatches("opaque-id", digest))
        assertTrue(baiduUploadDigestMatches(digest.uppercase(), digest))
        assertFalse(baiduUploadDigestMatches("b".repeat(32), digest))
    }

    @Test fun onlySendsRequestedBaiduParts() {
        fun select(text: String) = baiduNeededParts(Json.parseToJsonElement(text).jsonObject, 2)
        assertEquals(setOf(0,1), select("{}"))
        assertEquals(setOf(1), select("{\"block_list\":[1,1]}"))
        assertEquals(emptySet<Int>(), select("{\"block_list\":[]}"))
        assertThrows(IllegalArgumentException::class.java) { select("{\"block_list\":[2]}") }
    }

    @Test fun only115UsesSha1ForResumedDownloads() {
        CloudProvider.entries.forEach {
            assertEquals(if (it == CloudProvider.PAN115) "SHA-1" else null, downloadDigestAlgorithm(it, "F".repeat(40)))
            assertEquals("MD5", downloadDigestAlgorithm(it, "a".repeat(32)))
            assertNull(downloadDigestAlgorithm(it, "invalid"))
        }
    }

    @Test fun offlineMatchesImplementedBackends() {
        assertEquals(setOf(CloudProvider.CLOUD123, CloudProvider.GUANGYA, CloudProvider.PAN115, CloudProvider.PIKPAK),
            CloudProvider.entries.filter { it.supportsCloudOffline }.toSet())
    }
}
