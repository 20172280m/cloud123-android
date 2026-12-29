package com.cloud123.app.data

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class ExtImageDecoderTest {

    @Test
    fun detectsStandardImageMagicAndDecodesSingleByteXorSafely() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01)
        val webp = "RIFF\u0010\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1)

        assertTrue(ExtImageDecoder.isStandardImage(jpeg))
        assertEquals("image/jpeg", ExtImageDecoder.detectMimeType(jpeg))
        assertTrue(ExtImageDecoder.isStandardImage(png))
        assertEquals("image/png", ExtImageDecoder.detectMimeType(png))
        assertTrue(ExtImageDecoder.isStandardImage(webp))
        assertEquals("image/webp", ExtImageDecoder.detectMimeType(webp))

        val key = 0x5A
        val encoded = ByteArray(jpeg.size + 1).apply {
            this[0] = key.toByte()
            for (i in jpeg.indices) this[i + 1] = (jpeg[i].toInt() xor key).toByte()
        }
        assertFalse(ExtImageDecoder.isStandardImage(encoded))
        assertArrayEquals(jpeg, ExtImageDecoder.decodeSingleByteXor(encoded))

        // 明文图片原样返回，非图片随机字节返回 null 不损坏响应
        assertArrayEquals(png, ExtImageDecoder.decodeSingleByteXor(png))
        assertNull(ExtImageDecoder.decodeSingleByteXor("not an image".toByteArray()))
        assertNull(ExtImageDecoder.decodeSingleByteXor(byteArrayOf(0x01)))
    }

    @Test
    fun rewritesUrlWithCustomMirrorPrefixAndIgnoresInvalidValues() {
        assertEquals(
            "https://mirror.example.test/prefix/covers/ab/ab12.jpg?v=2",
            ExtImageDecoder.rewriteWithMirrorPrefix(
                "https://origin.example.test/covers/ab/ab12.jpg?v=2",
                "https://mirror.example.test/prefix/",
            ),
        )
        assertEquals(
            "https://origin.example.test/covers/ab/ab12.jpg",
            ExtImageDecoder.rewriteWithMirrorPrefix(
                "https://origin.example.test/covers/ab/ab12.jpg",
                "",
            ),
        )
        assertEquals(
            "https://origin.example.test/covers/ab/ab12.jpg",
            ExtImageDecoder.rewriteWithMirrorPrefix(
                "https://origin.example.test/covers/ab/ab12.jpg",
                "ftp://mirror.example.test",
            ),
        )
        assertEquals(
            "https://mirror.example.test/prefix/covers/ab/ab12.jpg",
            ExtImageDecoder.rewriteWithMirrorPrefix(
                "https://mirror.example.test/prefix/covers/ab/ab12.jpg",
                "https://mirror.example.test/prefix",
            ),
        )
    }

    @Test
    fun interceptorStripsInternalHeaderAndDecodesXorResponse() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22, 0x33)
        val key = 0x3C
        val obfuscated = ByteArray(jpeg.size + 1).apply {
            this[0] = key.toByte()
            for (i in jpeg.indices) this[i + 1] = (jpeg[i].toInt() xor key).toByte()
        }
        val seenHeader = AtomicReference<String?>("UNSET")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/obf.bin") { ex ->
            seenHeader.set(ex.requestHeaders.getFirst(ExtImageDecoder.HEADER_XOR_DECODE))
            ex.responseHeaders.add("Content-Type", "application/octet-stream")
            ex.sendResponseHeaders(200, obfuscated.size.toLong())
            ex.responseBody.use { it.write(obfuscated) }
        }
        server.createContext("/plain.jpg") { ex ->
            ex.responseHeaders.add("Content-Type", "image/jpeg")
            ex.sendResponseHeaders(200, jpeg.size.toLong())
            ex.responseBody.use { it.write(jpeg) }
        }
        server.start()
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(ExtImageDecoder.singleByteXorInterceptor)
                .build()
            val port = server.address.port

            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/obf.bin")
                    .header(ExtImageDecoder.HEADER_XOR_DECODE, "1")
                    .build(),
            ).execute().use { res ->
                assertEquals(200, res.code)
                assertNull(seenHeader.get())
                assertEquals("image/jpeg", res.header("Content-Type"))
                assertArrayEquals(jpeg, res.body?.bytes())
            }

            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/plain.jpg")
                    .header(ExtImageDecoder.HEADER_XOR_DECODE, "1")
                    .build(),
            ).execute().use { res ->
                assertEquals(200, res.code)
                assertArrayEquals(jpeg, res.body?.bytes())
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun interceptorFallsBackToOriginUrlWhenMirrorReturns404() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x42)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val seenFbHeader = AtomicReference<String?>("UNSET")
        server.createContext("/mirror/missing.png") { ex ->
            seenFbHeader.set(ex.requestHeaders.getFirst(ExtImageDecoder.HEADER_FALLBACK_URL))
            ex.sendResponseHeaders(404, 0)
            ex.responseBody.close()
        }
        server.createContext("/missing.png") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, png.size.toLong())
            ex.responseBody.use { it.write(png) }
        }
        server.start()
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(ExtImageDecoder.singleByteXorInterceptor)
                .build()
            val port = server.address.port
            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/mirror/missing.png")
                    .header(ExtImageDecoder.HEADER_XOR_DECODE, "1")
                    .header(ExtImageDecoder.HEADER_FALLBACK_URL, "http://127.0.0.1:$port/missing.png")
                    .build(),
            ).execute().use { res ->
                assertEquals(200, res.code)
                assertNull(seenFbHeader.get())
                assertArrayEquals(png, res.body?.bytes())
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun interceptorStripsConditionalHeadersAndReplacesStaleExpiryForDecodedImages() {
        val rawJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22, 0x33)
        val key: Byte = 0x5A
        val obfuscated = ByteArray(rawJpeg.size + 1)
        obfuscated[0] = key
        for (i in rawJpeg.indices) obfuscated[i + 1] = (rawJpeg[i].toInt() xor key.toInt()).toByte()

        val sawConditional = AtomicReference<String?>("UNSET")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/covers/a.jpg") { ex ->
            val inm = ex.requestHeaders.getFirst("If-None-Match")
            if (inm != null) {
                sawConditional.set(inm)
                ex.sendResponseHeaders(304, -1)
                ex.close()
                return@createContext
            }
            ex.responseHeaders.add("ETag", "\"abc123\"")
            ex.responseHeaders.add("expires", "Mon, 01 Dec 2020 00:00:00 GMT")
            ex.sendResponseHeaders(200, obfuscated.size.toLong())
            ex.responseBody.use { it.write(obfuscated) }
        }
        server.start()
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(ExtImageDecoder.singleByteXorInterceptor)
                .build()
            val port = server.address.port
            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/covers/a.jpg")
                    .header(ExtImageDecoder.HEADER_XOR_DECODE, "1")
                    .header("If-None-Match", "\"abc123\"")
                    .build(),
            ).execute().use { res ->
                assertEquals(200, res.code)
                assertEquals("UNSET", sawConditional.get())
                assertNull(res.header("expires"))
                assertEquals("public, max-age=86400", res.header("Cache-Control"))
                assertArrayEquals(rawJpeg, res.body?.bytes())
            }
        } finally {
            server.stop(0)
        }
    }
}
