package com.cloud123.app.data.remote

import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.Http
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import kotlin.random.Random

/** 未按业务码拦截的原始回包：回收站接口允许 code=1，需要调用方自行判定。 */
data class ApiEnvelope(
    val code: Int,
    val message: String,
    val data: JsonObject?,
)

/**
 * 123 业务请求统一实现，对应鸿蒙端 openapi/OpenApiClient.ets：
 * 签名 / 鉴权头 / 业务码 / 401 按请求token失效；仅GET限流可退避，写请求不自动重发。
 */
class OpenApiClient(
    private val auth: AuthRepository,
    private val apiBase: String = AppConfig.API_BASE,
    private val apiPath: String = AppConfig.API_PATH,
    private val platform: String = AppConfig.PLATFORM,
    private val signVersion: String = AppConfig.SIGN_VERSION,
    private val origin: String = AppConfig.ORIGIN,
    private val referer: String = AppConfig.REFERER,
) {
    private val writeHttp by lazy { Http.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private class AuthExpiredSignal : Exception()

    suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonObject? =
        request("GET", path, query, null)

    suspend fun post(path: String, body: JsonObject): JsonObject? =
        request("POST", path, emptyMap(), body.toString())

    /** 鸿蒙授权撤销使用 DELETE + 查询参数，不是 POST JSON。 */
    suspend fun delete(path: String, query: Map<String, String> = emptyMap()): JsonObject? =
        request("DELETE", path, query, null)

    /** 写操作需要区分 0/1/200 的场合（入回收站 code=1 也算成功）。 */
    suspend fun postEnvelope(path: String, body: JsonObject): ApiEnvelope =
        envelopeOf(execute("POST", path, emptyMap(), body.toString()))

    /** multipart 上传：头像等单文件字段走这里，字段名由调用方指定（头像为 head-pic）。 */
    suspend fun postMultipart(
        path: String,
        fieldName: String,
        fileName: String,
        contentType: String,
        data: ByteArray,
    ): JsonObject? = withContext(Dispatchers.IO) {
        val token = auth.requireToken()
        val url = buildUrl(path, emptyMap())
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                fieldName,
                fileName,
                data.toRequestBody(contentType.toMediaType()),
            )
            .build()
        val request = Request.Builder().url(url).apply {
            header("platform", platform)
            header("origin", origin)
            header("referer", referer)
            header("accept", "application/json, text/plain, */*")
            header("accept-language", "zh-CN")
            if (platform == "web") {
                // 网页口径备份：SSE 统计流的网页 origin/referer。
                header("origin", "https://yun.123pan.cn")
                header("referer", "https://yun.123pan.cn/")
            }
            header("Authorization", "Bearer $token")
            header("app-version", signVersion)
            if (platform == "android") {
                header("x-app-version", AppConfig.APP_VERSION)
                header("x-channel", AppConfig.CHANNEL)
            }
            auth.loginUuid().takeIf { it.isNotEmpty() }?.let { header("loginuuid", it) }
            DeviceIdentity.headers().forEach { (key, value) -> header(key, value) }
        }.post(body).build()

        val (httpCode, text) = readResponse(request)
        auth.ensureCurrent(token)
        val unauthorizedRoot = if (httpCode == 401) parseUnauthorizedBody(text) else null
        val unauthorizedCode = unauthorizedRoot?.get("code")?.jsonPrimitive?.intOrNull
        val unauthorizedMessage = unauthorizedRoot?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        val passwordRejection = unauthorizedCode != 20101 &&
            BusinessRequestPolicy.isSharePasswordRejection(path, 401, unauthorizedMessage)
        if (httpCode == 401 && !passwordRejection) {
            auth.invalidate(token)
            throw AuthExpiredException()
        }
        if (unauthorizedRoot == null) com.cloud123.app.data.BackupValidation.depth(text, 64)
        val root = unauthorizedRoot ?: runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse {
            throw ApiException("123 接口返回异常（HTTP $httpCode）", httpCode)
        }
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: throw ApiException("123 接口未返回有效业务状态，结果无法确认")
        val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (code == 20101 || code == 401 && !BusinessRequestPolicy.isSharePasswordRejection(path, code, message)) {
            auth.invalidate(token)
            throw AuthExpiredException()
        }
        if (httpCode >= 300) {
            throw ApiException(message.ifEmpty { "123 接口返回异常（HTTP ${httpCode}）" }, httpCode)
        }
        if (code != 0 && code != 200) {
            throw ApiException(message.ifEmpty { "123 接口错误（$code）" }, code)
        }
        root["data"] as? JsonObject
    }

    private fun envelopeOf(root: JsonObject): ApiEnvelope = ApiEnvelope(
        code = root["code"]?.jsonPrimitive?.intOrNull ?: throw ApiException("123 接口未返回有效业务状态，结果无法确认"),
        message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        data = root["data"] as? JsonObject,
    )

    private suspend fun request(
        method: String,
        path: String,
        query: Map<String, String>,
        body: String?,
    ): JsonObject? {
        val envelope = envelopeOf(execute(method, path, query, body))
        if (envelope.code != 0 && envelope.code != 200) {
            throw ApiException(
                envelope.message.ifEmpty { "123 接口错误（${envelope.code}）" },
                envelope.code,
            )
        }
        return envelope.data
    }

    private suspend fun execute(
        method: String,
        path: String,
        query: Map<String, String>,
        body: String?,
        retried: Boolean = false,
        networkRetryIndex: Int = 0,
    ): JsonObject = withContext(Dispatchers.IO) {
        val token = auth.requireToken()
        val url = buildUrl(path, query)
        val builder = Request.Builder().url(url).apply {
            header("platform", platform)
            header("origin", origin)
            header("referer", referer)
            header("accept", "application/json, text/plain, */*")
            header("accept-language", "zh-CN")
            header("Authorization", "Bearer $token")
            header("app-version", signVersion)
            if (platform == "android") {
                header("x-app-version", AppConfig.APP_VERSION)
                header("x-channel", AppConfig.CHANNEL)
            }
            auth.loginUuid().takeIf { it.isNotEmpty() }?.let { header("loginuuid", it) }
            DeviceIdentity.headers().forEach { (key, value) -> header(key, value) }
            if (body != null) header("Content-Type", "application/json;charset=UTF-8")
        }
        val request = when (method) {
            "GET" -> builder.get().build()
            "DELETE" -> builder.delete().build()
            "POST" -> builder.post((body ?: "").toRequestBody("application/json;charset=UTF-8".toMediaType())).build()
            else -> throw IllegalArgumentException("unsupported method $method")
        }

        val (httpCode, text) = try {
            readResponse(request)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: IOException) {
            if (!BusinessRequestPolicy.retryReadNetwork(method, networkRetryIndex, error)) throw error
            val jitter = Random.nextLong(0L, 251L)
            delay(BusinessRequestPolicy.readNetworkRetryDelayMillis(networkRetryIndex) + jitter)
            auth.ensureCurrent(token)
            return@withContext execute(method, path, query, body, retried, networkRetryIndex + 1)
        }
        auth.ensureCurrent(token)
        val unauthorizedRoot = if (httpCode == 401) parseUnauthorizedBody(text) else null
        val unauthorizedCode = unauthorizedRoot?.get("code")?.jsonPrimitive?.intOrNull
        val unauthorizedMessage = unauthorizedRoot?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        val passwordRejection = unauthorizedCode != 20101 &&
            BusinessRequestPolicy.isSharePasswordRejection(path, 401, unauthorizedMessage)
        if (httpCode == 401 && !passwordRejection) {
            auth.invalidate(token)
            throw AuthExpiredException()
        }
        if (unauthorizedRoot == null) com.cloud123.app.data.BackupValidation.depth(text, 64)
        val root = unauthorizedRoot ?: runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse {
            throw ApiException("123 接口返回异常（HTTP $httpCode）", httpCode)
        }
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: throw ApiException("123 接口未返回有效业务状态，结果无法确认")
        val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()

        if (code == 20101 ||
            code == 401 && !BusinessRequestPolicy.isSharePasswordRejection(path, code, message)
        ) {
            auth.invalidate(token)
            throw AuthExpiredException()
        }
        val rateLimited = httpCode == 429 || code == 429 ||
            (code != 0 && code != 200 && (message.contains("频繁") || message.contains("稍后")))
        if (BusinessRequestPolicy.retry(method, retried, rateLimited)) {
            delay(1200)
            auth.ensureCurrent(token)
            return@withContext execute(method, path, query, body, true, networkRetryIndex)
        }
        if (httpCode >= 300) {
            throw ApiException(message.ifEmpty { "123 接口返回异常（HTTP ${httpCode}）" }, httpCode)
        }
        root
    }

    private suspend fun readResponse(request: Request): Pair<Int, String> =
        CancellableHttp.use((if (request.method == "GET") Http.client else writeHttp).newCall(request)) { response, job ->
            val text = response.body?.byteStream()?.use { input ->
                BoundedInput.read(input, 32L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8)
            }.orEmpty()
            response.code to text
        }

    private fun parseUnauthorizedBody(text: String): JsonObject? = runCatching {
        com.cloud123.app.data.BackupValidation.depth(text, 64)
        json.parseToJsonElement(text).jsonObject
    }.getOrNull()

    /**
     * SSE 流：逐条 `data:` 事件回调；回调返回 false 时主动断开。
     * 用于 /file/detail/query 统计流（默认安卓 profile，备份网页 detail profile 时带网页 origin/referer）。
     */
    suspend fun streamSse(
        path: String,
        query: Map<String, String> = emptyMap(),
        onEvent: (String) -> Boolean,
    ) = withContext(Dispatchers.IO) {
        val token = auth.requireToken()
        val url = buildUrl(path, query)
        val request = Request.Builder().url(url).apply {
            header("platform", platform)
            header("origin", origin)
            header("referer", referer)
            header("accept", "text/event-stream")
            header("cache-control", "no-cache")
            header("accept-language", "zh-CN")
            header("Authorization", "Bearer $token")
            header("app-version", signVersion)
            if (platform == "android") {
                header("x-app-version", AppConfig.APP_VERSION)
                header("x-channel", AppConfig.CHANNEL)
            }
            auth.loginUuid().takeIf { it.isNotEmpty() }?.let { header("loginuuid", it) }
            DeviceIdentity.headers().forEach { (key, value) -> header(key, value) }
        }.get().build()
        try {
            CancellableHttp.use(Http.client.newCall(request)) { response, job ->
                auth.ensureCurrent(token)
                if (BusinessRequestPolicy.isAuthExpired(response.code, 0)) throw AuthExpiredSignal()
                if (!response.isSuccessful) throw ApiException("123 统计流连接失败（HTTP ${response.code}）", response.code)
                val source = response.body?.source() ?: throw ApiException("123 统计流为空")
                val data = StringBuilder()
                while (!source.exhausted()) {
                    job.ensureActive()
                    auth.ensureCurrent(token)
                    val line = source.readUtf8LineStrict(1024L * 1024)
                    when {
                        line.isEmpty() -> if (data.isNotEmpty()) {
                            val event = data.toString()
                            data.clear()
                            val eventCode = runCatching {
                                json.parseToJsonElement(event).jsonObject["code"]?.jsonPrimitive?.intOrNull ?: 0
                            }.getOrDefault(0)
                            if (BusinessRequestPolicy.isAuthExpired(0, eventCode)) throw AuthExpiredSignal()
                            val keep = onEvent(event)
                            if (!keep) break
                        }
                        line.startsWith("data:") -> {
                            require(data.length + line.length <= 1024 * 1024) { "统计流事件超过大小上限" }
                            if (data.isNotEmpty()) data.append('\n')
                            data.append(line.removePrefix("data:").trim())
                        }
                    }
                }
            }
        } catch (_: AuthExpiredSignal) {
            auth.invalidate(token)
            throw AuthExpiredException()
        }
    }

    private fun buildUrl(path: String, query: Map<String, String>): String {
        val random = if (platform == "ohos") {
            (Math.random() * 1_000_001).toLong() + 100_000
        } else {
            (Math.random() * 10_000_000).toLong()
        }
        val signed = com.cloud123.app.core.ApiSigner.signed(
            now = System.currentTimeMillis(),
            random = random,
            path = "$apiPath$path",
            platform = platform,
            signVersion = signVersion,
            fractionalTimestamp = platform != "ohos",
        )
        val all = LinkedHashMap<String, String>()
        all.putAll(query)
        all[signed.key] = signed.value
        val encoded = all.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return "$apiBase$path?$encoded"
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
