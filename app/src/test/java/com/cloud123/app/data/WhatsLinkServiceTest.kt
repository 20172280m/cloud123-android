package com.cloud123.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class WhatsLinkServiceTest {

    @Test
    fun parsesPreviewJsonWithScreenshots() {
        val json = """
            {
              "error": "",
              "type": "FOLDER",
              "file_type": "folder",
              "name": "Big Buck Bunny",
              "size": 276445467,
              "count": 3,
              "screenshots": [
                {"time": 12.5, "screenshot": "https://example.com/s1.jpg"},
                {"time": 0, "screenshot": "javascript:alert(1)"},
                {"time": 35.0, "screenshot": "https://example.com/s2.jpg"}
              ]
            }
        """.trimIndent()

        val preview = WhatsLinkService.parsePreviewJson(json)
        assertEquals("Big Buck Bunny", preview.name)
        assertEquals("FOLDER", preview.type)
        assertEquals("folder", preview.fileType)
        assertEquals(276445467L, preview.sizeBytes)
        assertEquals(3, preview.fileCount)
        assertEquals(2, preview.screenshots.size)
        assertEquals("https://example.com/s1.jpg", preview.screenshots[0].url)
        assertEquals(12.5, preview.screenshots[0].timeSec, 0.001)
    }

    @Test(expected = IllegalStateException::class)
    fun throwsOnServiceErrorField() {
        WhatsLinkService.parsePreviewJson("""{"error":"rate limit exceeded"}""")
    }

    @Test(expected = IllegalStateException::class)
    fun throwsWhenResponseIsEmptyPayload() {
        WhatsLinkService.parsePreviewJson("""{"error":"","name":"","size":0,"count":0,"screenshots":[]}""")
    }

    @Test
    fun fetchesAndCachesViaLocalHttpServer() = runBlocking {
        WhatsLinkService.clearCacheForTest()
        var requestCount = 0
        var lastQuery = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/link") { ex ->
            requestCount += 1
            lastQuery = ex.requestURI.rawQuery.orEmpty()
            val body = """{"error":"","type":"FILE","file_type":"video","name":"Demo.mp4","size":1048576,"count":1,"screenshots":[]}"""
                .toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val magnet = "magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567&dn=Demo"
            val client = OkHttpClient()
            val first = WhatsLinkService.fetchPreview(magnet, baseUrl = base, client = client)
            val second = WhatsLinkService.fetchPreview(magnet, baseUrl = base, client = client)
            assertEquals("Demo.mp4", first.name)
            assertEquals(first, second)
            assertEquals(1, requestCount)
            assertTrue(lastQuery.startsWith("url=magnet%3A"))
        } finally {
            server.stop(0)
            WhatsLinkService.clearCacheForTest()
        }
    }
}
