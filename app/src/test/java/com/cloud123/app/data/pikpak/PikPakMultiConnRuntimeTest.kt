package com.cloud123.app.data.pikpak

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.cloud123.app.core.PlayerCacheLevel
import com.sun.net.httpserver.HttpServer
import io.github.nihildigit.pikpak.AuthClientProfile
import io.github.nihildigit.pikpak.BufferBudget
import io.github.nihildigit.pikpak.ConsumerIntent
import io.github.nihildigit.pikpak.InMemorySessionStore
import io.github.nihildigit.pikpak.PikPakClient
import io.github.nihildigit.pikpak.ReadEndReason
import io.github.nihildigit.pikpak.ServiceIntent
import io.github.nihildigit.pikpak.Session
import io.github.nihildigit.pikpak.TransferDemand
import io.github.nihildigit.pikpak.fileHandle
import io.github.nihildigit.pikpak.getFile
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds

class PikPakMultiConnRuntimeTest {

    private fun runScenario(
        cacheLevel: PlayerCacheLevel,
        includeMedias: Boolean,
        cdnMode: String = "range206",
    ) = runBlocking {
        val totalSize = 900 * 1024
        val payload = ByteArray(totalSize) { i -> (i * 31 + 7).toByte() }
        val uncaught = AtomicReference<Throwable?>(null)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.compareAndSet(null, e) }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val mediasJson = if (includeMedias) {
            """
              "medias": [
                {
                  "media_id": "m1",
                  "media_name": "Original",
                  "is_origin": true,
                  "video": { "height": 1080, "width": 1920, "duration": 60, "bit_rate": 800000 },
                  "link": {
                    "url": "http://127.0.0.1:$port/cdn/video.mkv",
                    "token": "t",
                    "expire": "2099-01-01T00:00:00Z"
                  }
                }
              ]
            """.trimIndent()
        } else {
            """"medias": []"""
        }
        val fileJson = """
            {
              "kind": "drive#file",
              "id": "f_test_1",
              "parent_id": "",
              "name": "sample.mkv",
              "size": "$totalSize",
              "mime_type": "video/x-matroska",
              "hash": "AABBCC",
              "web_content_link": "http://127.0.0.1:$port/cdn/video.mkv",
              "links": {
                "application/octet-stream": {
                  "url": "http://127.0.0.1:$port/cdn/video.mkv",
                  "token": "t",
                  "expire": "2099-01-01T00:00:00Z"
                }
              },
              $mediasJson
            }
        """.trimIndent()

        server.createContext("/drive/v1/files/f_test_1") { ex ->
            val bytes = fileJson.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/cdn/redirect") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:$port/cdn/video.mkv")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/cdn/video.mkv") { ex ->
            if (cdnMode == "full200") {
                ex.responseHeaders.add("Content-Type", "video/x-matroska")
                ex.sendResponseHeaders(200, totalSize.toLong())
                ex.responseBody.use { it.write(payload) }
                return@createContext
            }
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val parts = range.removePrefix("bytes=").split("-")
                val start = parts[0].toInt()
                val end = parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.toInt()?.coerceAtMost(totalSize - 1) ?: (totalSize - 1)
                val len = end - start + 1
                ex.responseHeaders.add("Content-Range", "bytes $start-$end/$totalSize")
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.sendResponseHeaders(206, len.toLong())
                ex.responseBody.use { it.write(payload, start, len) }
            } else {
                ex.sendResponseHeaders(200, totalSize.toLong())
                ex.responseBody.use { it.write(payload) }
            }
        }
        server.start()

        val apiClient = HttpClient(OkHttp) {
            engine {
                config {
                    addInterceptor { chain ->
                        val req = chain.request()
                        val rewritten = req.url.newBuilder()
                            .scheme("http")
                            .host("127.0.0.1")
                            .port(port)
                            .build()
                        chain.proceed(req.newBuilder().url(rewritten).build())
                    }
                }
            }
            expectSuccess = false
        }

        val sessionStore = InMemorySessionStore().apply {
            runBlocking {
                save(
                    "active",
                    Session(
                        accessToken = "dummy_access",
                        refreshToken = "dummy_refresh",
                        sub = "u1",
                        expiresAt = (System.currentTimeMillis() / 1000L) + 86_400L,
                        profileId = AuthClientProfile.ANDROID_DEFAULT_ID,
                        deviceId = "dev1234567890",
                    ),
                )
            }
        }

        val client = PikPakClient(
            account = "active",
            passwordSupplier = null,
            sessionStore = sessionStore,
            httpClient = apiClient,
            cdnHttpClient = null,
            explicitDeviceId = "dev1234567890",
            authProfile = AuthClientProfile.AndroidDefault,
        )
        val ioScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
                uncaught.compareAndSet(null, e)
            },
        )
        try {
            val detail = client.getFile("f_test_1")
            val handle = client.fileHandle(detail)
            val cache = handle.openCache(coroutineContext = ioScope.coroutineContext)
            val readAhead = pikpakReadAheadBytes(cacheLevel)
            val demand = TransferDemand(
                ConsumerIntent(
                    epoch = 1L,
                    service = ServiceIntent.PLAYING,
                    bufferBudget = BufferBudget(
                        targetBuffer = cacheLevel.readaheadSeconds.coerceAtLeast(10).seconds,
                        maxReadAheadBytes = readAhead,
                        waitingReadAheadBytes = minOf(readAhead, 8L * 1024 * 1024),
                    ),
                ),
            )
            // Full sequential read crossing multiple 256 KiB blocks
            val ticket = cache.beginRead(demand, 0L, totalSize.toLong())
            val out = ByteArrayOutputStream(totalSize)
            val buf = ByteArray(64 * 1024)
            while (out.size() < totalSize) {
                val n = ticket.readSome(buf, 0, minOf(buf.size, totalSize - out.size()))
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            assertEquals(totalSize, out.size())
            assertArrayEquals(payload, out.toByteArray())
            ticket.endRead(ReadEndReason.RangeCompleted)

            // Backward seek + partial read + close while prefetching
            val seekStart = 300 * 1024
            val seekTicket = cache.beginRead(demand, seekStart.toLong(), totalSize.toLong())
            val buf2 = ByteArray(64 * 1024)
            val n2 = seekTicket.readSome(buf2, 0, buf2.size)
            assertArrayEquals(payload.copyOfRange(seekStart, seekStart + n2), buf2.copyOfRange(0, n2))
            seekTicket.endRead(ReadEndReason.ConsumerClosed)

            cache.close()
            demand.close()
            handle.close()
            assertNull("Unexpected uncaught throwable: ${uncaught.get()?.stackTraceToString()}", uncaught.get())
        } finally {
            ioScope.cancel()
            client.close()
            apiClient.close()
            server.stop(0)
            Thread.setDefaultUncaughtExceptionHandler(prevHandler)
        }
    }

    @Test
    fun fullReadAndSeekWithGb1AndMedias() {
        runScenario(PlayerCacheLevel.GB1, includeMedias = true)
    }

    @Test
    fun fullReadAndSeekWithGb20AndNoMedias() {
        runScenario(PlayerCacheLevel.GB20, includeMedias = false)
    }

    @Test
    fun fullReadAndSeekWithDisabledCache() {
        runScenario(PlayerCacheLevel.DISABLED, includeMedias = false)
    }

    @Test
    fun httpFallbackUrlValidation() {
        assertTrue(isHttpFallbackUrl("https://dl-z.mypikpak.com/video.mkv"))
        assertTrue(isHttpFallbackUrl("  http://127.0.0.1:8080/v.mp4 "))
        assertFalse(isHttpFallbackUrl("pikpak-stream://id/v.mkv"))
        assertFalse(isHttpFallbackUrl(""))
        assertFalse(isHttpFallbackUrl(null))
    }

    @UnstableApi
    private class StubFallbackDataSource(private val payload: ByteArray) : DataSource {
        var opened = false
        var closed = false
        private var pos = 0

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            opened = true
            pos = dataSpec.position.toInt().coerceIn(0, payload.size)
            val remaining = payload.size - pos
            return if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining.toLong()
            else minOf(dataSpec.length, remaining.toLong())
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= payload.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, payload.size - pos)
            System.arraycopy(payload, pos, buffer, offset, n)
            pos += n
            return n
        }

        override fun getUri(): android.net.Uri? = null

        override fun close() {
            closed = true
        }
    }

    @UnstableApi
    private fun fakeDataSpec(position: Long = 0L, length: Long = C.LENGTH_UNSET.toLong()): DataSpec {
        // Bypass android.net.Uri.parse (not mocked in plain JVM tests) by populating a DataSpec directly.
        val unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        val spec = unsafe.allocateInstance(DataSpec::class.java) as DataSpec
        fun setField(name: String, value: Any?) {
            val f = DataSpec::class.java.getDeclaredField(name).apply { isAccessible = true }
            f.set(spec, value)
        }
        setField("httpMethod", DataSpec.HTTP_METHOD_GET)
        setField("httpRequestHeaders", emptyMap<String, String>())
        setField("uriPositionOffset", 0L)
        setField("absoluteStreamPosition", position)
        setField("position", position)
        setField("length", length)
        setField("key", "k1")
        setField("flags", 0)
        return spec
    }

    @UnstableApi
    @Test
    fun dataSourceFallsBackWhenEnsureSizeThrowsError() {
        val fallbackData = "fallback-video-bytes".toByteArray()
        val fallback = StubFallbackDataSource(fallbackData)
        var capturedError: Throwable? = null
        val ds = PikPakMultiConnDataSource(
            session = object : PikPakByteRangeReader {
                override fun ensureSize(): Long = throw AssertionError("sdk-boom")
                override fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket =
                    error("unreachable")
                override fun close() = Unit
            },
            fallbackFactory = DataSource.Factory { fallback },
            fallbackUrl = "https://dl-z.mypikpak.com/video.mkv",
            onFallback = { capturedError = it },
            fallbackSpecBuilder = { spec, _ -> spec },
            uriStringOf = { "pikpak-stream://id/video.mkv" },
        )
        val len = ds.open(fakeDataSpec(position = 9L))
        assertTrue(fallback.opened)
        assertTrue(capturedError is AssertionError)
        assertEquals((fallbackData.size - 9).toLong(), len)
        val buf = ByteArray(32)
        val n = ds.read(buf, 0, buf.size)
        assertEquals("video-bytes", String(buf, 0, n))
        ds.close()
        assertTrue(fallback.closed)
    }

    @UnstableApi
    @Test
    fun dataSourceFallsBackWhenBackgroundErrorRecordedOrOpenTicketFails() {
        val fallbackData = "ok".toByteArray()
        val bgFallback = StubFallbackDataSource(fallbackData)
        val bgErr = IllegalStateException("bg-crash")
        val dsBg = PikPakMultiConnDataSource(
            session = object : PikPakByteRangeReader {
                override fun fatalBackgroundError(): Throwable = bgErr
                override fun ensureSize(): Long = error("should not call")
                override fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket = error("should not call")
                override fun close() = Unit
            },
            fallbackFactory = DataSource.Factory { bgFallback },
            fallbackUrl = "https://dl-z.mypikpak.com/v.mp4",
            fallbackSpecBuilder = { spec, _ -> spec },
            uriStringOf = { "pikpak-stream://id/v.mp4" },
        )
        assertEquals(2L, dsBg.open(fakeDataSpec()))
        assertTrue(bgFallback.opened)
        dsBg.close()

        val ticketFallback = StubFallbackDataSource(fallbackData)
        val dsTicket = PikPakMultiConnDataSource(
            session = object : PikPakByteRangeReader {
                override fun ensureSize(): Long = 100L
                override fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket =
                    throw IOException("ticket failed")
                override fun close() = Unit
            },
            fallbackFactory = DataSource.Factory { ticketFallback },
            fallbackUrl = "https://dl-z.mypikpak.com/v.mp4",
            fallbackSpecBuilder = { spec, _ -> spec },
            uriStringOf = { "pikpak-stream://id/v.mp4" },
        )
        assertEquals(2L, dsTicket.open(fakeDataSpec()))
        assertTrue(ticketFallback.opened)
        dsTicket.close()
    }

    @UnstableApi
    @Test
    fun dataSourceSurfacesBackgroundErrorDuringRead() {
        val bgRef = AtomicReference<Throwable?>(null)
        val ds = PikPakMultiConnDataSource(
            session = object : PikPakByteRangeReader {
                override fun fatalBackgroundError(): Throwable? = bgRef.get()
                override fun ensureSize(): Long = 100L
                override fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket =
                    object : PikPakByteTicket {
                        override suspend fun readSome(buffer: ByteArray, offset: Int, length: Int): Int {
                            bgRef.set(IllegalStateException("bg-mid-stream"))
                            throw kotlinx.coroutines.CancellationException("cancelled")
                        }
                        override fun endRead(completed: Boolean) = Unit
                    }
                override fun close() = Unit
            },
            fallbackFactory = DataSource.Factory { StubFallbackDataSource(ByteArray(0)) },
            fallbackUrl = "https://dl-z.mypikpak.com/v.mp4",
            fallbackSpecBuilder = { spec, _ -> spec },
            uriStringOf = { "pikpak-stream://id/v.mp4" },
        )
        assertEquals(100L, ds.open(fakeDataSpec()))
        var caught: Throwable? = null
        try {
            ds.read(ByteArray(16), 0, 16)
        } catch (e: IOException) {
            caught = e
        }
        assertNotNull(caught)
        assertEquals("bg-mid-stream", caught?.cause?.message)
        ds.close()
    }

    @Test
    fun sdkPlaybackSessionCloseDoesNotBlockWhileEnsureReadyHangs() {
        val requestArrived = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/drive/v1/files/f_slow") { ex ->
            requestArrived.countDown()
            releaseServer.await(5, TimeUnit.SECONDS)
            runCatching {
                val bytes = """{"kind":"drive#file","id":"f_slow","name":"slow.mkv","size":"1024"}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }
        server.start()

        val apiClient = HttpClient(OkHttp) {
            engine {
                config {
                    addInterceptor { chain ->
                        val req = chain.request()
                        val rewritten = req.url.newBuilder()
                            .scheme("http")
                            .host("127.0.0.1")
                            .port(port)
                            .build()
                        chain.proceed(req.newBuilder().url(rewritten).build())
                    }
                }
            }
            expectSuccess = false
        }
        val sessionStore = InMemorySessionStore().apply {
            runBlocking {
                save(
                    "active",
                    Session(
                        accessToken = "dummy_access",
                        refreshToken = "dummy_refresh",
                        sub = "u1",
                        expiresAt = (System.currentTimeMillis() / 1000L) + 86_400L,
                        profileId = AuthClientProfile.ANDROID_DEFAULT_ID,
                        deviceId = "dev1234567890",
                    ),
                )
            }
        }
        val client = PikPakClient(
            account = "active",
            passwordSupplier = null,
            sessionStore = sessionStore,
            httpClient = apiClient,
            cdnHttpClient = null,
            explicitDeviceId = "dev1234567890",
            authProfile = AuthClientProfile.AndroidDefault,
        )
        val playbackSession = PikPakSdkPlaybackSession(
            clientProvider = { client },
            fileId = "f_slow",
            fallbackSize = 1024L,
            cacheLevel = PlayerCacheLevel.GB1,
        )
        val workerError = AtomicReference<Throwable?>(null)
        val workerDone = CountDownLatch(1)
        try {
            thread(name = "slow-ensure-size") {
                try {
                    playbackSession.ensureSize()
                } catch (err: Throwable) {
                    workerError.set(err)
                } finally {
                    workerDone.countDown()
                }
            }
            assertTrue("Server did not receive getFile request in time", requestArrived.await(3, TimeUnit.SECONDS))
            val closeStartMs = System.currentTimeMillis()
            playbackSession.close()
            val closeElapsedMs = System.currentTimeMillis() - closeStartMs
            assertTrue("close() blocked for ${closeElapsedMs}ms while ensureReady hung", closeElapsedMs < 1_500L)
            assertTrue("ensureSize() did not unblock after close()", workerDone.await(2, TimeUnit.SECONDS))
            assertTrue("Expected IOException after close(), got ${workerError.get()}", workerError.get() is IOException)
        } finally {
            releaseServer.countDown()
            playbackSession.close()
            client.close()
            apiClient.close()
            server.stop(0)
        }
    }
}
