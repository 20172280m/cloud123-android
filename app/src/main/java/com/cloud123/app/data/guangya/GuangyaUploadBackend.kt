package com.cloud123.app.data.guangya

import android.content.Context
import android.net.Uri
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.InputStream
import java.net.URI

/**
 * 光鸭云盘上传后端：对齐 guangya_flutter GuangyaApi.fileUpload：
 * - <1MB: capacity=2 请求 (md5 base64 + sha1 cid) -> 完成或轮询 get_info_by_task_id
 * - >=1MB: 计算 GCID + 3段采样 CID -> get_res_center_token -> check_can_flash_upload
 *   命中秒传直接轮询完成；未命中则阿里云 OSS STS HMAC-SHA1 分片直传 -> CompleteMultipartUpload -> 轮询完成。
 */
class GuangyaUploadBackend(private val http: GuangyaHttpClient) {

    suspend fun upload(
        context: Context,
        uri: Uri,
        name: String,
        size: Long,
        parentId: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): String {
        require(size >= 0) { "上传文件大小无效：$size" }
        val apiParent = GuangyaMappers.toApiParentId(parentId)
        val openStream: () -> InputStream = {
            if (uri.scheme == "file") {
                File(uri.path ?: error("上传文件路径无效")).inputStream()
            } else {
                context.contentResolver.openInputStream(uri) ?: error("无法读取上传文件：$name")
            }
        }
        val hashes = withContext(Dispatchers.IO) {
            GuangyaHashes.calculate(size, openStream)
        }

        if (size < SMALL_FILE_THRESHOLD) {
            val resp = http.apiPost(
                "/nd.bizuserres.s/v1/get_res_center_token",
                buildJsonObject {
                    put("capacity", 2)
                    put("name", name)
                    put("parentId", apiParent)
                    put(
                        "res",
                        buildJsonObject {
                            put("fileSize", size)
                            put("md5", hashes.md5Base64)
                            put("cid", hashes.sha1HexUpper)
                        },
                    )
                },
                allowedCodes = setOf(156),
            )
            onProgress(size, size)
            val taskId = JsonDeep.findString(resp, listOf("taskId", "task_id"))
            if (taskId.isNullOrBlank()) {
                return JsonDeep.findString(resp, listOf("fileId", "file_id", "resId")).orEmpty()
            }
            val done = waitForCompletion(taskId)
            return JsonDeep.findString(done, listOf("fileId", "file_id", "resId")).orEmpty()
        }

        val tokenResp = http.apiPost(
            "/nd.bizuserres.s/v1/get_res_center_token",
            buildJsonObject {
                put("capacity", 2)
                put("name", name)
                put("parentId", apiParent)
                put(
                    "res",
                    buildJsonObject {
                        put("fileSize", size)
                        put("cid", hashes.cid)
                    },
                )
            },
            allowedCodes = setOf(156),
        )
        val taskId = JsonDeep.findString(tokenResp, listOf("taskId", "task_id"))
            ?: throw ApiException("上传初始化未返回 taskId")

        val flashEnabled = com.cloud123.app.core.ProviderPrefs.guangyaFlashUploadEnabled(context)
        if (flashEnabled) {
            val flashResp = http.apiPost(
                "/nd.bizuserres.s/v1/check_can_flash_upload",
                buildJsonObject {
                    put("taskId", taskId)
                    put("gcid", hashes.gcid)
                    put("cid", hashes.cid)
                },
            )
            val canFlash = JsonDeep.findBoolean(flashResp, listOf("canFlashUpload", "can_flash_upload")) == true
            if (canFlash) {
                onProgress(size, size)
                val done = waitForCompletion(taskId)
                return JsonDeep.findString(done, listOf("fileId", "file_id", "resId")).orEmpty()
            }
        }

        uploadToOssMultipart(
            tokenResp = tokenResp,
            fileSize = size,
            openStream = openStream,
            onProgress = onProgress,
        )
        val done = waitForCompletion(taskId)
        return JsonDeep.findString(done, listOf("fileId", "file_id", "resId")).orEmpty()
    }

    private suspend fun waitForCompletion(taskId: String): JsonObject {
        repeat(60) { attempt ->
            currentCoroutineContext().ensureActive()
            val info = http.apiPost(
                "/nd.bizuserres.s/v1/get_info_by_task_id",
                buildJsonObject { put("taskId", taskId) },
                allowedCodes = setOf(145, 146, 155, 163),
            )
            val code = GuangyaHttpClient.parseBusinessCode(info["code"])
            if (code in setOf(145, 146, 155, 163)) {
                throw ApiException(
                    JsonDeep.findString(info, listOf("msg", "message")) ?: "光鸭云端校验未通过（$code）",
                    code ?: 0,
                )
            }
            val fileId = JsonDeep.findString(info, listOf("fileId", "file_id", "resId"))
            if (code == null || code == 0 || code == 200) {
                if (!fileId.isNullOrBlank() || attempt >= 1) return info
            }
            delay(1_000L)
        }
        throw ApiException("光鸭云端入库确认超时，请刷新目录查看文件是否已生成")
    }

    private suspend fun uploadToOssMultipart(
        tokenResp: JsonObject,
        fileSize: Long,
        openStream: () -> InputStream,
        onProgress: (Long, Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val creds = JsonDeep.findObject(tokenResp, listOf("creds", "credentials", "ossCreds")) ?: tokenResp
        val ak = JsonDeep.findString(creds, listOf("accessKeyID", "accessKeyId", "AccessKeyId"))
            ?: throw ApiException("上传凭证缺少 accessKeyId")
        val sk = JsonDeep.findString(creds, listOf("secretAccessKey", "accessKeySecret", "AccessKeySecret"))
            ?: throw ApiException("上传凭证缺少 secretAccessKey")
        val stsToken = JsonDeep.findString(creds, listOf("sessionToken", "securityToken", "SecurityToken")).orEmpty()
        val endpoint = JsonDeep.findString(tokenResp, listOf("fullEndPoint", "endpoint", "endPoint"))
            ?: throw ApiException("上传凭证缺少 OSS endpoint")
        val bucket = JsonDeep.findString(tokenResp, listOf("bucketName", "bucket"))
            ?: throw ApiException("上传凭证缺少 OSS bucketName")
        val objectKey = (JsonDeep.findString(tokenResp, listOf("objectPath", "objectKey", "key"))
            ?: throw ApiException("上传凭证缺少 OSS objectPath")).trimStart('/')

        val parsedEndpoint = URI(if ("://" in endpoint) endpoint else "https://$endpoint")
        val scheme = parsedEndpoint.scheme ?: "https"
        val host = parsedEndpoint.host ?: throw ApiException("OSS endpoint 格式无效")
        val virtualHost = if (host.startsWith("$bucket.")) host else "$bucket.$host"

        // Step 1: InitiateMultipartUpload
        val initRes = ossRequest(
            method = "POST",
            scheme = scheme,
            virtualHost = virtualHost,
            bucket = bucket,
            objectKey = objectKey,
            subresource = "uploads",
            contentType = "",
            body = ByteArray(0),
            ak = ak,
            sk = sk,
            stsToken = stsToken,
        )
        val uploadId = GuangyaHashes.parseUploadIdFromXml(initRes.first)
            ?: throw ApiException("初始化 OSS 分片上传未返回 UploadId")

        // Part size >= 4MB and respects OSS max 10,000 parts
        val partSize = maxOf(4 * 1024 * 1024L, ((fileSize + 9999L) / 10_000L)).toInt()
        val parts = mutableListOf<Pair<Int, String>>()
        val buf = ByteArray(partSize)
        var uploaded = 0L
        var partNumber = 1
        var aborted = false

        try {
            openStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    var readTotal = 0
                    while (readTotal < buf.size) {
                        val n = input.read(buf, readTotal, buf.size - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    if (readTotal <= 0) break
                    val payload = if (readTotal == buf.size) buf else buf.copyOf(readTotal)
                    val (_, headers) = ossRequest(
                        method = "PUT",
                        scheme = scheme,
                        virtualHost = virtualHost,
                        bucket = bucket,
                        objectKey = objectKey,
                        subresource = "partNumber=$partNumber&uploadId=$uploadId",
                        contentType = "application/octet-stream",
                        body = payload,
                        ak = ak,
                        sk = sk,
                        stsToken = stsToken,
                    )
                    val etag = headers["etag"] ?: headers["ETag"]
                        ?: throw ApiException("OSS 分片 $partNumber 响应缺少 ETag")
                    parts += partNumber to etag
                    partNumber++
                    uploaded += readTotal
                    onProgress(uploaded, fileSize)
                }
            }
        } catch (error: Throwable) {
            aborted = true
            withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    ossRequest(
                        method = "DELETE",
                        scheme = scheme,
                        virtualHost = virtualHost,
                        bucket = bucket,
                        objectKey = objectKey,
                        subresource = "uploadId=$uploadId",
                        contentType = "",
                        body = ByteArray(0),
                        ak = ak,
                        sk = sk,
                        stsToken = stsToken,
                    )
                }
            }
            if (error is CancellationException) throw error
            throw error
        }

        if (!aborted) {
            val completeXml = buildString {
                append("<CompleteMultipartUpload>")
                for ((num, etag) in parts) {
                    val cleanTag = etag.trim().removePrefix("\"").removeSuffix("\"")
                    append("<Part><PartNumber>").append(num).append("</PartNumber><ETag>\"")
                        .append(cleanTag).append("\"</ETag></Part>")
                }
                append("</CompleteMultipartUpload>")
            }.toByteArray(Charsets.UTF_8)
            ossRequest(
                method = "POST",
                scheme = scheme,
                virtualHost = virtualHost,
                bucket = bucket,
                objectKey = objectKey,
                subresource = "uploadId=$uploadId",
                contentType = "application/xml",
                body = completeXml,
                ak = ak,
                sk = sk,
                stsToken = stsToken,
            )
        }
    }

    private suspend fun ossRequest(
        method: String,
        scheme: String,
        virtualHost: String,
        bucket: String,
        objectKey: String,
        subresource: String,
        contentType: String,
        body: ByteArray,
        ak: String,
        sk: String,
        stsToken: String,
    ): Pair<String, Map<String, String>> {
        val ossDate = GuangyaHashes.ossHttpDate()
        val ossHeaders = linkedMapOf("x-oss-date" to ossDate)
        if (stsToken.isNotBlank()) {
            ossHeaders["x-oss-security-token"] = stsToken
        }
        val canonicalResource = "/$bucket/$objectKey" + if (subresource.isNotBlank()) "?$subresource" else ""
        val auth = GuangyaHashes.ossAuthorization(
            accessKeyId = ak,
            secretAccessKey = sk,
            method = method,
            contentType = contentType,
            ossDate = ossDate,
            canonicalizedOssHeaders = ossHeaders,
            canonicalizedResource = canonicalResource,
        )
        val url = "$scheme://$virtualHost/$objectKey" + if (subresource.isNotBlank()) "?$subresource" else ""
        val builder = Request.Builder()
            .url(url)
            .header("Date", ossDate)
            .header("Authorization", auth)
        ossHeaders.forEach { (k, v) -> builder.header(k, v) }
        if (contentType.isNotBlank()) builder.header("Content-Type", contentType)
        when (method.uppercase()) {
            "POST" -> builder.post(body.toRequestBody(if (contentType.isNotBlank()) contentType.toMediaType() else null))
            "PUT" -> builder.put(body.toRequestBody(contentType.ifBlank { "application/octet-stream" }.toMediaType()))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        return CancellableHttp.use(Http.client.newCall(builder.build())) { res, _ ->
            val text = res.body?.byteStream()?.use { BoundedInput.read(it, 2L * 1024 * 1024) }
                ?.toString(Charsets.UTF_8).orEmpty()
            if (res.code !in 200..299) {
                throw ApiException("OSS 请求失败 (${res.code})：${text.take(200)}", res.code)
            }
            val headerMap = linkedMapOf<String, String>()
            for (i in 0 until res.headers.size) {
                headerMap[res.headers.name(i).lowercase()] = res.headers.value(i)
            }
            text to headerMap
        }
    }

    private companion object {
        const val SMALL_FILE_THRESHOLD = 1024L * 1024L
    }
}
