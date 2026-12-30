package com.cloud123.app.data

import com.cloud123.app.ui.settings.formatUpdateEta
import com.cloud123.app.ui.settings.formatUpdateSpeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UpdateRepositoryTest {
    @Test
    fun parsesReleaseManifestAndChangelog() {
        val update = UpdateRepository.parseManifest(
            """
            {
              "versionCode": 103017,
              "versionName": "1.1.17",
              "tag": "v1.1.17",
              "asset": "yunhe-1.1.17.apk",
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "size": 123456,
              "changelog": ["修复更新检查", "优化下载"]
            }
            """.trimIndent(),
        )
        assertEquals(103017L, update.versionCode)
        assertEquals("1.1.17", update.versionName)
        assertEquals("v1.1.17", update.tag)
        assertEquals("yunhe-1.1.17.apk", update.asset)
        assertEquals(123456L, update.sizeBytes)
        assertEquals(listOf("修复更新检查", "优化下载"), update.changelog)
        assertEquals(
            "https://github.com/20172280m/yunhe-android/releases/download/v1.1.17/yunhe-1.1.17.apk",
            UpdateRepository.releaseAssetUrl(update),
        )
    }

    @Test
    fun versionCodeIsAuthoritativeAndVersionNameBreaksTies() {
        val update = UpdateRepository.AppUpdate(
            versionName = "1.1.17",
            versionCode = 103017,
            tag = "v1.1.17",
            asset = "yunhe-1.1.17.apk",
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

    @Test
    fun switchingMirrorMidDownloadDoesNotCorruptPartOrRestartFromZero() = runBlocking {
        // 512 KiB 载荷：大于原 256 KiB 缓冲，复现旧版换源并发写入导致拼接字节重复、校验失败后重头下载的问题。
        val payload = ByteArray(512 * 1024) { ((it * 37 + 13) and 0xff).toByte() }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val update = UpdateRepository.AppUpdate(
            versionName = "1.2.26",
            versionCode = 104026,
            tag = "v1.2.26",
            asset = "switch.apk",
            sha256 = sha256,
            sizeBytes = payload.size.toLong(),
            changelog = emptyList(),
        )
        val tmpDir = kotlin.io.path.createTempDirectory("upd_switch_test").toFile()
        try {
            val dest = File(tmpDir, "switch.apk")
            val firstMirrorWrote = CountDownLatch(1)
            val mirrorBRequests = AtomicInteger(0)
            var mirrorBRange = ""

            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    when (req.url.host) {
                        "mirror-a.example" -> {
                            val slowBody = object : ResponseBody() {
                                override fun contentType() = "application/vnd.android.package-archive".toMediaType()
                                override fun contentLength() = payload.size.toLong()
                                override fun source(): BufferedSource {
                                    val base = ByteArrayInputStream(payload).source()
                                    return object : ForwardingSource(base) {
                                        var sent = 0L
                                        override fun read(sink: Buffer, byteCount: Long): Long {
                                            if (sent >= 192 * 1024L) {
                                                firstMirrorWrote.countDown()
                                                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                                                while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                                                    try {
                                                        Thread.sleep(10L)
                                                    } catch (_: InterruptedException) {
                                                        throw IOException("cancelled")
                                                    }
                                                }
                                                throw IOException("cancelled")
                                            }
                                            val chunk = minOf(byteCount, 64 * 1024L, 192 * 1024L - sent)
                                            val n = super.read(sink, chunk)
                                            if (n > 0) sent += n
                                            return n
                                        }
                                    }.buffer()
                                }
                            }
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(slowBody)
                                .build()
                        }
                        "mirror-b.example" -> {
                            mirrorBRequests.incrementAndGet()
                            val range = req.header("Range").orEmpty()
                            mirrorBRange = range
                            val start = Regex("""bytes=(\d+)-""").find(range)?.groupValues?.get(1)?.toInt() ?: 0
                            val slice = payload.copyOfRange(start, payload.size)
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(206)
                                .message("Partial Content")
                                .header("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                                .body(slice.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                                .build()
                        }
                        else -> error("Unexpected host ${req.url.host}")
                    }
                }
                .build()

            val repo = UpdateRepository(downloadClient = client)
            val sources = listOf(
                UpdateRepository.MirrorSource(UpdateRepository.Mirror("A", "https://mirror-a.example"), 10L),
                UpdateRepository.MirrorSource(UpdateRepository.Mirror("B", "https://mirror-b.example"), 20L),
            )

            val job1 = launch(Dispatchers.IO) {
                repo.downloadWithStatus(update, sources, dest, startMirrorIndex = 0, allowResume = true)
            }
            assertTrue("mirror-a should write initial chunks", firstMirrorWrote.await(5, TimeUnit.SECONDS))
            // 模拟手动点击「换源续传」：取消旧下载后立刻启动新镜像，不等待旧任务手动 join，由仓库层互斥锁与精确偏移兜底。
            job1.cancel()
            val result = repo.downloadWithStatus(update, sources, dest, startMirrorIndex = 1, allowResume = true)

            assertEquals("bytes=${192 * 1024}-", mirrorBRange)
            assertEquals("换源续传不应因拼接校验失败而重头再下一次", 1, mirrorBRequests.get())
            assertTrue(result.exists())
            assertTrue(result.readBytes().contentEquals(payload))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun checkReturnsQuicklyWithoutWaitingForSlowMirrorAndPrefersNewerVersionInGraceWindow() = runBlocking {
        val manifestV61 = """
            {"versionCode": 104061, "versionName": "1.2.61", "tag": "v1.2.61", "asset": "yunhe-1.2.61.apk", "size": 1024}
        """.trimIndent()
        val manifestV62 = """
            {"versionCode": 104062, "versionName": "1.2.62", "tag": "v1.2.62", "asset": "yunhe-1.2.62.apk", "size": 1024}
        """.trimIndent()
        val assetRequests = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.contains("/releases/download/")) {
                    assetRequests.incrementAndGet()
                }
                when (req.url.host) {
                    "fast-stale.example" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(manifestV61.toResponseBody("application/json".toMediaType()))
                        .build()
                    "fast-fresh.example" -> {
                        Thread.sleep(100L)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(manifestV62.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    "slow-hang.example" -> {
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            try {
                                Thread.sleep(20L)
                            } catch (_: InterruptedException) {
                                throw IOException("cancelled")
                            }
                        }
                        throw IOException("timeout")
                    }
                    else -> error("Unexpected host ${req.url.host}")
                }
            }
            .build()

        val repo = UpdateRepository(
            probeClient = client,
            mirrors = listOf(
                UpdateRepository.Mirror("slow", "https://slow-hang.example"),
                UpdateRepository.Mirror("stale", "https://fast-stale.example"),
                UpdateRepository.Mirror("fresh", "https://fast-fresh.example"),
            ),
            manifestGraceMs = 400L,
        )
        val started = System.nanoTime()
        val result = repo.check(104061, "1.2.61")
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertEquals("1.2.62", result.update?.versionName)
        assertEquals("check() 不应在弹窗前再额外探测 APK", 0, assetRequests.get())
        assertTrue("check() 应在宽限窗口后提前返回，实际耗时 ${elapsedMs}ms", elapsedMs < 2_000L)
        assertTrue("最快可用源应为 stale 或 fresh", result.fastestSource?.displayName in setOf("stale", "fresh"))
    }
}
