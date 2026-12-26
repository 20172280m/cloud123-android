package com.cloud123.app.data

import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.data.guangya.GuangyaFastTransferEntry
import com.cloud123.app.data.guangya.GuangyaFastTransferOptions
import com.cloud123.app.data.guangya.GuangyaHashes
import com.cloud123.app.model.PanFile
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest

class PikPakToGuangyaTransferTest {

    private fun file(
        id: String,
        name: String,
        isFolder: Boolean = false,
        size: Long = 1024L,
        etag: String = "",
        parentId: String = "0",
    ) = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = if (isFolder) 0L else size,
        downloadSize = if (isFolder) 0L else size,
        modifiedAt = 0L,
        createdAt = 0L,
        isSystem = false,
        parentId = parentId,
        etag = etag,
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    private val gcidA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val gcidB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    private val cidA = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC"

    @Test
    fun planSelectionExpandsFoldersDedupesAndHandlesCycles() = runBlocking {
        val rootDir = file("d1", "Movies", isFolder = true)
        val subDir = file("d2", "Sub", isFolder = true, parentId = "d1")
        val f1 = file("f1", "a.mkv", size = 100L, etag = gcidA, parentId = "d2")
        val bad = file("f2", "../escape.mkv", size = 10L, etag = gcidB, parentId = "d1")
        val source = object : PikPakTransferSource {
            override suspend fun listAll(folderId: String): List<PanFile> = when (folderId) {
                "d1" -> listOf(subDir, bad, rootDir) // includes cycle back to d1
                "d2" -> listOf(f1)
                else -> emptyList()
            }
            override suspend fun info(fileId: String): PanFile? = null
            override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
        }
        val target = FakeGuangyaTarget()
        val transfer = PikPakToGuangyaTransfer(source, target, cidProber = { _, _ -> "" })

        val plan = transfer.planSelection(listOf(rootDir, rootDir))
        assertEquals(1, plan.entries.size)
        assertEquals("Movies/Sub/a.mkv", plan.entries[0].relativePath)
        assertEquals(1, plan.skippedInvalid)
    }

    @Test
    fun executePlanRefreshesMissingGcidFallbackCidAndExportOnly() = runBlocking {
        val noEtag = file("f1", "video.mkv", size = 2048L, etag = "")
        val badGcid = file("f2", "broken.mkv", size = 100L, etag = "not-a-gcid")
        val emptyFile = file("f3", "empty.txt", size = 0L, etag = gcidB)
        val probeFailed = file("f4", "noprobe.mkv", size = 5000L, etag = gcidB)
        val probedUrls = mutableListOf<String>()

        val source = object : PikPakTransferSource {
            override suspend fun listAll(folderId: String): List<PanFile> = emptyList()
            override suspend fun info(fileId: String): PanFile? = when (fileId) {
                "f1" -> noEtag.copy(etag = gcidA)
                else -> null
            }
            override suspend fun directDownloadUrls(file: PanFile): List<String> = when (file.id) {
                "f1" -> listOf("https://cdn1.example/bad", "https://cdn2.example/good")
                "f4" -> listOf("https://cdn.example/fail")
                else -> emptyList()
            }
        }
        val prober = object : PikPakCidProber {
            override suspend fun computeCid(url: String, size: Long): String {
                probedUrls += url
                if (url.contains("good")) return cidA.lowercase()
                throw IOException("range denied")
            }
        }
        val target = FakeGuangyaTarget()
        val transfer = PikPakToGuangyaTransfer(source, target, prober)
        val plan = PikPakToGuangyaPlan(
            listOf(
                PikPakToGuangyaPlannedFile("video.mkv", noEtag),
                PikPakToGuangyaPlannedFile("broken.mkv", badGcid),
                PikPakToGuangyaPlannedFile("empty.txt", emptyFile),
                PikPakToGuangyaPlannedFile("noprobe.mkv", probeFailed),
            ),
        )

        val result = transfer.executePlan(
            plan = plan,
            targetParentId = "0",
            options = PikPakToGuangyaOptions(includeCidProbe = true),
            requiresGuangyaTarget = false,
        )
        assertEquals(0, target.importCalls)
        assertEquals(4, result.total)
        assertEquals(1, result.missingGcidCount)
        assertEquals(3, result.readyExportCount)
        assertEquals(3, result.resolvedEntries.size)
        // f1 tried bad URL then succeeded on good URL
        assertEquals(gcidA.uppercase(), result.resolvedEntries[0].gcid)
        assertEquals(cidA, result.resolvedEntries[0].cid)
        // empty file got EMPTY_SHA1 without HTTP probing
        assertEquals(GuangyaHashes.EMPTY_SHA1_HEX_UPPER, result.resolvedEntries[1].cid)
        assertFalse(probedUrls.any { it.contains("empty") })
        // f4 kept GCID even when CID probe failed
        assertEquals(gcidB.uppercase(), result.resolvedEntries[2].gcid)
        assertEquals("", result.resolvedEntries[2].cid)
        assertTrue(result.items.any { it.path == "noprobe.mkv" && it.message.contains("仅用 GCID") })
        assertTrue(transfer.buildExportJson(result.resolvedEntries).contains(gcidA.uppercase()))
    }

    @Test
    fun executePlanImportsMapsOutcomesAndRespectsOptions() = runBlocking {
        val fHit = file("f1", "hit.mkv", size = 100L, etag = gcidA)
        val fMiss = file("f2", "miss.mkv", size = 200L, etag = gcidB)
        val fSkip = file("f3", "dup.mkv", size = 300L, etag = gcidA)
        val fUnk = file("f4", "unk.mkv", size = 400L, etag = gcidB)
        val fFail = file("f5", "fail.mkv", size = 500L, etag = gcidA)
        var urlCalls = 0
        val source = object : PikPakTransferSource {
            override suspend fun listAll(folderId: String): List<PanFile> = emptyList()
            override suspend fun info(fileId: String): PanFile? = null
            override suspend fun directDownloadUrls(file: PanFile): List<String> {
                urlCalls++
                return emptyList()
            }
        }
        val target = FakeGuangyaTarget { entries, _, opts ->
            assertFalse(opts.skipExisting)
            assertTrue(opts.createDirectories)
            FastlinkImportResult(
                items = listOf(
                    FastlinkImportItemResult(entries[0].toFastlinkEntry(), FastlinkImportStatus.SUCCESS, "GCID 秒传命中"),
                    FastlinkImportItemResult(entries[1].toFastlinkEntry(), FastlinkImportStatus.MISS, "未命中"),
                    FastlinkImportItemResult(entries[2].toFastlinkEntry(), FastlinkImportStatus.SKIPPED, "同名跳过"),
                    FastlinkImportItemResult(entries[3].toFastlinkEntry(), FastlinkImportStatus.UNKNOWN, "超时待核对"),
                    FastlinkImportItemResult(entries[4].toFastlinkEntry(), FastlinkImportStatus.FAILED, "配额不足"),
                ),
            )
        }
        val transfer = PikPakToGuangyaTransfer(source, target, cidProber = { _, _ -> "" })
        val plan = PikPakToGuangyaPlan(
            listOf(fHit, fMiss, fSkip, fUnk, fFail).map { PikPakToGuangyaPlannedFile(it.name, it) },
        )

        val res = transfer.executePlan(
            plan = plan,
            targetParentId = "dir-gy",
            options = PikPakToGuangyaOptions(
                includeCidProbe = false,
                duplicatePolicy = PikPakToGuangyaDuplicatePolicy.RENAME,
            ),
            requiresGuangyaTarget = true,
        )
        assertEquals(0, urlCalls)
        assertEquals(1, res.fastHitCount)
        assertEquals(1, res.missCount)
        assertEquals(1, res.skippedDuplicateCount)
        assertEquals(1, res.unknownCount)
        assertEquals(1, res.failedCount)
        assertEquals("dir-gy", target.lastTargetFolderId)

        // Auth expired returns abortedReason while keeping resolvedEntries for JSON export
        val expiredTransfer = PikPakToGuangyaTransfer(
            source,
            FakeGuangyaTarget { _, _, _ -> throw AuthExpiredException("光鸭登录已过期") },
            cidProber = { _, _ -> "" },
        )
        val aborted = expiredTransfer.executePlan(
            plan = PikPakToGuangyaPlan(listOf(PikPakToGuangyaPlannedFile("hit.mkv", fHit))),
            targetParentId = "0",
            options = PikPakToGuangyaOptions(includeCidProbe = false),
            requiresGuangyaTarget = true,
        )
        assertTrue(aborted.abortedReason.contains("过期"))
        assertEquals(1, aborted.resolvedEntries.size)
    }

    @Test
    fun okHttpCidProberMatchesGuangyaHashRangesAndRejectsFull200ForMidRange() = runBlocking {
        val data = ByteArray(100_000) { ((it * 31) and 0xFF).toByte() }
        val expectedCid = GuangyaHashes.computeCidFromRanges(data.size.toLong()) { start, end ->
            data.copyOfRange(start.toInt(), end.toInt() + 1)
        }
        val smallData = ByteArray(1024) { (it and 0xFF).toByte() }
        val expectedSmallCid = MessageDigest.getInstance("SHA-1").digest(smallData)
            .joinToString("") { "%02X".format(it) }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/large") { ex ->
                val range = ex.requestHeaders.getFirst("Range").removePrefix("bytes=").split("-")
                val s = range[0].toInt()
                val e = range[1].toInt()
                val slice = data.copyOfRange(s, e + 1)
                ex.responseHeaders.add("Content-Range", "bytes $s-$e/${data.size}")
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.use { it.write(slice) }
            }
            server.createContext("/small") { ex ->
                ex.sendResponseHeaders(206, smallData.size.toLong())
                ex.responseBody.use { it.write(smallData) }
            }
            server.createContext("/bad200") { ex ->
                ex.sendResponseHeaders(200, data.size.toLong())
                ex.responseBody.use { it.write(data) }
            }
            server.start()

            val prober = OkHttpPikPakCidProber(OkHttpClient())
            assertEquals(expectedCid, prober.computeCid("http://127.0.0.1:$port/large", data.size.toLong()))
            assertEquals(expectedSmallCid, prober.computeCid("http://127.0.0.1:$port/small", smallData.size.toLong()))
            var threw = false
            try {
                prober.computeCid("http://127.0.0.1:$port/bad200", data.size.toLong())
            } catch (_: IOException) {
                threw = true
            }
            assertTrue("Expected IOException when mid-range returns HTTP 200", threw)
        } finally {
            server.stop(0)
        }
    }

    private class FakeGuangyaTarget(
        private val handler: (List<GuangyaFastTransferEntry>, String, GuangyaFastTransferOptions) -> FastlinkImportResult =
            { _, _, _ -> FastlinkImportResult(emptyList()) },
    ) : GuangyaFlashImportTarget {
        var importCalls = 0
        var lastTargetFolderId = ""
        override suspend fun importEntries(
            entries: List<GuangyaFastTransferEntry>,
            targetFolderId: String,
            options: GuangyaFastTransferOptions,
            onProgress: (done: Int, total: Int, name: String) -> Unit,
        ): FastlinkImportResult {
            importCalls++
            lastTargetFolderId = targetFolderId
            return handler(entries, targetFolderId, options)
        }

        override fun buildExportJson(entries: List<GuangyaFastTransferEntry>): String =
            entries.joinToString(",") { it.gcid }
    }
}
