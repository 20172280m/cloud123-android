package com.cloud123.app.data.remote

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.core.QuarkCredential
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest

data class QuarkRawResponse(
    val statusCode: Int,
    val body: String,
    val setCookies: List<String>,
    val usedCookie: String = "",
)

/**
 * 夸克网盘 HTTP 客户端：
 * - 自动携带 Cookie（`__pus`、`__puus` 等）及 `pr=ucpro&fr=pc` 公共查询参数；
 * - 支持服务端 `Set-Cookie` 增量回写刷新（如 `__puus` 滚动续期）；
 * - 统一处理夸克 `status` / `code` 错误码，`23018`（大文件直链受限）原样保留于 `ApiException.code` 供播放器回退 HLS。
 */
class QuarkHttpClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val rateMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    @Volatile
    var credentialProvider: () -> QuarkCredential? = { null }

    @Volatile
    var onCookiesRefreshed: (suspend (expectedCookie: String, refreshed: QuarkCredential) -> Unit)? = null

    @Volatile
    var onSessionExpired: (suspend (failedCookie: String) -> Unit)? = null

    /** 仅用于本地单测将硬编码域名重定向至回环 Mock 服务。 */
    internal var endpointRewriter: (String) -> String = { it }

    fun currentCookieHeader(): String = credentialProvider()?.toCookieHeader().orEmpty()

    suspend fun notifySessionExpired(failedCookie: String) {
        if (failedCookie.isNotBlank()) {
            runCatching { onSessionExpired?.invoke(failedCookie) }
        }
    }

    /** 当前会话不可逆摘要，避免缓存键保留明文 Cookie。 */
    fun activeOwnerKey(): String {
        val raw = credentialProvider()?.toCookieHeader().orEmpty()
        if (raw.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** 下载与流媒体播放请求头（夸克直链和 M3U8 均校验 Cookie + Referer + UA）。 */
    fun downloadHeaders(forStreaming: Boolean = false): Map<String, String> = buildMap {
        credentialProvider()?.takeIf { it.isValid }?.let { put("Cookie", it.toCookieHeader()) }
        put("User-Agent", if (forStreaming) QuarkConfig.USER_AGENT else QuarkConfig.DOWNLOAD_USER_AGENT)
        put("Referer", QuarkConfig.REFERER)
        put("Origin", QuarkConfig.ORIGIN)
    }

    fun isQuarkUrl(url: String): Boolean {
        val host = url.trim().toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return QUARK_DOMAINS.any { domain -> host == domain || host.endsWith(".$domain") }
    }

    suspend fun getJson(
        url: String,
        query: Map<String, String> = emptyMap(),
        includeClientParams: Boolean = true,
        referer: String = QuarkConfig.REFERER,
        origin: String = QuarkConfig.ORIGIN,
        userAgent: String = QuarkConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: QuarkCredential? = null,
        checkCode: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        val params = mergeClientParams(query, includeClientParams)
        val fullUrl = appendQuery(url, params)
        val raw = execute(
            builder = Request.Builder().url(fullUrl).get(),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
        )
        parseAndCheck(
            raw = raw,
            checkCode = checkCode,
            authenticated = authenticated && credentialOverride == null,
        )
    }

    suspend fun postJson(
        url: String,
        body: JsonObject,
        query: Map<String, String> = emptyMap(),
        includeClientParams: Boolean = true,
        referer: String = QuarkConfig.REFERER,
        origin: String = QuarkConfig.ORIGIN,
        userAgent: String = QuarkConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: QuarkCredential? = null,
        checkCode: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        val params = mergeClientParams(query, includeClientParams)
        val fullUrl = appendQuery(url, params)
        val reqBody = body.toString().toRequestBody(jsonMedia)
        val raw = execute(
            builder = Request.Builder().url(fullUrl).post(reqBody),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
        )
        parseAndCheck(
            raw = raw,
            checkCode = checkCode,
            authenticated = authenticated && credentialOverride == null,
        )
    }

    suspend fun getRaw(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = QuarkConfig.REFERER,
        origin: String = QuarkConfig.ORIGIN,
        userAgent: String = QuarkConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: QuarkCredential? = null,
    ): QuarkRawResponse = withContext(Dispatchers.IO) {
        val fullUrl = appendQuery(url, query)
        execute(
            builder = Request.Builder().url(fullUrl).get(),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
        )
    }

    private suspend fun execute(
        builder: Request.Builder,
        referer: String,
        origin: String,
        userAgent: String,
        authenticated: Boolean,
        credentialOverride: QuarkCredential?,
    ): QuarkRawResponse {
        throttle()
        val cred = credentialOverride ?: if (authenticated) credentialProvider() else null
        if (authenticated && (cred == null || !cred.isValid)) {
            throw AuthExpiredException("请先登录夸克网盘")
        }
        val cookieHeader = cred?.toCookieHeader().orEmpty()
        builder
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        if (origin.isNotBlank()) builder.header("Origin", origin)
        if (cookieHeader.isNotBlank()) builder.header("Cookie", cookieHeader)

        val raw = CancellableHttp.use(Http.client.newCall(builder.build())) { res, _ ->
            val setCookies = res.headers("Set-Cookie")
            val body = res.body?.byteStream()?.use { input ->
                BoundedInput.read(input, MAX_BODY_BYTES).toString(Charsets.UTF_8)
            }.orEmpty()
            QuarkRawResponse(
                statusCode = res.code,
                body = body,
                setCookies = setCookies,
                usedCookie = cookieHeader,
            )
        }
        if (authenticated && credentialOverride == null && cred != null && raw.setCookies.isNotEmpty()) {
            val merged = cred.mergeSetCookies(raw.setCookies)
            if (merged.toCookieHeader() != cookieHeader && merged.isValid) {
                runCatching { onCookiesRefreshed?.invoke(cookieHeader, merged) }
            }
        }
        return raw
    }

    private suspend fun parseAndCheck(
        raw: QuarkRawResponse,
        checkCode: Boolean,
        authenticated: Boolean,
    ): JsonObject {
        if (raw.statusCode == 401 || raw.statusCode == 403) {
            if (authenticated) {
                runCatching { onSessionExpired?.invoke(raw.usedCookie) }
                throw AuthExpiredException("夸克网盘登录已过期，请重新登录")
            }
            throw ApiException("夸克接口拒绝访问（HTTP ${raw.statusCode}）", raw.statusCode)
        }
        val obj = runCatching { json.parseToJsonElement(raw.body) as? JsonObject }.getOrNull()
            ?: throw ApiException("夸克响应解析失败（HTTP ${raw.statusCode}）", raw.statusCode)

        if (checkCode) {
            val status = (obj["status"] as? JsonPrimitive)?.intOrNull ?: raw.statusCode
            val code = (obj["code"] as? JsonPrimitive)?.intOrNull ?: 0
            val message = (obj["message"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (status == 401 || code == 31001 || code == 31002) {
                if (authenticated) {
                    runCatching { onSessionExpired?.invoke(raw.usedCookie) }
                }
                throw AuthExpiredException(message.ifBlank { "夸克网盘登录已过期，请重新登录" })
            }
            if (status >= 400 || (code != 0 && code != 200)) {
                val errMsg = message.ifBlank { "夸克请求失败（status=$status, code=$code）" }
                throw ApiException(errMsg, if (code != 0) code else status)
            }
        }
        return obj
    }

    private suspend fun throttle() {
        rateMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = QuarkConfig.MIN_REQUEST_INTERVAL_MS - (now - lastRequestAtMs)
            if (waitMs > 0L) delay(waitMs)
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private fun mergeClientParams(query: Map<String, String>, includeClientParams: Boolean): Map<String, String> =
        if (!includeClientParams) {
            query
        } else {
            buildMap {
                put("pr", "ucpro")
                put("fr", "pc")
                put("uc_param_str", "")
                putAll(query)
            }
        }

    private fun appendQuery(url: String, query: Map<String, String>): String {
        val target = endpointRewriter(url)
        if (query.isEmpty()) return target
        val sep = if (target.contains('?')) '&' else '?'
        val encoded = query.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$target$sep$encoded"
    }

    companion object {
        private const val MAX_BODY_BYTES = 8L * 1024 * 1024
        private val QUARK_DOMAINS = listOf("quark.cn", "uc.cn", "myquark.cn", "ucweb.com", "alibabachengdun.com")
    }
}
