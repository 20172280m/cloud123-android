package com.cloud123.app.data.guangya

import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

class GuangyaDeveloperApiException(
    message: String,
    val apiCode: Int? = null,
    val httpStatus: Int = 0,
    val retryable: Boolean = false,
) : Exception(message)

data class GuangyaDeveloperUploadStatus(
    val status: String,
    val totalCount: Int? = null,
    val successCount: Int? = null,
    val skippedCount: Int? = null,
    val message: String = "",
)

data class GuangyaDeveloperPreAuditStatus(
    val status: Int,
    val totalCount: Int? = null,
    val passedCount: Int? = null,
    val rejectedCount: Int? = null,
    val message: String = "",
)

/**
 * 光鸭开放网关客户端（`https://dapi.guangyapan.com`）：
 * 严格对齐光鸭多号秒传签名与业务码契约：
 * - `sign = sha512_hex(md5_raw_bytes("client_id=...&client_secret=...&nonce=...&timestamp=..."))`
 * - 支持所有权校验（`/userres/v1/file/get_file_detail`）、直传（`/developer/v1/upload_by_fileid`）、
 *   上传状态（`/developer/v1/upload_status`）、分批预审（`/developer/v1/pre_upload` / `pre_upload_status`）。
 */
open class GuangyaDeveloperClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    open suspend fun post(
        clientId: String,
        clientSecret: String,
        endpoint: String,
        body: JsonObject = buildJsonObject {},
    ): JsonObject = withContext(Dispatchers.IO) {
        val cleanEndpoint = if (endpoint.startsWith("/")) endpoint else "/$endpoint"
        val headers = buildHeaders(clientId = clientId, clientSecret = clientSecret)
        val url = "${baseUrl.trimEnd('/')}$cleanEndpoint"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .post(body.toString().toRequestBody(JSON_MEDIA))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        val (httpStatus, raw) = try {
            CancellableHttp.use(Http.client.newCall(reqBuilder.build())) { res, _ ->
                val text = res.body?.string().orEmpty()
                res.code to text
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            throw GuangyaDeveloperApiException(
                message = "无法连接开发者接口 $cleanEndpoint：${err.message ?: "网络异常"}",
                httpStatus = 502,
                retryable = true,
            )
        }

        val cleanRaw = raw.trim().trimStart('\uFEFF')
        val payload = if (cleanRaw.isEmpty()) {
            buildJsonObject {}
        } else {
            runCatching { json.parseToJsonElement(cleanRaw) as? JsonObject }.getOrNull()
                ?: throw GuangyaDeveloperApiException(
                    message = "开发者接口 $cleanEndpoint 返回了非 JSON 响应",
                    httpStatus = httpStatus,
                    retryable = httpStatus >= 500,
                )
        }

        val code = parseIntField(payload, "code") ?: 0
        if (httpStatus !in 200..299 || code != 0) {
            val fallback = directString(payload, "msg") ?: directString(payload, "message") ?: ""
            val retryable = httpStatus == 429 || httpStatus >= 500 || code in RETRYABLE_CODES
            throw GuangyaDeveloperApiException(
                message = mapErrorMessage(code, fallback),
                apiCode = code.takeIf { it != 0 },
                httpStatus = httpStatus,
                retryable = retryable,
            )
        }
        payload
    }

    suspend fun postWithRetry(
        clientId: String,
        clientSecret: String,
        endpoint: String,
        body: JsonObject = buildJsonObject {},
        retries: Int = 2,
    ): JsonObject {
        var attempt = 0
        while (true) {
            try {
                return post(clientId, clientSecret, endpoint, body)
            } catch (err: CancellationException) {
                throw err
            } catch (err: GuangyaDeveloperApiException) {
                if (!err.retryable || attempt >= retries) throw err
                val waitSec = if (err.apiCode == CODE_RATE_LIMIT) 60L else (2L * (attempt + 1)).coerceAtMost(60L)
                delay(waitSec * 1000L)
                attempt += 1
            }
        }
    }

    suspend fun getFileDetail(clientId: String, clientSecret: String, fileId: String): JsonObject =
        post(
            clientId = clientId,
            clientSecret = clientSecret,
            endpoint = PATH_FILE_DETAIL,
            body = buildJsonObject { put("fileId", fileId.trim()) },
        )

    suspend fun submitUploadByFileIds(
        clientId: String,
        clientSecret: String,
        tokenId: String,
        fileIds: List<String>,
    ): String {
        val resp = postWithRetry(
            clientId = clientId,
            clientSecret = clientSecret,
            endpoint = PATH_UPLOAD_BY_FILEID,
            body = buildJsonObject {
                put("token_id", tokenId.trim())
                putJsonArray("file_ids") { fileIds.forEach { add(it) } }
            },
        )
        return extractTaskId(resp)
            ?: throw GuangyaDeveloperApiException("开发者接口没有返回秒传任务 ID")
    }

    suspend fun queryUploadStatus(
        clientId: String,
        clientSecret: String,
        taskId: String,
    ): GuangyaDeveloperUploadStatus {
        val resp = postWithRetry(
            clientId = clientId,
            clientSecret = clientSecret,
            endpoint = PATH_UPLOAD_STATUS,
            body = buildJsonObject { put("task_id", taskId.trim()) },
        )
        return parseUploadStatus(resp)
    }

    suspend fun submitPreUpload(
        clientId: String,
        clientSecret: String,
        tokenId: String,
        fileIds: List<String>,
    ): String {
        val resp = postWithRetry(
            clientId = clientId,
            clientSecret = clientSecret,
            endpoint = PATH_PRE_UPLOAD,
            body = buildJsonObject {
                put("token_id", tokenId.trim())
                putJsonArray("file_ids") { fileIds.forEach { add(it) } }
            },
        )
        return extractTaskId(resp)
            ?: throw GuangyaDeveloperApiException("开发者接口没有返回预审任务 ID")
    }

    suspend fun queryPreUploadStatus(
        clientId: String,
        clientSecret: String,
        taskId: String,
    ): GuangyaDeveloperPreAuditStatus {
        val resp = postWithRetry(
            clientId = clientId,
            clientSecret = clientSecret,
            endpoint = PATH_PRE_UPLOAD_STATUS,
            body = buildJsonObject { put("task_id", taskId.trim()) },
        )
        return parsePreAuditStatus(resp)
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://dapi.guangyapan.com"
        const val PATH_FILE_DETAIL = "/userres/v1/file/get_file_detail"
        const val PATH_UPLOAD_BY_FILEID = "/developer/v1/upload_by_fileid"
        const val PATH_UPLOAD_STATUS = "/developer/v1/upload_status"
        const val PATH_PRE_UPLOAD = "/developer/v1/pre_upload"
        const val PATH_PRE_UPLOAD_STATUS = "/developer/v1/pre_upload_status"

        const val MAX_ITEMS_PER_TRANSFER = 20
        const val PRE_AUDIT_BATCH_SIZE = 20

        const val CODE_RATE_LIMIT = 18010
        const val CODE_NEEDS_PRE_AUDIT = 18011
        const val CODE_BUSY = 18013
        const val CODE_ALREADY_TRANSFERRED = 18014

        private val RETRYABLE_CODES = setOf(CODE_RATE_LIMIT, CODE_BUSY)
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val RANDOM = SecureRandom()

        fun normalizeAsciiSetting(raw: String, label: String, maxLen: Int = 256): String {
            val clean = raw.trim()
            if (clean.isEmpty()) throw IllegalArgumentException("${label}不能为空")
            if (clean.length > maxLen) throw IllegalArgumentException("${label}不能超过 $maxLen 个字符")
            if (clean.any { it.code !in 0x21..0x7e }) {
                throw IllegalArgumentException("${label}只能包含可见 ASCII 字符")
            }
            return clean
        }

        fun generateNonce(): String {
            val bytes = ByteArray(16)
            RANDOM.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun buildSignature(
            clientId: String,
            clientSecret: String,
            nonce: String,
            timestampSec: Long,
        ): String {
            val cleanId = normalizeAsciiSetting(clientId, "开发者 client_id")
            val cleanSecret = normalizeAsciiSetting(clientSecret, "开发者 client_secret")
            val cleanNonce = normalizeAsciiSetting(nonce, "nonce", maxLen = 32)
            require(cleanNonce.length >= 16) { "nonce 必须为 16 到 32 个字符" }
            require(timestampSec >= 1_000_000_000L) { "timestamp 必须是 Unix 秒级时间戳" }
            val source = "client_id=$cleanId&client_secret=$cleanSecret&nonce=$cleanNonce&timestamp=$timestampSec"
            val md5Bytes = MessageDigest.getInstance("MD5").digest(source.toByteArray(Charsets.UTF_8))
            val sha512Bytes = MessageDigest.getInstance("SHA-512").digest(md5Bytes)
            return sha512Bytes.joinToString("") { "%02x".format(it) }
        }

        fun buildHeaders(
            clientId: String,
            clientSecret: String,
            nonce: String = generateNonce(),
            timestampSec: Long = System.currentTimeMillis() / 1000L,
        ): Map<String, String> {
            val cleanId = normalizeAsciiSetting(clientId, "开发者 client_id")
            val cleanSecret = normalizeAsciiSetting(clientSecret, "开发者 client_secret")
            val sign = buildSignature(cleanId, cleanSecret, nonce, timestampSec)
            return mapOf(
                "client_id" to cleanId,
                "nonce" to nonce,
                "timestamp" to timestampSec.toString(),
                "sign" to sign,
            )
        }

        fun mapErrorMessage(code: Int, fallback: String = ""): String = when (code) {
            18001 -> "接收 TOKEN 不存在或已删除"
            18002 -> "接收 TOKEN 已绑定其他开发者账号"
            18003 -> "发送账号与接收账号相同，不能互传"
            18006 -> "所选文件不属于当前开发者账号"
            18007 -> "小号云盘空间不足"
            18008 -> "小号授权的目标目录已不存在"
            18009 -> "任务不存在，或不属于当前开发者凭据"
            18010 -> "操作过于频繁，请稍后重试"
            18011 -> "文件尚未通过预审，暂时不能秒传"
            18012 -> "一次最多互传 20 项"
            18013 -> "开发者服务繁忙，请稍后重试"
            18014 -> "这些文件已经传给该小号，不能重复传输"
            18020 -> "开发者凭据无效或已删除"
            18021 -> "开发者签名校验失败"
            18022 -> "开发者签名已过期，请校准系统时间"
            18023 -> "开发者请求 nonce 已被使用"
            18025 -> "当前开发者凭据没有此接口权限"
            18026 -> "当前开发者账号已被限制使用接口"
            else -> fallback.trim().ifEmpty { "开发者接口失败（业务码 $code）" }
        }

        fun extractTaskId(resp: JsonObject): String? {
            val data = resp["data"] as? JsonObject
            return listOfNotNull(
                data?.let { directString(it, "task_id") },
                data?.let { directString(it, "taskId") },
                directString(resp, "task_id"),
                directString(resp, "taskId"),
            ).firstOrNull { it.isNotBlank() }
        }

        fun parseUploadStatus(resp: JsonObject): GuangyaDeveloperUploadStatus {
            val data = resp["data"] as? JsonObject ?: resp
            val status = (directString(data, "status") ?: directString(resp, "status") ?: "")
                .trim().lowercase(Locale.ROOT)
            val total = parseCount(data, "total_count", "totalCount")
            val success = parseCount(data, "success_count", "successCount")
                ?: parseCount(data, "use_count", "useCount")
            val skipped = parseCount(data, "skipped_count", "skippedCount")
            val msg = directString(data, "message") ?: directString(data, "msg") ?: ""
            return GuangyaDeveloperUploadStatus(
                status = status,
                totalCount = total,
                successCount = success,
                skippedCount = skipped,
                message = msg,
            )
        }

        fun parsePreAuditStatus(resp: JsonObject): GuangyaDeveloperPreAuditStatus {
            val data = resp["data"] as? JsonObject ?: resp
            val status = parseIntField(data, "status") ?: parseIntField(resp, "status") ?: 0
            val total = parseCount(data, "total_count", "totalCount")
            val passed = parseCount(data, "passed_count", "passedCount")
            val rejected = parseCount(data, "rejected_count", "rejectedCount")
            val msg = directString(data, "message") ?: directString(data, "msg") ?: ""
            return GuangyaDeveloperPreAuditStatus(
                status = status,
                totalCount = total,
                passedCount = passed,
                rejectedCount = rejected,
                message = msg,
            )
        }

        private fun parseCount(obj: JsonObject, snake: String, camel: String): Int? =
            parseIntField(obj, snake) ?: parseIntField(obj, camel)

        private fun parseIntField(obj: JsonObject, key: String): Int? {
            val p = obj[key] as? JsonPrimitive ?: return null
            return p.intOrNull ?: p.longOrNull?.toInt() ?: p.contentOrNull?.trim()?.toIntOrNull()
        }

        private fun directString(obj: JsonObject, key: String): String? =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
    }
}
