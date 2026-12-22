package com.cloud123.app.data

import com.cloud123.app.ui.settings.formatUpdateEta
import com.cloud123.app.ui.settings.formatUpdateSpeed
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class UpdateRepositoryTest {
    @Test
    fun parsesReleaseManifestAndChangelog() {
        val update = UpdateRepository.parseManifest(
            """
            {
              "versionCode": 103017,
              "versionName": "1.1.17",
              "tag": "v1.1.17",
              "asset": "123cloud-1.1.17.apk",
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "size": 123456,
              "changelog": ["修复更新检查", "优化下载"]
            }
            """.trimIndent(),
        )
        assertEquals(103017L, update.versionCode)
        assertEquals("1.1.17", update.versionName)
        assertEquals("v1.1.17", update.tag)
        assertEquals("123cloud-1.1.17.apk", update.asset)
        assertEquals(123456L, update.sizeBytes)
        assertEquals(listOf("修复更新检查", "优化下载"), update.changelog)
        assertEquals(
            "https://github.com/20172280m/cloud123-android/releases/download/v1.1.17/123cloud-1.1.17.apk",
            UpdateRepository.releaseAssetUrl(update),
        )
    }

    @Test
    fun versionCodeIsAuthoritativeAndVersionNameBreaksTies() {
        val update = UpdateRepository.AppUpdate(
            versionName = "1.1.17",
            versionCode = 103017,
            tag = "v1.1.17",
            asset = "123cloud-1.1.17.apk",
            sha256 = "",
            sizeBytes = 0,
            changelog = emptyList(),
        )
        assertTrue(update.isNewerThan(103016, "1.1.16"))
        assertFalse(update.isNewerThan(103017, "1.1.17"))
        assertTrue(
            update.copy(versionCode = 103017, versionName = "1.1.18")
                .isNewerThan(103017, "1.1.17"),
        )
        assertEquals(1, UpdateRepository.compareVersions("1.10.0", "1.9.99"))
        assertEquals(0, UpdateRepository.compareVersions("1.1.17", "1.1.17"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathTraversalInAssetName() {
        UpdateRepository.parseManifest(
            """
            {"versionCode": 103017, "versionName": "1.1.17", "tag": "v1.1.17", "asset": "../evil.apk"}
            """.trimIndent(),
        )
    }

    @Test
    fun parsesContentRangeAndRotatesMirrors() {
        assertEquals(0L, UpdateRepository.parseContentRangeStart("bytes 0-100/200"))
        assertEquals(65536L, UpdateRepository.parseContentRangeStart("bytes 65536-131071/200000"))
        assertNull(UpdateRepository.parseContentRangeStart("invalid"))
        assertEquals(listOf("b", "c", "a"), UpdateRepository.rotateList(listOf("a", "b", "c"), 1))
        assertEquals(listOf("a", "b", "c"), UpdateRepository.rotateList(listOf("a", "b", "c"), 3))
    }

    @Test
    fun formatsSpeedAndEta() {
        assertEquals("", formatUpdateSpeed(0L))
        assertEquals("512.0 KB/s", formatUpdateSpeed(512L * 1024L))
        assertEquals("1.5 MB/s", formatUpdateSpeed((1.5 * 1024 * 1024).toLong()))
        assertEquals("剩 20 秒", formatUpdateEta(40L, 60L, 1L))
        assertEquals("剩 1 分 5 秒", formatUpdateEta(0L, 65L, 1L))
        assertEquals("", formatUpdateEta(60L, 60L, 10L))
    }

    @Test
    fun resumesAcrossMirrorsWithRangeAndVerifiesSha256() = runBlocking {
        val payload = ByteArray(1024) { (it * 31 and 0xff).toByte() }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val update = UpdateRepository.AppUpdate(
            versionName = "1.2.15",
            versionCode = 104015,
            tag = "v1.2.15",
            asset = "test.apk",
            sha256 = sha256,
            sizeBytes = payload.size.toLong(),
            changelog = emptyList(),
        )
        val tmpDir = kotlin.io.path.createTempDirectory("upd_test").toFile()
        try {
            val dest = File(tmpDir, "test.apk")
            val part = File(tmpDir, ".test.apk.part")
            part.writeBytes(payload.copyOfRange(0, 400))
            var sawRangeHeader = ""
            val requestedHosts = mutableListOf<String>()
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    requestedHosts += req.url.host
                    if (req.url.host == "mirror-a.example") {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Busy")
                            .body("fail".toResponseBody())
                            .build()
                    } else if (req.url.host == "mirror-b.example") {
                        sawRangeHeader = req.header("Range").orEmpty()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Content-Range", "bytes 400-${payload.size - 1}/${payload.size}")
                            .body(payload.copyOfRange(400, payload.size).toResponseBody())
                            .build()
                    } else {
                        error("Unexpected fallback to ${req.url.host}")
                    }
                }
                .build()
            val repo = UpdateRepository(downloadClient = client)
            val sources = listOf(
                UpdateRepository.MirrorSource(UpdateRepository.Mirror("A", "https://mirror-a.example"), 10L),
                UpdateRepository.MirrorSource(UpdateRepository.Mirror("B", "https://mirror-b.example"), 20L),
            )
            val result = repo.downloadWithStatus(update, sources, dest)
            assertEquals(listOf("mirror-a.example", "mirror-b.example"), requestedHosts)
            assertEquals("bytes=400-", sawRangeHeader)
            assertTrue(result.exists())
            assertTrue(result.readBytes().contentEquals(payload))
            assertFalse(part.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
