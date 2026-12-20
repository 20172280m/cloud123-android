package com.cloud123.app.data.guangya

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.FastlinkImportStatus
import com.cloud123.app.data.FastlinkImporter
import com.cloud123.app.data.FastlinkShareSelection
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.UploadApi
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.OpenApiClient
import com.cloud123.app.model.PanFile
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class GuangyaFastTransferBackendTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun decodesMd5TokensAndParsesCommunityFormatsWithCommonPath() {
        val hexMd5 = "0123456789abcdef0123456789abcdef"
        // g-v offset ('0'..'f' shifted +10 -> 'g'..'v')
        val gvMd5 = buildString {
            for (ch in hexMd5) {
                val n = ch.digitToInt(16)
                append(('g'.code + n).toChar())
            }
        }
        val b64UrlMd5 = Base64.getUrlEncoder().withoutPadding().encodeToString(
            hexMd5.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
        )
        val gcid = "0123456789ABCDEF0123456789ABCDEF01234567"
        val cid = "FEDCBA9876543210FEDCBA9876543210FEDCBA98"

        assertEquals(hexMd5, GuangyaFastTransferBackend.decodeMd5Token(gvMd5))
        assertEquals(hexMd5, GuangyaFastTransferBackend.decodeMd5Token(b64UrlMd5))

        val payload = """
            {
              "commonPath": "/Library/Shows",
              "totalFilesCount": 3,
              "scannedFoldersCount": 2,
              "files": [
                {"path": "S01/ep01.mkv", "size": 102400, "gcid": "$gcid", "cid": "$cid"},
                {"path": "S01/ep02.mp4", "size": 2048, "md5": "$gvMd5"},
                {"path": "Library/Shows/sub.srt", "size": 512, "content_hash": "$b64UrlMd5", "content_hash_name": "md5"},
                {"path": "../escape.txt", "size": 10, "md5": "$hexMd5"},
                {"path": "missing_hash.bin", "size": 10}
              ]
            }
        """.trimIndent()

        val backend = GuangyaFastTransferBackend(
            http = GuangyaHttpClient { "dev-test" },
            files = GuangyaFileBackend(GuangyaHttpClient { "dev-test" }),
        )
        val parsed = backend.parseFastTransfer(payload)
        assertEquals(3, parsed.entries.size)
        assertEquals(2, parsed.skippedCount)
        assertEquals("Library/Shows/S01/ep01.mkv", parsed.entries[0].path)
        assertEquals(cid, parsed.entries[0].cid)
        assertEquals("Library/Shows/S01/ep02.mp4", parsed.entries[1].path)
        assertEquals(hexMd5, parsed.entries[1].md5)
        assertEquals("Library/Shows/sub.srt", parsed.entries[2].path)
        assertEquals(hexMd5, parsed.entries[2].md5)

        val exported = backend.buildExportJson(parsed.entries, foldersCount = 2)
        val reParsed = backend.parseFastTransfer(exported)
        assertEquals(3, reParsed.entries.size)
        assertEquals(2, reParsed.meta?.scannedFoldersCount)
        assertEquals(3, reParsed.meta?.totalFilesCount)
    }

    @Test
    fun shareLinkDetectionIsolatesProvidersAndCollectsGuangyaGcid() = runBlocking {
        val gyUrl = "https://www.guangyapan.com/s/share_abc_123?code=8899"
        val pan123Url = "https://www.123pan.com/s/oec7Vv-CIYWh?pwd=abcd"

        assertEquals(CloudProvider.GUANGYA, detectSharedLinkProvider(gyUrl))
        assertEquals(CloudProvider.CLOUD123, detectSharedLinkProvider(pan123Url))
        assertNull(parseSharedLinkForProvider(pan123Url, CloudProvider.GUANGYA))
        assertNull(parseSharedLinkForProvider(gyUrl, CloudProvider.CLOUD123))

        val gyRef = parseSharedLinkForProvider(gyUrl, CloudProvider.GUANGYA)!!
        assertEquals("share_abc_123", gyRef.shareKey)
        assertEquals("8899", gyRef.sharePwd)

        val gcid = "0123456789ABCDEF0123456789ABCDEF01234567"
        val importer = FastlinkImporter(
            files = GuangyaFileBackend(GuangyaHttpClient { "dev" }),
            uploads = UploadApi(OpenApiClient(auth = com.cloud123.app.auth.AuthRepository(object : com.cloud123.app.core.SessionPersistence {
                override suspend fun load() = com.cloud123.app.core.Session("", 0)
                override suspend fun save(session: com.cloud123.app.core.Session) {}
                override suspend fun clear() {}
            }))),
        )
        val fakeSharedLinks = object : CloudSharedLinkBackend {
            override fun isSavePending(shareKey: String, account: String) = false
            override fun clearSavePending(shareKey: String, account: String) = false
            override suspend fun info(ref: SharedLinkRef) = SharedLinkInfo("测试", "u", "", false, false, "")
            override suspend fun list(ref: SharedLinkRef, parentFileId: String, page: Int, limit: Int) = SharedLinkPage(emptyList(), 0)
            override suspend fun listAll(ref: SharedLinkRef, parentFileId: String) = emptyList<SharedLinkFile>()
            override suspend fun searchAll(ref: SharedLinkRef, keyword: String) = emptyList<SharedLinkFile>()
            override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>) = items
            override suspend fun save(ref: SharedLinkRef, items: List<SharedLinkFile>, targetParentId: String, account: String) = ""
            override suspend fun awaitSave(taskId: String) {}
        }
        val collection = importer.collectShareRecords(
            sharedLinks = fakeSharedLinks,
            ref = gyRef,
            selected = listOf(FastlinkShareSelection(SharedLinkFile("f1", "movie.mkv", false, 5000L, gcid), "movie.mkv")),
            allowGcid40 = true,
        )
        assertEquals(1, collection.files.size)
        assertEquals(0, collection.missingEtag)
        assertEquals(gcid, collection.files[0].gcid)
    }

    @Test
    fun fastTransferImportHandlesDualChannelsSkipExistingQuotaRefundRenameAndCloudCid() = runBlocking {
        val samplePayload = ByteArray(80_000) { (it % 251).toByte() }
        val expectedHashes = GuangyaHashes.calculate(samplePayload.size.toLong()) { ByteArrayInputStream(samplePayload) }
        val deletedTaskIds = CopyOnWriteArrayList<String>()
        val createdFolders = CopyOnWriteArrayList<String>()
        val flashRequests = CopyOnWriteArrayList<String>()
        var hitRenameAttempts = 0
        var failThenRetryCalls = 0

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            val bodyRaw = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val reqJson = runCatching { json.parseToJsonElement(bodyRaw) as JsonObject }.getOrNull() ?: buildJsonObject {}

            when {
                path == "/userres/v1/file/get_file_list" -> {
                    val parent = reqJson["parentId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val list = when (parent) {
                        "" -> buildJsonArray {
                            add(buildJsonObject { put("fileId", "f_dup"); put("fileName", "already.mkv"); put("resType", 1); put("size", 123L) })
                            add(buildJsonObject { put("fileId", "d_sub"); put("fileName", "ExistsDir"); put("resType", 2) })
                        }
                        else -> buildJsonArray {}
                    }
                    replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("list", list) }) }.toString())
                }
                path == "/nd.bizuserres.s/v1/file/create_dir" -> {
                    val name = reqJson["dirName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    createdFolders += name
                    replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("fileId", "dir_$name") }) }.toString())
                }
                path == "/nd.bizuserres.s/v1/get_res_center_token" -> {
                    val name = reqJson["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    when (name) {
                        "md5_hit.bin" -> replyJson(ex, 200, buildJsonObject { put("code", 156); put("msg", "秒传命中") }.toString())
                        "测试敏感名.mkv" -> {
                            hitRenameAttempts++
                            replyJson(ex, 200, buildJsonObject { put("code", 166); put("msg", "文件名不可用") }.toString())
                        }
                        "测_试_敏_感_名.mkv" -> {
                            hitRenameAttempts++
                            replyJson(ex, 200, buildJsonObject { put("code", 156); put("msg", "改名后命中") }.toString())
                        }
                        "miss_item.mkv" -> replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("taskId", "t_miss") }) }.toString())
                        "retry_item.mkv" -> {
                            failThenRetryCalls++
                            if (failThenRetryCalls == 1) {
                                replyJson(ex, 200, buildJsonObject { put("code", 500); put("msg", "临时服务端错误") }.toString())
                            } else {
                                replyJson(ex, 200, buildJsonObject { put("code", 156); put("msg", "重试成功") }.toString())
                            }
                        }
                        else -> replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("taskId", "t_gcid") }) }.toString())
                    }
                }
                path == "/userres/v1/check_can_flash_upload" || path == "/nd.bizuserres.s/v1/check_can_flash_upload" -> {
                    val tid = reqJson["taskId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    flashRequests += "$path:$tid"
                    val hit = tid == "t_gcid"
                    replyJson(
                        ex,
                        200,
                        buildJsonObject {
                            put("code", 0)
                            put("data", buildJsonObject {
                                put("canFlashUpload", hit)
                                if (hit) put("taskId", "t_gcid_committed")
                            })
                        }.toString(),
                    )
                }
                path == "/nd.bizuserres.s/v1/file/get_info_by_task_id" -> {
                    replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("fileId", "fid_done_99") }) }.toString())
                }
                path == "/nd.bizuserres.s/v1/file/delete_upload_task" -> {
                    reqJson["taskIds"]?.jsonArray?.forEach { deletedTaskIds += it.jsonPrimitive.content }
                    replyJson(ex, 200, buildJsonObject { put("code", 0) }.toString())
                }
                path == "/nd.bizuserres.s/v1/get_res_download_url" -> {
                    replyJson(ex, 200, buildJsonObject { put("code", 0); put("data", buildJsonObject { put("url", "$baseUrl/blob/sample") }) }.toString())
                }
                path == "/blob/sample" -> {
                    val range = ex.requestHeaders.getFirst("Range").orEmpty()
                    val (s, e) = Regex("bytes=(\\d+)-(\\d+)").find(range)!!.destructured
                    val slice = samplePayload.copyOfRange(s.toInt(), e.toInt() + 1)
                    ex.responseHeaders.add("Content-Range", "bytes $s-$e/${samplePayload.size}")
                    ex.sendResponseHeaders(206, slice.size.toLong())
                    ex.responseBody.use { it.write(slice) }
                }
                else -> replyJson(ex, 404, """{"code":404}""")
            }
        }
        server.start()
        try {
            val client = GuangyaHttpClient(apiBase = baseUrl, accountBase = baseUrl) { "dev-1" }.apply {
                tokenProvider = { "valid-token" }
            }
            val fileBackend = GuangyaFileBackend(client)
            val backend = GuangyaFastTransferBackend(client, fileBackend)

            // 1. Test import with skipExisting, MD5 instant, GCID+CID flash, miss + delete_upload_task, rename, retry
            val md5a = "11111111111111111111111111111111"
            val entries = listOf(
                GuangyaFastTransferEntry("already.mkv", 123L, md5 = md5a),
                GuangyaFastTransferEntry("NewDir/md5_hit.bin", 100L, md5 = md5a),
                GuangyaFastTransferEntry("gcid_hit.mkv", expectedHashes.sizeIfSampled(samplePayload.size), gcid = expectedHashes.gcid, cid = expectedHashes.cid),
                GuangyaFastTransferEntry("miss_item.mkv", 555L, gcid = expectedHashes.gcid, cid = expectedHashes.cid),
                GuangyaFastTransferEntry("测试敏感名.mkv", 222L, md5 = md5a),
                GuangyaFastTransferEntry("retry_item.mkv", 333L, md5 = md5a),
            )
            val res = backend.importParsedEntries(
                entries = entries,
                targetFolderId = "0",
                options = GuangyaFastTransferOptions(createDirectories = true, skipExisting = true, concurrency = 2),
            )
            assertEquals("items[0]=${res.items[0]}", FastlinkImportStatus.SKIPPED, res.items[0].status)
            assertEquals("items[1]=${res.items[1]}", FastlinkImportStatus.SUCCESS, res.items[1].status)
            assertEquals("items[2]=${res.items[2]} flash=$flashRequests", FastlinkImportStatus.SUCCESS, res.items[2].status)
            assertEquals(FastlinkImportStatus.MISS, res.items[3].status)
            assertEquals(FastlinkImportStatus.SUCCESS, res.items[4].status)
            assertEquals(FastlinkImportStatus.FAILED, res.items[5].status)
            assertTrue("NewDir" in createdFolders)
            assertTrue("t_miss" in deletedTaskIds)
            assertTrue(hitRenameAttempts == 2)

            val retried = backend.retryFailed(res, "0", options = GuangyaFastTransferOptions(createDirectories = true, skipExisting = true, concurrency = 1))
            assertEquals(FastlinkImportStatus.SUCCESS, retried.items[5].status)

            // 2. Test strict createDirectories = false fails on non-existent nested dir
            val noDirRes = backend.importParsedEntries(
                entries = listOf(GuangyaFastTransferEntry("MissingDir/file.bin", 10L, md5 = md5a)),
                targetFolderId = "0",
                options = GuangyaFastTransferOptions(createDirectories = false, skipExisting = false, concurrency = 1),
            )
            assertEquals(FastlinkImportStatus.FAILED, noDirRes.items[0].status)

            // 3. Test generateFromCloud with Range CID computation matches full streaming CID
            val exported = backend.generateFromCloud(
                targets = listOf(
                    PanFile(
                        id = "sample_1",
                        name = "sample.bin",
                        isFolder = false,
                        size = samplePayload.size.toLong(),
                        downloadSize = samplePayload.size.toLong(),
                        modifiedAt = 1L,
                        createdAt = 1L,
                        isSystem = false,
                        parentId = "0",
                        etag = expectedHashes.gcid,
                        s3KeyFlag = "",
                        downloadUrl = "",
                        thumbnail = "",
                        directLink = 0,
                        liveSize = 0L,
                        liveLink = "",
                    ),
                ),
                includeCid = true,
            )
            assertEquals(1, exported.entries.size)
            assertEquals(1, exported.cidComputedCount)
            assertEquals(expectedHashes.cid, exported.entries[0].cid)
        } finally {
            server.stop(0)
        }
    }

    private fun GuangyaFileHashes.sizeIfSampled(size: Int): Long = size.toLong()

    private fun replyJson(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
