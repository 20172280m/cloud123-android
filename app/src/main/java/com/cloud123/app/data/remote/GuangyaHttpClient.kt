package com.cloud123.app.data.remote

import android.os.Build
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.core.Http
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** account.guangyapan.com 非 2xx 时携带 OAuth error code（如 authorization_pending）。 */
internal class GuangyaAccountException(
    val oauthError: String,
    message: String,
    val httpStatus: Int,
) : Exception(message)

/**
 * 光鸭云盘 HTTP 客户端：对齐 guangya_flutter Http / DioClient / AuthInterceptor / ResponseInterceptor。
 * - api 请求（api.guangyapan.com）：自动注入 clientId、did/dt、traceparent、Bearer token；
 *   遇到 401 时串行刷新 token 并重试 1 次；校验 business code in {null, 0, 200} ∪ allowedCodes。
 * - account 请求（account.guangyapan.com）：携带 Web 网关指纹头（x-client-id / x-device-*），跳过 business code 检查。
 */
class GuangyaHttpClient(
    private val apiBase: String = GuangyaConfig.API_BASE,
    private val accountBase: String = GuangyaConfig.ACCOUNT_BASE,
    private val deviceIdProvider: suspend () -> String,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val refreshLock = Mutex()

    @Volatile
    var tokenProvider: () -> String = { "" }

    @Volatile
    var refreshTokenHandler: (suspend (failedToken: String) -> String?)? = null

    @Volatile
    var onSessionExpired: (suspend () -> Unit)? = null

    suspend fun apiPost(
        path: String,
        body: JsonObject = buildJsonObject {},
        allowedCodes: Set<Int> = emptySet(),
        extraHeaders: Map<String, String> = emptyMap(),
        authenticated: Boolean = true,
    ): JsonObject = apiRequest("POST", path, body, allowedCodes, extraHeaders, authenticated)

    suspend fun apiGet(
        path: String,
        query: Map<String, String> = emptyMap(),
        allowedCodes: Set<Int> = emptySet(),
        extraHeaders: Map<String, String> = emptyMap(),
        authenticated: Boolean = true,
    ): JsonObject {
        val fullPath = if (query.isEmpty()) path else {
            val encoded = query.entries.joinToString("&") { (k, v) ->
                "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
            }
            if ('?' in path) "$path&$encoded" else "$path?$encoded"
        }
        return apiRequest("GET", fullPath, null, allowedCodes, extraHeaders, authenticated)
    }

    suspend fun apiMultipart(
        path: String,
        fieldName: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String = "application/x-bittorrent",
    ): JsonObject = withContext(Dispatchers.IO) {
        val deviceId = deviceIdProvider()
        suspend fun send(token: String): Pair<Int, String> {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(fieldName, fileName, bytes.toRequestBody(mimeType.toMediaType()))
                .addFormDataPart("clientId", GuangyaConfig.CLIENT_ID)
                .build()
            val builder = Request.Builder()
                .url("${apiBase.trimEnd('/')}$path")
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", GuangyaConfig.SHARE_ORIGIN)
                .header("Referer", GuangyaConfig.SHARE_REFERER)
                .header("User-Agent", GuangyaConfig.USER_AGENT)
                .header("traceparent", GuangyaConfig.generateTraceparent())
                .header("did", deviceId)
                .header("dt", "4")
                .post(multipart)
            if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
            return CancellableHttp.use(Http.client.newCall(builder.build())) { res, _ ->
                val raw = res.body?.byteStream()?.use { BoundedInput.read(it, 16L * 1024 * 1024) }
                    ?.toString(Charsets.UTF_8).orEmpty()
                res.code to raw
            }
        }
        val firstToken = tokenProvider()
        if (firstToken.isBlank()) throw AuthExpiredException("请先登录光鸭云盘")
        var (status, raw) = send(firstToken)
        if (status == 401) {
            val renewed = refreshLocked(firstToken) ?: throw AuthExpiredException("光鸭登录已过期，请重新登录")
            val retried = send(renewed)
            status = retried.first
            raw = retried.second
        }
        if (status == 401) {
            onSessionExpired?.invoke()
            throw AuthExpiredException("光鸭登录已过期，请重新登录")
        }
        parseApiPayload(status, raw, emptySet())
    }

    suspend fun accountRequest(
        path: String,
        method: String = "POST",
        body: JsonObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        authenticated: Boolean = false,
    ): JsonObject = withContext(Dispatchers.IO) {
        val deviceId = deviceIdProvider()
        val firstAbi = runCatching { Build.SUPPORTED_ABIS?.firstOrNull() }.getOrNull()
        val osVersion = if (firstAbi?.contains("arm", ignoreCase = true) == true) {
            "Linux armv8l"
        } else {
            "Android"
        }

        suspend fun send(token: String?): Pair<Int, String> {
            val builder = Request.Builder()
                .url("${accountBase.trimEnd('/')}$path")
                .header("Accept", "*/*")
                .header("Origin", GuangyaConfig.SHARE_ORIGIN)
                .header("Referer", GuangyaConfig.SHARE_REFERER)
                .header("User-Agent", GuangyaConfig.USER_AGENT)
                .header("did", deviceId)
                .header("dt", "4")
                .header("x-client-id", GuangyaConfig.CLIENT_ID)
                .header("x-client-version", "0.0.1")
                .header("x-device-id", deviceId)
                .header("x-device-model", "chrome%2F150.0.0.0")
                .header("x-device-name", "PC-Chrome")
                .header("x-device-sign", "wdi10.$deviceId${GuangyaConfig.randomHex(16)}")
                .header("x-net-work-type", "NONE")
                .header("x-os-version", osVersion)
                .header("x-platform-version", "1")
                .header("x-protocol-version", "301")
                .header("x-provider-name", "NONE")
                .header("x-sdk-version", "9.0.2")
            extraHeaders.forEach { (k, v) -> builder.header(k, v) }
            if (authenticated && !token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            if (method.equals("GET", ignoreCase = true)) {
                builder.get()
            } else {
                val payload = (body ?: buildJsonObject {}).toString()
                builder.header("Content-Type", "application/json")
                builder.method(method.uppercase(), payload.toRequestBody(JSON_MEDIA))
            }
            return CancellableHttp.use(Http.client.newCall(builder.build())) { res, _ ->
                val raw = res.body?.byteStream()?.use { BoundedInput.read(it, 8L * 1024 * 1024) }
                    ?.toString(Charsets.UTF_8).orEmpty()
                res.code to raw
            }
        }

        val initialToken = if (authenticated) tokenProvider() else null
        var (status, raw) = send(initialToken)
        if (status == 401 && authenticated && !isAuthExemptPath(path)) {
            val renewed = refreshLocked(initialToken.orEmpty()) ?: throw AuthExpiredException("光鸭登录已过期，请重新登录")
            val retried = send(renewed)
            status = retried.first
            raw = retried.second
        }
        if (status !in 200..299) {
            val parsed = parseObjectOrNull(raw)
            val oauthErr = JsonDeep.findString(parsed, listOf("error", "error_code")).orEmpty()
            val errMsg = parsed?.let(::extractErrorMessage)
                ?: raw.takeIf { it.isNotBlank() }?.take(300)
                ?: "请求失败 ($status)"
            if (status == 401 && authenticated && !isAuthExemptPath(path)) {
                onSessionExpired?.invoke()
                throw AuthExpiredException(errMsg)
            }
            throw GuangyaAccountException(oauthErr, errMsg, status)
        }
        parseObjectOrNull(raw) ?: buildJsonObject {}
    }

    private suspend fun apiRequest(
        method: String,
        path: String,
        body: JsonObject?,
        allowedCodes: Set<Int>,
        extraHeaders: Map<String, String>,
        authenticated: Boolean,
    ): JsonObject = withContext(Dispatchers.IO) {
        val deviceId = deviceIdProvider()
        val requestBody = if (method.equals("GET", ignoreCase = true)) {
            null
        } else {
            buildJsonObject {
                body?.forEach { (k, v) -> put(k, v) }
                if (body == null || !body.containsKey("clientId")) {
                    put("clientId", GuangyaConfig.CLIENT_ID)
                }
            }.toString()
        }

        suspend fun send(token: String?): Pair<Int, String> {
            val builder = Request.Builder()
                .url("${apiBase.trimEnd('/')}$path")
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", GuangyaConfig.SHARE_ORIGIN)
                .header("Referer", GuangyaConfig.SHARE_REFERER)
                .header("User-Agent", GuangyaConfig.USER_AGENT)
                .header("traceparent", GuangyaConfig.generateTraceparent())
                .header("did", deviceId)
                .header("dt", "4")
            extraHeaders.forEach { (k, v) -> builder.header(k, v) }
            if (authenticated && !token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            if (requestBody == null) {
                builder.get()
            } else {
                builder.header("Content-Type", "application/json")
                builder.post(requestBody.toRequestBody(JSON_MEDIA))
            }
            return CancellableHttp.use(Http.client.newCall(builder.build())) { res, _ ->
                val raw = res.body?.byteStream()?.use { BoundedInput.read(it, 16L * 1024 * 1024) }
                    ?.toString(Charsets.UTF_8).orEmpty()
                res.code to raw
            }
        }

        val initialToken = if (authenticated) {
            tokenProvider().also {
                if (it.isBlank()) throw AuthExpiredException("请先登录光鸭云盘")
            }
        } else null

        var (status, raw) = send(initialToken)
        if (status == 401 && authenticated && !isAuthExemptPath(path)) {
            val renewed = refreshLocked(initialToken.orEmpty()) ?: throw AuthExpiredException("光鸭登录已过期，请重新登录")
            val retried = send(renewed)
            status = retried.first
            raw = retried.second
        }
        if (status == 401 && authenticated) {
            onSessionExpired?.invoke()
            throw AuthExpiredException("光鸭登录已过期，请重新登录")
        }
        parseApiPayload(status, raw, allowedCodes)
    }

    private fun parseApiPayload(status: Int, raw: String, allowedCodes: Set<Int>): JsonObject {
        val obj = parseObjectOrNull(raw)
        if (status !in 200..299) {
            val message = obj?.let(::extractErrorMessage)
                ?: raw.takeIf { it.isNotBlank() }?.take(300)
                ?: "请求失败 ($status)"
            throw ApiException(message, status)
        }
        if (obj == null) {
            if (raw.isBlank()) return buildJsonObject {}
            throw ApiException("响应格式无效", status)
        }
        val code = parseBusinessCode(obj["code"])
        if (code == null || code == 0 || code == 200 || code in allowedCodes) {
            return obj
        }
        val message = extractErrorMessage(obj) ?: defaultBusinessError(code)
        throw ApiException(message, code)
    }

    private suspend fun refreshLocked(failedToken: String): String? = refreshLock.withLock {
        val current = tokenProvider()
        if (current.isNotBlank() && current != failedToken) {
            return@withLock current
        }
        val handler = refreshTokenHandler ?: return@withLock null
        handler.invoke(failedToken)
    }

    private fun isAuthExemptPath(path: String): Boolean =
        path.contains("/auth/signin") ||
            path.contains("/auth/verification") ||
            path.contains("/auth/device/code") ||
            path.contains("/auth/token")

    private fun parseObjectOrNull(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }

    internal companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun parseBusinessCode(element: JsonElement?): Int? {
            if (element == null) return null
            val primitive = element as? JsonPrimitive ?: return null
            return primitive.content.toIntOrNull()
        }

        fun extractErrorMessage(obj: JsonObject): String? =
            JsonDeep.findString(
                obj,
                listOf("message", "msg", "error_description", "errorDescription", "error_msg", "errorMsg", "error", "detail", "reason"),
            )

        fun defaultBusinessError(code: Int): String = when (code) {
            400 -> "请求参数错误"
            401 -> "未授权，请重新登录"
            403 -> "没有权限执行此操作"
            404 -> "接口不存在"
            500 -> "服务器内部错误"
            else -> "请求失败 ($code)"
        }
    }
}
