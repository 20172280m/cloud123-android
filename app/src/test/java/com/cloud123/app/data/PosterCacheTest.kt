package com.cloud123.app.data

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PosterCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun validatesCustomMegabytesWithoutOverflow() {
        for (value in listOf("", "-1", "0", "1.5", "8193", "9999999999999")) assertNull(posterLimitMb(value))
        assertEquals(1, posterLimitMb("1"))
        assertEquals(512, posterLimitMb("512"))
        assertEquals(8589934592L, requireNotNull(posterLimitMb("8192")) * POSTER_MB)
    }

    @Test fun diskHitsSurviveResizingAndEvictionAndClearAreEffective() {
        val requests = AtomicInteger()
        val bytes = ByteArray(600 * 1024) { 1 }
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                    socket.use {
                        val input = it.getInputStream().bufferedReader()
                        val path = input.readLine().split(" ")[1]
                        while (!input.readLine().isNullOrEmpty()) Unit
                        requests.incrementAndGet()
                        val type = if (path == "/error") "text/html" else "image/webp"
                        val output = it.getOutputStream()
                        output.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
                            "Connection: close\r\n\r\n").toByteArray())
                        output.write(bytes)
                    }
                }
            }
            val directory = temp.newFolder()
            var disk = PosterDisk(directory, OkHttpClient(), 2)
            val host = "http://127.0.0.1:${server.localPort}"
            fun fetch(path: String) {
                disk.calls.newCall(Request.Builder().url(host + path).build()).execute().use {
                    assertEquals(bytes.size, it.body!!.bytes().size)
                }
            }
            fetch("/poster")
            fetch("/banner")
            disk.close()
            disk = PosterDisk(directory, OkHttpClient(), 2)
            // 模拟进程重启后只读预热，命中时读取原图，未命中时不允许访问服务器。
            fun offline(path: String) = Request.Builder().url(host + path)
                .cacheControl(CacheControl.FORCE_CACHE).build()
            disk.calls.newCall(offline("/poster")).execute().use {
                assertNotNull(it.cacheResponse)
                assertNull(it.networkResponse)
                assertArrayEquals(bytes, it.body!!.bytes())
            }
            disk.calls.newCall(offline("/missing")).execute().use {
                assertEquals(504, it.code)
                assertNull(it.networkResponse)
            }
            fetch("/poster")
            assertEquals(2, requests.get())
            assertTrue(disk.size() > POSTER_MB)
            // 调整前已经构造、调整后才获准执行的请求仍然可以读取缓存。
            val queued = disk.calls.newCall(offline("/poster"))
            disk.resize(1)
            queued.execute().use {
                assertNotNull(it.cacheResponse)
                assertArrayEquals(bytes, it.body!!.bytes())
            }
            assertTrue(disk.size() in 1L..POSTER_MB)
            fetch("/poster")
            assertEquals(2, requests.get())
            disk.resize(2)
            disk.calls.newCall(Request.Builder().url("$host/banner").build()).execute().use {
                // 已收到响应头、尚未读完图片，此时缩容不能打断写入或使用旧上限。
                disk.resize(1)
                assertArrayEquals(bytes, it.body!!.bytes())
            }
            disk.calls.newCall(offline("/poster")).execute().use { assertEquals(504, it.code) }
            disk.calls.newCall(offline("/banner")).execute().use { assertEquals(200, it.code) }
            assertTrue(disk.size() in 1L..POSTER_MB)
            assertEquals(3, requests.get())
            disk.resize(3)
            disk.clear()
            assertEquals(0L, disk.size())
            fetch("/poster")
            disk.remove("$host/poster")
            fetch("/poster")
            fetch("/error")
            fetch("/error")
            assertEquals(7, requests.get())
            disk.close()
            server.close()
            worker.join(1000)
        }
    }
}
