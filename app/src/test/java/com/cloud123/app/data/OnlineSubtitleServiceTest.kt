package com.cloud123.app.data

import com.cloud123.app.core.OnlineSubtitleConfig
import com.cloud123.app.data.guangya.GuangyaHashes
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OnlineSubtitleServiceTest {

    @Test
    fun parsesThunderResponseDedupAndPrioritizesCidAndSimplified() {
        val cid = "AABBCCDDEEFF00112233445566778899AABBCCDD"
        val json = """
            {
              "code": 0,
              "result": "ok",
              "data": [
                {
                  "cid": "0000",
                  "url": "https://example.com/en.srt",
                  "ext": "srt",
                  "name": "Movie English",
                  "languages": ["英文"]
                },
                {
                  "cid": "0000",
                  "url": "https://example.com/en.srt",
                  "ext": "srt",
                  "name": "Movie English Duplicate",
                  "languages": ["英文"]
                },
                {
                  "cid": "1111",
                  "url": "https://example.com/chs.ass",
                  "ext": "ass",
                  "name": "Movie CHS",
                  "languages": ["简体", "双语"],
                  "extra_name": "BluRay"
                },
                {
                  "cid": "aabbccddeeff00112233445566778899aabbccdd",
                  "url": "https://example.com/exact.srt",
                  "ext": "srt",
                  "name": "Movie Exact Match",
                  "languages": ["繁体"]
                },
                {
                  "cid": "2222",
                  "url": "https://example.com/bad.sup",
                  "ext": "sup",
                  "name": "Bitmap Subtitle",
                  "languages": ["简体"]
                }
              ]
            }
        """.trimIndent()

        val items = OnlineSubtitleService.parseThunderResponse(json, cid)
        assertEquals(3, items.size)
        assertEquals("Movie Exact Match", items[0].title)
        assertTrue(items[0].isHashMatch)
        assertEquals("Movie CHS", items[1].title)
        assertFalse(items[1].isHashMatch)
        assertEquals("简体/双语", items[1].language)
        assertTrue(items[1].detailText.contains("BluRay"))
        assertEquals("Movie English", items[2].title)
    }

    @Test
    fun parsesAssrtSearchAndDetailResponsesAndHandlesErrors() {
        val searchJson = """
            {
              "status": 0,
              "sub": {
                "keyword": "Onslaught",
                "result": "ok",
                "subs": [
                  {
                    "id": 987654,
                    "native_name": "猛攻.Onslaught.2026.简英双语",
                    "videoname": "Onslaught.2026.2160p",
                    "subtype": "ASS/SRT",
                    "lang": { "desc": "双语", "lang": 3 }
                  },
                  {
                    "id": "12345",
                    "native_name": "",
                    "videoname": "Fallback Video Name",
                    "subtype": "srt",
                    "lang": { "desc": "简体" }
                  },
                  {
                    "id": "12345",
                    "native_name": "Duplicate Entry",
                    "videoname": "Fallback Video Name",
                    "subtype": "srt",
                    "lang": { "desc": "简体" }
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = OnlineSubtitleService.parseAssrtSearchResponse(searchJson)
        assertEquals(2, parsed.size)
        assertEquals("987654", parsed[0].assrtId)
        assertEquals("ass", parsed[0].format)
        assertEquals("双语", parsed[0].language)
        assertEquals("Fallback Video Name", parsed[1].title)

        val noResult = OnlineSubtitleService.parseAssrtSearchResponse("""{"status": 20900, "errmsg": "no result"}""")
        assertTrue(noResult.isEmpty())

        var invalidTokenThrown = false
        try {
            OnlineSubtitleService.parseAssrtSearchResponse("""{"status": 20001, "errmsg": "invalid token"}""")
        } catch (err: IllegalStateException) {
            invalidTokenThrown = err.message.orEmpty().contains("Token")
        }
        assertTrue(invalidTokenThrown)

        val detail = OnlineSubtitleService.parseAssrtDetailResponse(
            """{"status": 0, "sub": {"subs": [{"id": 987654, "filename": "pack.zip", "url": "https://file.assrt.net/download/pack.zip"}]}}""",
        )
        assertEquals("https://file.assrt.net/download/pack.zip", detail.first)
        assertEquals("pack.zip", detail.second)
    }

    @Test
    fun validatesAndDecodesUtf8Utf16AndGb18030AndRejectsBadPayloads() {
        val srtText = "1\n00:00:01,000 --> 00:00:03,000\n你好，世界！\n"
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + srtText.toByteArray(Charsets.UTF_16LE)
        val decodedUtf16 = String(OnlineSubtitleService.validateAndConvertToUtf8(utf16LeBom, "srt", "text/plain"), Charsets.UTF_8)
        assertTrue(decodedUtf16.contains("你好，世界！"))

        val gbBytes = srtText.toByteArray(Charset.forName("GB18030"))
        val decodedGb = String(OnlineSubtitleService.validateAndConvertToUtf8(gbBytes, "srt", null), Charsets.UTF_8)
        assertTrue(decodedGb.contains("你好，世界！"))

        val htmlErr = "<html><body>404 Not Found</body></html>".toByteArray(Charsets.UTF_8)
        assertTrue(runCatching { OnlineSubtitleService.validateAndConvertToUtf8(htmlErr, "srt", "text/html") }.isFailure)

        val zipMagic = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0, 0, 0, 0, 0, 0)
        assertTrue(runCatching { OnlineSubtitleService.validateAndConvertToUtf8(zipMagic, "srt", null) }.isFailure)

        val rarMagic = byteArrayOf('R'.code.toByte(), 'a'.code.toByte(), 'r'.code.toByte(), '!'.code.toByte(), 0x1A, 0x07, 0x00, 0x00)
        assertTrue(OnlineSubtitleService.isRarBytes(rarMagic))
    }

    @Test
    fun extractsZipArchiveAndSortsSimplifiedFirst() {
        val zipBytes = buildZip(
            mapOf(
                "__MACOSX/._junk.srt" to "1\n00:00:01,000 --> 00:00:02,000\njunk\n",
                "folder/Movie.eng.srt" to "1\n00:00:01,000 --> 00:00:02,000\nHello\n",
                "folder/Movie.chs.ass" to "[Script Info]\nTitle: Test\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,你好\n",
                "folder/readme.txt" to "not a subtitle",
            ),
        )
        val entries = OnlineSubtitleService.extractSubtitlesFromZip(zipBytes)
        assertEquals(2, entries.size)
        assertEquals("Movie.chs.ass", entries[0].entryName)
        assertEquals("ass", entries[0].format)
        assertEquals("Movie.eng.srt", entries[1].entryName)
        assertEquals("srt", entries[1].format)
    }

    @Test
    fun endToEndSearchWithRangeCidAndAssrtRedirectZipDownload() = runBlocking {
        val syntheticVideo = ByteArray(100_000) { idx -> (idx * 31 and 0xFF).toByte() }
        val expectedCid = GuangyaHashes.calculate(syntheticVideo.size.toLong()) { ByteArrayInputStream(syntheticVideo) }.cid
        val zipPayload = buildZip(
            mapOf(
                "sub.chs.srt" to "1\n00:00:01,000 --> 00:00:02,000\n简体字幕\n",
                "sub.eng.srt" to "1\n00:00:01,000 --> 00:00:02,000\nEnglish line\n",
            ),
        )
        var sawRefererOnRedirectTarget = false
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/video.mkv") { ex ->
                val range = ex.requestHeaders.getFirst("Range")
                if (range != null && range.startsWith("bytes=")) {
                    val parts = range.removePrefix("bytes=").split("-")
                    val start = parts[0].toInt()
                    val end = parts[1].toInt().coerceAtMost(syntheticVideo.lastIndex)
                    val slice = syntheticVideo.copyOfRange(start, end + 1)
                    ex.responseHeaders.add("Content-Range", "bytes $start-$end/${syntheticVideo.size}")
                    ex.sendResponseHeaders(206, slice.size.toLong())
                    ex.responseBody.use { it.write(slice) }
                } else {
                    ex.sendResponseHeaders(416, -1)
                    ex.close()
                }
            }
            server.createContext("/oracle/subtitle") { ex ->
                val body = """
                    {"code":0,"data":[{"cid":"$expectedCid","url":"http://127.0.0.1:$port/thunder.srt","ext":"srt","name":"Exact Thunder","languages":["简体"]}]}
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/v1/sub/search") { ex ->
                val body = """
                    {"status":0,"sub":{"subs":[{"id":42,"native_name":"Assrt Pack","videoname":"video","subtype":"srt","lang":{"desc":"双语"}}]}}
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/v1/sub/detail") { ex ->
                val body = """
                    {"status":0,"sub":{"subs":[{"id":42,"filename":"pack.zip","url":"http://127.0.0.1:$port/redir"}]}}
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/redir") { ex ->
                ex.responseHeaders.add("Location", "http://127.0.0.1:$port/pack.zip")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.createContext("/pack.zip") { ex ->
                sawRefererOnRedirectTarget = ex.requestHeaders.getFirst("Referer") == "https://assrt.net/"
                ex.sendResponseHeaders(200, zipPayload.size.toLong())
                ex.responseBody.use { it.write(zipPayload) }
            }
            server.start()

            val client = OkHttpClient()
            val result = OnlineSubtitleService.searchAll(
                query = "video",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = true, assrtApiToken = "tok123", subhdEnabled = false),
                videoUrl = "http://127.0.0.1:$port/video.mkv",
                fileSize = syntheticVideo.size.toLong(),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                assrtBaseUrl = "http://127.0.0.1:$port/v1",
                client = client,
            )
            assertEquals(expectedCid, result.computedCid)
            assertEquals(2, result.items.size)
            assertTrue(result.items[0].isHashMatch)
            assertEquals(OnlineSubtitleSource.THUNDER, result.items[0].source)
            assertEquals(OnlineSubtitleSource.ASSRT, result.items[1].source)

            val downloaded = OnlineSubtitleService.downloadSubtitle(
                candidate = result.items[1],
                assrtToken = "tok123",
                assrtBaseUrl = "http://127.0.0.1:$port/v1",
                client = client,
            )
            assertTrue(sawRefererOnRedirectTarget)
            assertTrue(downloaded is OnlineSubtitleDownloadResult.ArchiveChoices)
            val choices = downloaded as OnlineSubtitleDownloadResult.ArchiveChoices
            assertEquals(2, choices.entries.size)
            assertEquals("sub.chs.srt", choices.entries[0].entryName)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun partialFailureStillReturnsHealthyProviderWithWarning() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/oracle/subtitle") { ex ->
                ex.sendResponseHeaders(500, -1)
                ex.close()
            }
            server.createContext("/v1/sub/search") { ex ->
                val body = """
                    {"status":0,"sub":{"subs":[{"id":7,"native_name":"Assrt Rescue","subtype":"ass","lang":{"desc":"简体"}}]}}
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()

            val result = OnlineSubtitleService.searchAll(
                query = "rescue",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = true, assrtApiToken = "tok", subhdEnabled = false),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                assrtBaseUrl = "http://127.0.0.1:$port/v1",
                client = OkHttpClient(),
            )
            assertEquals(1, result.items.size)
            assertEquals("Assrt Rescue", result.items[0].title)
            assertTrue(result.warnings.any { it.contains("迅雷") })

            // Missing Assrt token while Thunder works should NOT emit a yellow warning banner
            val thunderOnly = OnlineSubtitleService.searchAll(
                query = "rescue",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = true, assrtApiToken = "", subhdEnabled = false),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                assrtBaseUrl = "http://127.0.0.1:$port/v1",
                client = OkHttpClient(),
            )
            assertFalse(thunderOnly.warnings.any { it.contains("伪射手") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun pikpakCloudSubtitlesMergePriorityFailureAndDirectDownload() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            val srtBytes = "1\n00:00:01,000 --> 00:00:03,000\n你好，世界\n".toByteArray(Charsets.UTF_8)
            server.createContext("/pikpak.srt") { ex ->
                ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                ex.sendResponseHeaders(200, srtBytes.size.toLong())
                ex.responseBody.use { it.write(srtBytes) }
            }
            server.createContext("/oracle/subtitle") { ex ->
                val body = """
                    {"code":0,"data":[{"cid":"0000","url":"http://127.0.0.1:$port/thunder.srt","ext":"srt","name":"Thunder Fallback","languages":["简体"]}]}
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()

            val pikpakCandidate = OnlineSubtitleCandidate(
                id = "pikpak:1",
                source = OnlineSubtitleSource.PIKPAK,
                title = "Official Cloud Sub",
                format = "srt",
                language = "简体",
                isHashMatch = true,
                detailText = "用户上传",
                downloadUrl = "http://127.0.0.1:$port/pikpak.srt",
            )
            val client = OkHttpClient()

            // Merged with Thunder: PikPak exact GCID match stays first
            val merged = OnlineSubtitleService.searchAll(
                query = "movie",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = false, subhdEnabled = false),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                client = client,
                pikpakFetcher = { listOf(pikpakCandidate) },
            )
            assertEquals(2, merged.items.size)
            assertEquals(OnlineSubtitleSource.PIKPAK, merged.items[0].source)
            assertTrue(merged.items[0].isHashMatch)

            // Empty query still fetches PikPak cloud subtitles without requiring keyword
            val emptyQuery = OnlineSubtitleService.searchAll(
                query = "",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = false, subhdEnabled = false),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                client = client,
                pikpakFetcher = { listOf(pikpakCandidate) },
            )
            assertEquals(1, emptyQuery.items.size)
            assertEquals(OnlineSubtitleSource.PIKPAK, emptyQuery.items[0].source)
            assertTrue(emptyQuery.warnings.isEmpty())

            // PikPak failure emits warning without hiding Thunder results
            val partial = OnlineSubtitleService.searchAll(
                query = "movie",
                config = OnlineSubtitleConfig(thunderEnabled = true, assrtEnabled = false, subhdEnabled = false),
                thunderSearchUrl = "http://127.0.0.1:$port/oracle/subtitle",
                client = client,
                pikpakFetcher = { error("timeout") },
            )
            assertEquals(1, partial.items.size)
            assertEquals(OnlineSubtitleSource.THUNDER, partial.items[0].source)
            assertTrue(partial.warnings.any { it.contains("PikPak") })

            // Direct download validates UTF-8 SRT cleanly
            val downloaded = OnlineSubtitleService.downloadSubtitle(pikpakCandidate, client = client)
            assertTrue(downloaded is OnlineSubtitleDownloadResult.Single)
            val single = downloaded as OnlineSubtitleDownloadResult.Single
            assertEquals("Official Cloud Sub.srt", single.fileName)
            assertEquals("srt", single.format)
            assertTrue(String(single.utf8Bytes, Charsets.UTF_8).contains("你好，世界"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun extractFormatUsesExtensionAndWordBoundaries() {
        assertEquals("ass", OnlineSubtitleService.extractFormat("ASS/SRT"))
        assertEquals("srt", OnlineSubtitleService.extractFormat("Glass.2019.srt"))
        assertEquals("vtt", OnlineSubtitleService.extractFormat("Movie (VTT)"))
        assertEquals(null, OnlineSubtitleService.extractFormat("Glass"))
        assertEquals(null, OnlineSubtitleService.extractFormat("Classic.2010.mkv"))
        assertEquals(null, OnlineSubtitleService.extractFormat("Message.from.Mars"))
    }

    private fun buildZip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
