package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class UploadSession(
    val reuse: Boolean,
    val fileId: String,
    val bucket: String,
    val key: String,
    val uploadId: String,
    val storageNode: String,
    val sliceSize: Long,
    val size: Long,
    val uploadFileStatus: Int = 0,
    val live: UploadSession? = null,
)

data class LiveUploadInfo(val name: String, val size: Long, val md5: String)

data class UploadPartAuth(
    val urls: Map<String, String>,
    val headers: Map<String, String>,
)

data class UploadCompleteResult(
    val fileId: String,
    val etag: String,
)

/** 上传接口：upload_request → 秒传 / 分片预签名 → PUT → complete / result 轮询。 */
class UploadApi(private val client: OpenApiClient) {

    suspend fun request(
        name: String,
        parentId: String,
        size: Long,
        md5: String,
        duplicate: Int = 1,
        overwriteOnDuplicate: Boolean = false,
        live: LiveUploadInfo? = null,
        /** 秒传导入时省略 NotReuse，让服务端尝试复用同校验值文件。 */
        notReuse: Boolean = true,
    ): UploadSession {
        require(size >= 0 && duplicate in 0..2 && parentId.toLongOrNull()?.let { it >= 0 && parentId == it.toString() } == true) { "上传大小、目录ID或同名策略无效" }
        require(md5.matches(Regex("[0-9a-fA-F]{32}"))) { "上传文件校验值无效" }
        com.cloud123.app.core.OrganizeNaming.requireOutput(name)
        fun bodyOf(value: Int) = buildJsonObject {
            put("driveId", 0)
            put("etag", md5)
            put("fileName", name)
            put("parentFileId", parentId.toLong())
            put("size", size)
            put("type", 0)
            if (notReuse) put("NotReuse", true)
            put("duplicate", value)
            live?.let { video ->
                put("liveInfo", buildJsonObject {
                    put("etag", video.md5); put("size", video.size); put("fileName", video.name); put("type", 0)
                })
            }
        }
        val data = try {
            client.post("/file/upload_request", bodyOf(duplicate))
        } catch (error: ApiException) {
            if (!overwriteOnDuplicate || error.code != 5060) throw error
            client.post("/file/upload_request", bodyOf(2))
        } ?: throw ApiException("上传请求未返回数据")
        val reuse = data.boolAny("Reuse", "reuse")
        val info = data["Info"] as? JsonObject
        val fileId = info?.longAny("FileId", "FileID", "fileId")
            ?: data.longAny("FileId", "FileID", "fileId")
        val liveData = (data["liveUploadInfo"] ?: data["LiveUploadInfo"]) as? JsonObject
        val liveSession = if (live != null && !reuse) {
            require(liveData != null) { "动态照片上传会话缺失，请重试" }
            UploadSession(false, "", liveData.stringAny("Bucket", "bucket"), liveData.stringAny("Key", "key"),
                liveData.stringAny("UploadId", "uploadId"), liveData.stringAny("StorageNode", "storageNode"),
                liveData.longAny("SliceSize", "sliceSize"), live.size).also {
                require(it.uploadId.isNotBlank() && it.bucket.isNotBlank() && it.key.isNotBlank()) { "动态照片上传会话不完整" }
            }
        } else null
        return UploadSession(
            reuse = reuse,
            fileId = if (fileId > 0) fileId.toString() else "",
            bucket = data.stringAny("Bucket", "bucket").orEmpty(),
            key = data.stringAny("Key", "key").orEmpty(),
            uploadId = data.stringAny("UploadId", "uploadId").orEmpty(),
            storageNode = data.stringAny("StorageNode", "storageNode").orEmpty(),
            sliceSize = data.longAny("SliceSize", "sliceSize"),
            size = size,
            uploadFileStatus = data.longAny("UploadFileStatus", "uploadFileStatus").toInt(),
            live = liveSession,
        )
    }

    suspend fun prepareSingle(session: UploadSession): UploadPartAuth {
        val data = client.post(
            "/file/s3_upload_object/auth",
            buildJsonObject {
                put("storage_node", session.storageNode)
                put("bucket", session.bucket)
                put("key", session.key)
            },
        ) ?: throw ApiException("预签名未返回数据")
        return parsePartAuth(data)
    }

    suspend fun prepareParts(
        session: UploadSession,
        start: Int,
        end: Int,
    ): UploadPartAuth {
        require(start >= 1 && end > start) { "分片预签名窗口必须使用排他结束编号" }
        val data = client.post(
            "/file/s3_repare_upload_parts_batch",
            buildJsonObject {
                put("bucket", session.bucket)
                put("key", session.key)
                put("partNumberStart", start)
                put("partNumberEnd", end)
                put("uploadId", session.uploadId)
                put("StorageNode", session.storageNode)
            },
        ) ?: throw ApiException("分片预签名未返回数据")
        return parsePartAuth(data)
    }

    suspend fun listParts(session: UploadSession): List<RemoteUploadPart> {
        val data = client.post("/file/s3_list_upload_parts", buildJsonObject {
            put("bucket", session.bucket)
            put("key", session.key)
            put("uploadId", session.uploadId)
            put("StorageNode", session.storageNode)
        }) ?: throw ApiException("无法确认服务器已上传分片，请稍后重试")
        val rows = (data["Parts"] ?: data["parts"]) as? kotlinx.serialization.json.JsonArray
            ?: throw ApiException("服务器分片列表格式无效")
        require(rows.size <= UploadPartWindow.MAX_PARTS) { "服务器分片列表超过上限" }
        val seen = mutableSetOf<Long>()
        return rows.map { element ->
            val row = element as? JsonObject ?: error("服务器分片条目格式无效")
            val number = FileResponse.integer(row, "PartNumber", "partNumber")
            val size = FileResponse.integer(row, "Size", "size")
            require(number != null && number in 1..UploadPartWindow.MAX_PARTS.toLong() && seen.add(number) && size != null && size >= 0) { "服务器分片编号、大小或重复状态无效" }
            RemoteUploadPart(number.toInt(), size)
        }
    }

    suspend fun complete(session: UploadSession, multipart: Boolean): UploadCompleteResult {
        val body = buildJsonObject {
            put("upload_id", session.uploadId)
            put("file_id", session.fileId.toLongOrNull() ?: 0L)
            put("is_multipart", multipart)
            put("isReuse", false)
            put("file_source_page", 0)
            session.live?.let { video ->
                put("liveComplete", buildJsonObject {
                    put("upload_id", video.uploadId)
                    put("is_multipart", video.size > (video.sliceSize.takeIf { it > 0 } ?: video.size.coerceAtLeast(1)))
                    put("size", video.size); put("isReuse", false)
                })
            }
        }
        val data = if (UploadResumePlan.queryOnly(session.uploadFileStatus)) JsonObject(emptyMap())
            else client.post("/file/upload_complete/v2", body) ?: JsonObject(emptyMap())
        var fileId = (data["file_info"] as? JsonObject)?.longAny("FileId", "FileID", "fileId") ?: 0L
        var etag = data.stringAny("Etag", "etag").orEmpty()
        if (fileId <= 0) {
            var waitSeconds = data.longAny("duration").takeIf { it in 1..10 } ?: 1L
            val deadline = android.os.SystemClock.elapsedRealtime() + 15 * 60 * 1000L
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                kotlinx.coroutines.delay(waitSeconds * 1_000)
                val poll = client.get(
                    "/file/upload_complete/result",
                    linkedMapOf(
                        "file_id" to (session.fileId.ifBlank { "0" }),
                        "storage_node" to session.storageNode,
                        "bucket" to session.bucket,
                        "key" to session.key,
                        "upload_id" to session.uploadId,
                        "file_size" to session.size.toString(),
                    ),
                )
                val pollId = (poll?.get("file_info") as? JsonObject)?.longAny("FileId", "FileID", "fileId") ?: 0L
                if (pollId > 0) {
                    fileId = pollId
                    etag = poll?.stringAny("Etag", "etag").orEmpty()
                    break
                }
                waitSeconds = poll?.longAny("duration")?.takeIf { it in 1..10 } ?: waitSeconds
            }
        }
        if (fileId <= 0) throw ApiException("上传合并结果尚未确认；请先核对云端目标目录，重试仅查询原会话，不会再次合并")
        return UploadCompleteResult(fileId.toString(), etag)
    }

    private fun parsePartAuth(data: JsonObject): UploadPartAuth {
        val urlsObject = data["presignedUrls"] as? JsonObject
            ?: data["presigned_urls"] as? JsonObject
        val urls = buildMap {
            urlsObject?.forEach { (key, value) ->
                val text = value.jsonPrimitive.contentOrNullSafe()
                if (!text.isNullOrBlank()) put(key, text)
            }
        }
        val headersObject = data["headers"] as? JsonObject
        val headers = buildMap {
            headersObject?.forEach { (key, value) ->
                val text = value.jsonPrimitive.contentOrNullSafe()
                if (!text.isNullOrBlank()) put(key, text)
            }
        }
        return UploadPartAuth(urls, headers)
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
        runCatching { content }.getOrNull()
}
