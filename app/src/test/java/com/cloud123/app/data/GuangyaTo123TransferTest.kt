package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.model.PanFile
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class GuangyaTo123TransferTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun md5ParsingRejectsGcidWeakAndMultipartEtags() {
        val sampleMd5 = "0123456789ABCDEF0123456789ABCDEF"
        val sampleLower = "0123456789abcdef0123456789abcdef"
        val gcid = "0123456789abcdef0123456789abcdef01234567"

        assertNull(GuangyaTo123Transfer.normalizeMd5Hex(gcid))
        assertNull(GuangyaTo123Transfer.normalizeMd5Hex("$sampleLower-4"))
        assertEquals(sampleLower, GuangyaTo123Transfer.normalizeMd5Hex("\"$sampleMd5\""))

        // Weak ETag & multipart ETag must be rejected, Content-MD5 Base64 decoded accurately
        assertNull(
            GuangyaTo123Transfer.extractMd5FromHttpHeaders(
                mapOf("ETag" to "W/\"$sampleLower\""),
            ),
        )
        assertNull(
            GuangyaTo123Transfer.extractMd5FromHttpHeaders(
                mapOf("ETag" to "\"$sampleLower-3\""),
            ),
        )
        assertEquals(
            sampleLower,
            GuangyaTo123Transfer.extractMd5FromHttpHeaders(
                mapOf("ETag" to "\"$sampleMd5\""),
            ),
        )

        val payloadBytes = "guangya-to-123".toByteArray()
        val digestBytes = MessageDigest.getInstance("MD5").digest(payloadBytes)
        val expectedHex = digestBytes.joinToString("") { "%02x".format(it) }
        val b64 = Base64.getEncoder().encodeToString(digestBytes)
        assertEquals(
            expectedHex,
            GuangyaTo123Transfer.extractMd5FromHttpHeaders(
                mapOf("Content-MD5" to b64, "ETag" to "\"$expectedHex-2\""),
            ),
        )

        // extractExplicitMd5FromJson ignores GCID/SHA1 and returns nested 32-hex MD5
        val detailJson = json.parseToJsonElement(
            """
            {
              "gcid": "$gcid",
              "sha1": "$gcid",
              "data": {
                "fileInfo": {
                  "gcid": "$gcid",
                  "fileMd5": "$sampleMd5"
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject
        assertEquals(sampleLower, GuangyaTo123Transfer.extractExplicitMd5FromJson(detailJson))
    }

    @Test
    fun metadataMd5FastHits123WithoutStreamingAndExportsValidFastlinks() = runBlocking {
        val sampleMd5 = "0123456789abcdef0123456789abcdef"
        val file = panFile(
            id = "gy_1",
            name = "SmallNote.txt",
            isFolder = false,
            size = 1024L,
            etag = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", // 列表行给的是 40 位 GCID
            parentId = "0",
        )
        val source = FakeGuangyaSource(
            details = mapOf(
                "gy_1" to (json.parseToJsonElement("""{"fileSize":1024,"md5":"$sampleMd5"}""") as JsonObject),
            ),
        )
        val target = Fake123Target(reuseMd5s = setOf(sampleMd5))
        val transport = FakeByteTransport()
        val engine = GuangyaTo123Transfer(source, target, transport)

        val plan = engine.planSelection(listOf(file))
        val result = engine.executePlan(plan, targetParentId = "0", options = GuangyaTo123Options(allowStreamHash = true))

        assertEquals(1, result.total)
        assertEquals(1, result.fastHitCount)
        assertEquals(0, transport.headCalls)
        assertEquals(0, transport.streamDigestCalls)
        assertEquals(GuangyaMd5Source.METADATA, result.items.single().md5Source)

        val (linkText, jsonText) = GuangyaTo123Transfer.formatAs123Fastlinks(result.resolvedEntries)
        val parsedLink = parseFastlinkInput(linkText)
        val parsedJson = parseFastlinkInput(jsonText)
        assertEquals(1, parsedLink.files.size)
        assertEquals(sampleMd5, parsedLink.files.single().etag)
        assertEquals("SmallNote.txt", parsedLink.files.single().path)
        assertEquals(1024L, parsedLink.files.single().size)
        assertEquals(1, parsedJson.files.size)
        assertEquals(sampleMd5, parsedJson.files.single().etag)
    }

    @Test
    fun httpHeadContentMd5FastHitsWithoutStreamingWhileMultipartEtagRespectsStreamToggle() = runBlocking {
        val b = "head-content-md5-payload".toByteArray()
        val md5Bytes = MessageDigest.getInstance("MD5").digest(b)
        val md5Hex = md5Bytes.joinToString("") { "%02x".format(it) }
        val b64 = Base64.getEncoder().encodeToString(md5Bytes)

        val fHead = panFile("f_head", "HeadOk.mkv", false, 5_000_000L, etag = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        val fMulti = panFile("f_multi", "MultiPart.mkv", false, 9_000_000L, etag = "cccccccccccccccccccccccccccccccccccccccc")

        val source = FakeGuangyaSource(
            downloads = mapOf(
                "f_head" to GuangyaDownloadProbeInfo(listOf("https://cdn.example/head")),
                "f_multi" to GuangyaDownloadProbeInfo(listOf("https://cdn.example/multi")),
            ),
        )
        val target = Fake123Target(reuseMd5s = setOf(md5Hex))
        val transport = FakeByteTransport(
            heads = mapOf(
                "https://cdn.example/head" to HeadProbeResult(200, mapOf("content-md5" to b64), 5_000_000L),
                "https://cdn.example/multi" to HeadProbeResult(200, mapOf("etag" to "\"11111111111111111111111111111111-4\""), 9_000_000L),
            ),
        )
        val engine = GuangyaTo123Transfer(source, target, transport)
        val plan = engine.planSelection(listOf(fHead, fMulti))

        // 关闭流式计算时：HeadOk 走响应头秒传命中，MultiPart 因分片 ETag 不是整包 MD5 而报 MISSING_MD5
        val fastOnlyResult = engine.executePlan(
            plan,
            targetParentId = "0",
            options = GuangyaTo123Options(allowStreamHash = false),
        )
        assertEquals(1, fastOnlyResult.fastHitCount)
        assertEquals(1, fastOnlyResult.missingMd5Count)
        assertEquals(0, transport.streamDigestCalls)
        assertEquals(GuangyaMd5Source.DOWNLOAD_HEADER, fastOnlyResult.items[0].md5Source)
        assertEquals(GuangyaTo123Outcome.MISSING_MD5, fastOnlyResult.items[1].outcome)
    }

    @Test
    fun folderHierarchyStreamMd5FallbackUploadDuplicateSkipAndUnknownHandling() = runBlocking {
        val streamMd5 = "22222222222222222222222222222222"
        val dupMd5 = "33333333333333333333333333333333"
        val rootDir = panFile("dir_root", "Series", true, 0L)
        val nestedDir = panFile("dir_sub", "S01", true, 0L, parentId = "dir_root")
        val fUpload = panFile("f_up", "Ep01.mkv", false, 4096L, etag = "dddddddddddddddddddddddddddddddddddddddd", parentId = "dir_sub")
        val fDup = panFile("f_dup", "AlreadyThere.srt", false, 128L, etag = dupMd5, parentId = "dir_root")
        val fNoUrl = panFile("f_miss", "Broken.mkv", false, 2048L, etag = "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee", parentId = "dir_root")

        val source = FakeGuangyaSource(
            children = mapOf(
                "dir_root" to listOf(nestedDir, fDup, fNoUrl),
                "dir_sub" to listOf(fUpload),
            ),
            downloads = mapOf(
                "f_up" to GuangyaDownloadProbeInfo(listOf("https://cdn.example/ep01")),
            ),
        )
        val target = Fake123Target(
            reuseMd5s = emptySet(),
            duplicateNames = setOf("AlreadyThere.srt"),
        )
        val transport = FakeByteTransport(
            streams = mapOf("https://cdn.example/ep01" to StreamMd5Result(streamMd5, 4096L, GuangyaMd5Source.STREAMED)),
        )
        val engine = GuangyaTo123Transfer(source, target, transport)

        val plan = engine.planSelection(listOf(rootDir))
        assertEquals(listOf("Series/S01/Ep01.mkv", "Series/AlreadyThere.srt", "Series/Broken.mkv"), plan.entries.map { it.relativePath })

        val result = engine.executePlan(
            plan,
            targetParentId = "0",
            options = GuangyaTo123Options(
                allowStreamHash = true,
                uploadOnMiss = true,
                duplicatePolicy = GuangyaTo123DuplicatePolicy.SKIP,
            ),
        )

        assertEquals(1, result.uploadedCount)
        assertEquals(1, result.skippedDuplicateCount)
        assertEquals(1, result.missingMd5Count)
        assertEquals(listOf("0:Series", "dir_1:S01"), target.createdFolders)
        assertEquals(1, transport.uploadCalls)
    }

    @Test
    fun authExpiredAbortsCleanlyAndPreservesPriorResults() = runBlocking {
        val md5Ok = "44444444444444444444444444444444"
        val md5Fail = "55555555555555555555555555555555"
        val f1 = panFile("1", "First.txt", false, 10L, etag = md5Ok)
        val f2 = panFile("2", "Second.txt", false, 10L, etag = md5Fail)

        val target = Fake123Target(reuseMd5s = setOf(md5Ok), failAuthOnName = "Second.txt")
        val engine = GuangyaTo123Transfer(FakeGuangyaSource(), target, FakeByteTransport())
        val result = engine.executePlan(
            engine.planSelection(listOf(f1, f2)),
            targetParentId = "0",
            options = GuangyaTo123Options(),
        )
        assertEquals(1, result.items.size)
        assertEquals(GuangyaTo123Outcome.FAST_HIT, result.items.single().outcome)
        assertTrue(result.abortedReason.isNotBlank())
    }

    @Test
    fun realHttpTransportVerifiesHeadDigestStreamDigestAndMultipartUpload() = runBlocking {
        val payload = ByteArray(1_500_000) { ((it * 31) and 0xFF).toByte() }
        val expectedDigest = MessageDigest.getInstance("MD5").digest(payload)
        val expectedHex = expectedDigest.joinToString("") { "%02x".format(it) }
        val expectedB64 = Base64.getEncoder().encodeToString(expectedDigest)

        val uploadedParts = ConcurrentHashMap<Int, ByteArray>()
        val serverExecutor = Executors.newFixedThreadPool(4)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = serverExecutor
        try {
            server.createContext("/head-md5") { ex ->
                ex.responseHeaders.add("Content-MD5", expectedB64)
                ex.responseHeaders.add("Content-Length", payload.size.toString())
                ex.sendResponseHeaders(200, if (ex.requestMethod == "HEAD") -1 else 0)
                ex.close()
            }
            server.createContext("/stream-file") { ex ->
                ex.responseHeaders.add("Content-Length", payload.size.toString())
                ex.responseHeaders.add("ETag", "\"$expectedHex-3\"") // 分片 ETag -> 迫使流式算 MD5
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
                ex.close()
            }
            server.createContext("/upload-part") { ex ->
                val q = ex.requestURI.query.orEmpty()
                val partNo = q.removePrefix("part=").toInt()
                val body = ex.requestBody.readBytes()
                uploadedParts[partNo] = body
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.createContext("/gzip-file") { ex ->
                ex.responseHeaders.add("Content-Encoding", "gzip")
                ex.sendResponseHeaders(200, 4)
                ex.responseBody.use { it.write(byteArrayOf(1, 2, 3, 4)) }
                ex.close()
            }
            server.createContext("/short-file") { ex ->
                val half = ByteArray(100) { 7 }
                ex.responseHeaders.add("Content-Length", half.size.toString())
                ex.sendResponseHeaders(200, half.size.toLong())
                ex.responseBody.use { it.write(half) }
                ex.close()
            }
            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            val tempDir = Files.createTempDirectory("gy123_test_").toFile()
            try {
                val partClient = object : UploadPartTransportClient {
                    override suspend fun prepareSingle(session: UploadSession): UploadPartAuth =
                        UploadPartAuth(mapOf("1" to "$base/upload-part?part=1"), emptyMap())

                    override suspend fun prepareParts(session: UploadSession, start: Int, end: Int): UploadPartAuth {
                        val urls = (start until end).associate { it.toString() to "$base/upload-part?part=$it" }
                        return UploadPartAuth(urls, mapOf("X-Upload-Check" to "ok"))
                    }

                    override suspend fun complete(session: UploadSession, multipart: Boolean): UploadCompleteResult =
                        UploadCompleteResult("123_file_99", expectedHex)
                }
                val transport = OkHttpGuangyaByteTransport(OkHttpClient(), partClient) { tempDir }

                val head = transport.head("$base/head-md5")!!
                assertEquals(expectedHex, GuangyaTo123Transfer.extractMd5FromHttpHeaders(head.headers))

                // GET 200 carrying Content-MD5 short-circuits safely via DOWNLOAD_HEADER
                val getShortCircuit = transport.streamAndDigestMd5("$base/head-md5", payload.size.toLong()) { _, _ -> }
                assertEquals(expectedHex, getShortCircuit.md5Hex)
                assertEquals(GuangyaMd5Source.DOWNLOAD_HEADER, getShortCircuit.md5Source)

                val streamed = transport.streamAndDigestMd5("$base/stream-file", payload.size.toLong()) { _, _ -> }
                assertEquals(expectedHex, streamed.md5Hex)
                assertEquals(payload.size.toLong(), streamed.size)
                assertEquals(GuangyaMd5Source.STREAMED, streamed.md5Source)

                // Reject compressed responses so corrupted digests can never be trusted
                val gzipRejected = runCatching {
                    transport.streamAndDigestMd5("$base/gzip-file", 4L) { _, _ -> }
                }
                assertTrue(gzipRejected.isFailure)

                // Reject truncated/length-mismatched streams
                val truncatedRejected = runCatching {
                    transport.streamAndDigestMd5("$base/short-file", 200L) { _, _ -> }
                }
                assertTrue(truncatedRejected.isFailure)

                // Multipart stream-to-123 upload with sliceSize = 512KB (3 parts)
                val session = UploadSession(
                    reuse = false,
                    fileId = "",
                    bucket = "b",
                    key = "k",
                    uploadId = "up_1",
                    storageNode = "node",
                    sliceSize = 512_000L,
                    size = payload.size.toLong(),
                )
                val completed = transport.streamTo123Upload("$base/stream-file", payload.size.toLong(), expectedHex, session) { _, _ -> }
                assertEquals("123_file_99", completed.fileId)
                assertEquals(3, uploadedParts.size)
                val reassembled = ByteArrayOutputStream().apply {
                    (1..3).forEach { write(uploadedParts[it]!!) }
                }.toByteArray()
                assertArrayEquals(payload, reassembled)
                assertFalse(tempDir.listFiles().orEmpty().any { it.name.startsWith("gy123_part_") })
            } finally {
                tempDir.deleteRecursively()
            }
        } finally {
            server.stop(0)
            serverExecutor.shutdownNow()
        }
    }

    @Test
    fun zeroByteFileUploadsWithoutDownloadUrlAndReuseWithoutIdReportsUnknown() = runBlocking {
        val emptyFile = panFile("gy_zero", "empty.txt", false, 0L)
        val source = FakeGuangyaSource(
            details = mapOf("gy_zero" to (json.parseToJsonElement("""{"fileSize":0}""") as JsonObject)),
        )
        val transport = FakeByteTransport()
        val engineMissUpload = GuangyaTo123Transfer(source, Fake123Target(reuseMd5s = emptySet()), transport)
        val uploadRes = engineMissUpload.executePlan(
            engineMissUpload.planSelection(listOf(emptyFile)),
            targetParentId = "0",
            options = GuangyaTo123Options(allowStreamHash = true, uploadOnMiss = true),
        )
        assertEquals(1, uploadRes.uploadedCount)
        assertEquals(GuangyaMd5Source.ZERO_BYTE, uploadRes.items.single().md5Source)
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", uploadRes.items.single().md5)
        assertEquals(1, transport.uploadCalls)

        val unknownTarget = object : Cloud123TransferTarget {
            override suspend fun listAll(folderId: String): List<PanFile> = emptyList()
            override suspend fun mkdir(parentId: String, name: String): String = "dir_1"
            override suspend fun requestUpload(
                name: String,
                parentId: String,
                size: Long,
                md5: String,
                duplicate: Int,
                overwriteOnDuplicate: Boolean,
            ): UploadSession = UploadSession(
                reuse = true,
                fileId = "",
                bucket = "",
                key = "",
                uploadId = "",
                storageNode = "",
                sliceSize = 0L,
                size = size,
            )
        }
        val engineUnknown = GuangyaTo123Transfer(source, unknownTarget, FakeByteTransport())
        val unknownRes = engineUnknown.executePlan(
            engineUnknown.planSelection(listOf(emptyFile)),
            targetParentId = "0",
            options = GuangyaTo123Options(),
        )
        assertEquals(1, unknownRes.unknownCount)
        assertEquals(GuangyaTo123Outcome.UNKNOWN, unknownRes.items.single().outcome)
    }

    private class FakeGuangyaSource(
        private val children: Map<String, List<PanFile>> = emptyMap(),
        private val details: Map<String, JsonObject> = emptyMap(),
        private val downloads: Map<String, GuangyaDownloadProbeInfo> = emptyMap(),
    ) : GuangyaTransferSource {
        override suspend fun listAll(folderId: String): List<PanFile> = children[folderId].orEmpty()
        override suspend fun inspectFileDetailJson(fileId: String): JsonObject? = details[fileId]
        override suspend fun requestDownloadInfo(file: PanFile): GuangyaDownloadProbeInfo =
            downloads[file.id] ?: GuangyaDownloadProbeInfo(emptyList())
    }

    private class Fake123Target(
        private val reuseMd5s: Set<String> = emptySet(),
        private val duplicateNames: Set<String> = emptySet(),
        private val failAuthOnName: String? = null,
    ) : Cloud123TransferTarget {
        val createdFolders = mutableListOf<String>()
        private var dirSeq = 1
        private var fileSeq = 100

        override suspend fun listAll(folderId: String): List<PanFile> = emptyList()

        override suspend fun mkdir(parentId: String, name: String): String {
            createdFolders += "$parentId:$name"
            return "dir_${dirSeq++}"
        }

        override suspend fun requestUpload(
            name: String,
            parentId: String,
            size: Long,
            md5: String,
            duplicate: Int,
            overwriteOnDuplicate: Boolean,
        ): UploadSession {
            if (name == failAuthOnName) throw AuthExpiredException("登录失效")
            if (duplicate == 0 && name in duplicateNames) {
                throw ApiException("重名冲突", 5060)
            }
            val hit = md5.lowercase() in reuseMd5s
            return UploadSession(
                reuse = hit,
                fileId = if (hit) "123_${fileSeq++}" else "",
                bucket = "bucket",
                key = "key/$name",
                uploadId = if (hit) "" else "up_${fileSeq++}",
                storageNode = "node",
                sliceSize = 16L * 1024 * 1024,
                size = size,
            )
        }
    }

    private class FakeByteTransport(
        private val heads: Map<String, HeadProbeResult> = emptyMap(),
        private val streams: Map<String, StreamMd5Result> = emptyMap(),
    ) : GuangyaByteTransport {
        var headCalls = 0
        var streamDigestCalls = 0
        var uploadCalls = 0

        override suspend fun head(url: String): HeadProbeResult? {
            headCalls++
            return heads[url]
        }

        override suspend fun streamAndDigestMd5(
            url: String,
            expectedSize: Long,
            onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
        ): StreamMd5Result {
            streamDigestCalls++
            return streams[url] ?: error("no stubbed stream for $url")
        }

        override suspend fun streamTo123Upload(
            url: String,
            size: Long,
            md5Hex: String,
            session: UploadSession,
            onProgress: (bytesSent: Long, totalBytes: Long) -> Unit,
        ): UploadCompleteResult {
            uploadCalls++
            onProgress(size, size)
            return UploadCompleteResult("123_up_$uploadCalls", md5Hex)
        }
    }

    private fun panFile(
        id: String,
        name: String,
        isFolder: Boolean,
        size: Long,
        etag: String = "",
        parentId: String = "0",
    ): PanFile = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = size,
        downloadSize = size,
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
}
