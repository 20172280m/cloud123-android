package com.cloud123.app.data

import com.cloud123.app.core.OnlineSubtitleConfig
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubhdSubtitleServiceTest {

    @Test
    fun parsesSimplifiedAndTraditionalSearchCardsAndDeduplicates() {
        val html = """
            <div class="bg-white shadow-sm rounded-3 mb-4">
              <div class="pt-3 pe-3 pb-2 ps-3 ps-lg-0 position-relative">
                <div class="float-start f16 fw-bold">
                  <a class="link-dark" href='/a/ks5p2K'>沙丘3</a>
                </div>
                <div class="view-text text-secondary">
                  <a href='/a/ks5p2K'>Dune_ Part Three (2026) (1080P)</a>
                </div>
                <div class="text-truncate py-2 f11">
                  <span class="rounded p-1">其他来源</span>
                  <span class="p-1 fw-bold">双语</span>
                  <span class="p-1 fw-bold">简体</span>
                  <span class="p-1 fw-bold">英语</span>
                  <span class="p-1 text-secondary">ASS</span>
                </div>
                <div class="pt-2 text-secondary f12">
                  <svg class="bi bi-download"></svg>
                  <span class='align-text-top me-3'>128</span>
                </div>
                <div class="pt-1 f12 text-secondary">
                  发布人 <a class="fw-bold text-dark" href='/u/tester'>红雨字幕组</a>
                </div>
              </div>
            </div>
            <div class="bg-white shadow-sm rounded-3 mb-4">
              <div class="pt-3 pe-3 pb-2 ps-3 ps-lg-0 position-relative">
                <div class="float-start f16 fw-bold">
                  <a href="/a/ks5p2K">Duplicate</a>
                </div>
              </div>
            </div>
            <div class="bg-white shadow-sm rounded-3 mb-4">
              <div class="pt-3 pe-3 pb-2 ps-3 ps-lg-0 position-relative">
                <div class="float-start f16 fw-bold">
                  <a href='/a/Ab12Cd'>黑暗榮耀</a>
                </div>
                <div class="view-text text-secondary">
                  <a href='/a/Ab12Cd'>The.Glory.S01E01.WEB-DL &amp; HDR</a>
                </div>
                <div class="text-truncate py-2 f11">
                  <span class="p-1 fw-bold">雙語</span>
                  <span class="p-1 fw-bold">繁體</span>
                  <span class="p-1 text-secondary">SRT</span>
                </div>
                <div class="pt-2 text-secondary f12">
                  <svg class="bi bi-download"></svg>
                  <span>1.2k</span>
                </div>
                <div class="pt-1 f12 text-secondary">
                  發布人 <a href='/u/tw'>繁中組</a>
                </div>
              </div>
            </div>
        """.trimIndent()

        val items = SubhdSubtitleService.parseSearchHtml(html, "subhdtw.com")
        assertEquals(2, items.size)
        assertEquals(OnlineSubtitleSource.SUBHD, items[0].source)
        assertEquals("ks5p2K", items[0].subhdId)
        assertEquals("ass", items[0].format)
        assertEquals("双语/简体/英文", items[0].language)
        assertEquals("https://subhdtw.com/a/ks5p2K", items[0].downloadUrl)
        assertTrue(items[0].title.contains("沙丘3"))
        assertTrue(items[0].detailText.contains("下载 128"))
        assertTrue(items[0].detailText.contains("红雨字幕组"))

        assertEquals("Ab12Cd", items[1].subhdId)
        assertEquals("srt", items[1].format)
        assertEquals("双语/繁体", items[1].language)
        assertTrue(items[1].title.contains("The.Glory.S01E01.WEB-DL & HDR"))
        assertTrue(items[1].detailText.contains("1.2k"))
        assertTrue(items[1].detailText.contains("繁中組"))
    }

    @Test
    fun summarizesNetworkReportsForAllOkPartialAndAllFailed() {
        val allOk = SubhdSubtitleService.summarizeNetworkReport(
            currentDomain = "subhd.me",
            results = listOf(
                SubhdDomainProbe("subhd.me", SubhdProbeStatus.OK, 200, 620L, "620 ms"),
                SubhdDomainProbe("subhdtw.com", SubhdProbeStatus.OK, 200, 180L, "180 ms"),
                SubhdDomainProbe("subhd.one", SubhdProbeStatus.OK, 200, 310L, "310 ms"),
            ),
        )
        assertEquals(SubhdNetworkSummaryKind.ALL_OK, allOk.summaryKind)
        assertEquals("subhdtw.com", allOk.recommendedDomain)
        assertTrue(allOk.advice.contains("subhdtw.com"))

        val partial = SubhdSubtitleService.summarizeNetworkReport(
            currentDomain = "subhd.me",
            results = listOf(
                SubhdDomainProbe("subhd.me", SubhdProbeStatus.TIMEOUT, 0, 8000L, "超时"),
                SubhdDomainProbe("subhdtw.com", SubhdProbeStatus.RATE_LIMITED, 429, 200L, "限流"),
                SubhdDomainProbe("subhd.one", SubhdProbeStatus.OK, 200, 260L, "260 ms"),
            ),
        )
        assertEquals(SubhdNetworkSummaryKind.PARTIAL_OK, partial.summaryKind)
        assertEquals("subhd.one", partial.recommendedDomain)
        assertTrue(partial.advice.contains("subhd.one"))
        assertTrue(partial.advice.contains("直连"))

        val allFailed = SubhdSubtitleService.summarizeNetworkReport(
            currentDomain = "subhd.me",
            results = listOf(
                SubhdDomainProbe("subhd.me", SubhdProbeStatus.TIMEOUT, 0, 8000L, "超时"),
                SubhdDomainProbe("subhdtw.com", SubhdProbeStatus.NETWORK_ERROR, 0, 50L, "DNS"),
                SubhdDomainProbe("subhd.one", SubhdProbeStatus.NETWORK_ERROR, 0, 50L, "RST"),
            ),
        )
        assertEquals(SubhdNetworkSummaryKind.ALL_FAILED, allFailed.summaryKind)
        assertNull(allFailed.recommendedDomain)
        assertTrue(allFailed.advice.contains("直连"))

        val allRateLimited = SubhdSubtitleService.summarizeNetworkReport(
            currentDomain = "subhd.me",
            results = listOf(
                SubhdDomainProbe("subhd.me", SubhdProbeStatus.RATE_LIMITED, 429, 100L),
                SubhdDomainProbe("subhdtw.com", SubhdProbeStatus.RATE_LIMITED, 429, 100L),
                SubhdDomainProbe("subhd.one", SubhdProbeStatus.RATE_LIMITED, 429, 100L),
            ),
        )
        assertEquals(SubhdNetworkSummaryKind.ALL_FAILED, allRateLimited.summaryKind)
        assertTrue(allRateLimited.advice.contains("限流"))
    }

    @Test
    fun extractsUtf8AndQuotedContentDispositionFilenames() {
        assertEquals(
            "沙丘3.chs.srt",
            SubhdSubtitleService.extractFilenameFromDisposition(
                "attachment; filename*=UTF-8''%E6%B2%99%E4%B8%983.chs.srt",
            ),
        )
        assertEquals(
            "movie.ass",
            SubhdSubtitleService.extractFilenameFromDisposition("attachment; filename=\"movie.ass\""),
        )
    }

    @Test
    fun probeDomainsSearchAndZipDownloadAgainstLocalServer() = runBlocking {
        val zipBytes = buildZip(
            mapOf(
                "ep01.chs.ass" to "[Script Info]\nTitle: CHS\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,你好\n",
                "ep01.eng.srt" to "1\n00:00:01,000 --> 00:00:02,000\nHello\n",
            ),
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/ok") { ex ->
                val body = "<html><title>SubHD</title></html>".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/limit") { ex ->
                ex.sendResponseHeaders(429, -1)
                ex.close()
            }
            server.createContext("/challenge") { ex ->
                val body = "<html><title>Just a moment...</title></html>".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(403, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/dl") { ex ->
                ex.responseHeaders.add("Location", "http://127.0.0.1:$port/pack.zip")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.createContext("/pack.zip") { ex ->
                ex.responseHeaders.add("Content-Disposition", "attachment; filename=\"pack.zip\"")
                ex.sendResponseHeaders(200, zipBytes.size.toLong())
                ex.responseBody.use { it.write(zipBytes) }
            }
            server.start()

            val client = OkHttpClient()
            val report = SubhdSubtitleService.probeDomains(
                currentDomain = "subhd.me",
                domains = listOf("subhd.me", "subhdtw.com", "subhd.one"),
                baseUrlOverride = { d ->
                    when (d) {
                        "subhd.me" -> "http://127.0.0.1:$port/limit"
                        "subhdtw.com" -> "http://127.0.0.1:$port/challenge"
                        else -> "http://127.0.0.1:$port/ok"
                    }
                },
                client = client,
            )
            assertEquals(SubhdNetworkSummaryKind.PARTIAL_OK, report.summaryKind)
            assertEquals(SubhdProbeStatus.RATE_LIMITED, report.results[0].status)
            assertEquals(SubhdProbeStatus.CHALLENGE_OR_BLOCKED, report.results[1].status)
            assertEquals(SubhdProbeStatus.OK, report.results[2].status)
            assertEquals("subhd.one", report.recommendedDomain)

            val dl = SubhdSubtitleService.downloadFromUrl(
                downloadUrl = "http://127.0.0.1:$port/dl",
                refererUrl = "https://subhd.one/a/ks5p2K",
                fallbackTitle = "Test",
                fallbackFormat = "srt",
                cookie = "sid=abc",
                client = client,
            )
            assertTrue(dl is OnlineSubtitleDownloadResult.ArchiveChoices)
            val choices = dl as OnlineSubtitleDownloadResult.ArchiveChoices
            assertEquals(2, choices.entries.size)
            assertEquals("ep01.chs.ass", choices.entries[0].entryName)

            assertEquals("subhd.me", OnlineSubtitleConfig().subhdDomain)
            assertEquals(3, OnlineSubtitleConfig.SUBHD_DOMAINS.size)
        } finally {
            server.stop(0)
        }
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
