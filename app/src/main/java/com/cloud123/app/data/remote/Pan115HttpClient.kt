package com.cloud123.app.data.remote

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.core.Pan115Credential
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.Request
import java.net.URLEncoder

/**
 * 115 网盘 HTTP 客户端：
 * - 自动携带 Cookie（UID/CID/SEID/KID）、115Browser User-Agent 与 Referer。
 * - 内置轻量节流（>=120ms），避免高频请求触发 115 风控。
 * - 统一校验 `state` / `errno` / `errNo`，识别 99 / 990001 / 40101035 等失效码并映射为 [AuthExpiredException]。
 */
class Pan115HttpClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val rateMutex = Mutex()
    private var lastRequestAtMs: Long = 0L
    private val forwardClient by lazy {
        Http.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).build()
    }
    private val longPollClient by lazy {
        Http.client.newBuilder()
            .readTimeout(40, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    var credentialProvider: () -> Pan115Credential? = { null }

    @Volatile
    var onSessionExpired: (suspend () -> Unit)? = null

    /** 下载、播放与 MKV Range 探测必须携带与获取直链时一致的 Cookie / UA / Referer。 */
    fun downloadHeaders(): Map<String, String> = buildMap {
        credentialProvider()?.takeIf { it.isValid }?.let { put("Cookie", it.toCookieHeader()) }
        put("User-Agent", Pan115Config.USER_AGENT)
        put("Referer", Pan115Config.REFERER)
    }

    fun isPan115Url(url: String): Boolean {
        val host = url.lowercase()
        return host.contains("115.com") || host.contains("115cdn.com") || host.contains("115vod.com") || host.contains("anxia.com")
    }

    suspend fun getJson(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = Pan115Config.REFERER,
        origin: String = Pan115Config.ORIGIN,
        authenticated: Boolean = true,
        credentialOverride: Pan115Credential? = null,
        checkState: Boolean = true,
        longPoll: Boolean = false,
    ): JsonObject = withContext(Dispatchers.IO) {
        val fullUrl = appendQuery(url, query)
        val raw = execute(
            builder = Request.Builder().url(fullUrl).get(),
            referer = referer,
            origin = origin,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
            longPoll = longPoll,
        )
        parseAndCheck(raw, checkState = checkState, authenticated = authenticated)
    }

    suspend fun postForm(
        url: String,
        form: List<Pair<String, String>> = emptyList(),
        query: Map<String, String> = emptyMap(),
        referer: String = Pan115Config.REFERER,
        origin: String = Pan115Config.ORIGIN,
        authenticated: Boolean = true,
        credentialOverride: Pan115Credential? = null,
        checkState: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        val fullUrl = appendQuery(url, query)
        val body = FormBody.Builder().apply {
            form.forEach { (k, v) -> add(k, v) }
        }.build()
        val raw = execute(
            builder = Request.Builder().url(fullUrl).post(body),
            referer = referer,
            origin = origin,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
        )
        parseAndCheck(raw, checkState = checkState, authenticated = authenticated)
    }

    suspend fun getRaw(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = Pan115Config.REFERER,
        origin: String = Pan115Config.ORIGIN,
        authenticated: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        execute(
            builder = Request.Builder().url(appendQuery(url, query)).get(),
            referer = referer,
            origin = origin,
            authenticated = authenticated,
            credentialOverride = null,
        )
    }

    private suspend fun execute(
        builder: Request.Builder,
        referer: String,
        origin: String = Pan115Config.ORIGIN,
        authenticated: Boolean,
        credentialOverride: Pan115Credential?,
        longPoll: Boolean = false,
    ): String {
        val cred = credentialOverride ?: credentialProvider()
        if (authenticated && (cred == null || !cred.isValid)) {
            throw AuthExpiredException("请先登录 115 网盘")
        }
        if (!longPoll) paceRequest()
        builder
            .header("User-Agent", Pan115Config.USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", referer)
            .header("Origin", origin)
        if (cred != null && cred.isValid) {
            builder.header("Cookie", cred.toCookieHeader())
        }
        val request = builder.build()
        val activeClient = when {
            longPoll -> longPollClient
            request.url.toString() == Pan115Config.API_CHAT_FORWARD -> forwardClient
            else -> Http.client
        }
        val (status, raw) = CancellableHttp.use(activeClient.newCall(request)) { res, _ ->
            val bodyText = res.body?.byteStream()?.use { BoundedInput.read(it, 16L * 1024 * 1024) }
                ?.toString(Charsets.UTF_8).orEmpty()
            res.code to bodyText
        }
        if (status == 401 || status == 403) {
            if (authenticated && status == 401) {
                onSessionExpired?.invoke()
                throw AuthExpiredException("115 登录已失效，请重新登录")
            }
            throw ApiException("115 请求被拒绝（HTTP $status）")
        }
        if (status !in 200..299) {
            throw ApiException("115 请求失败（HTTP $status）", status)
        }
        return raw
    }

    private suspend fun paceRequest() {
        rateMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = Pan115Config.MIN_REQUEST_INTERVAL_MS - (now - lastRequestAtMs)
            if (waitMs > 0L) delay(waitMs)
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private suspend fun parseAndCheck(
        raw: String,
        checkState: Boolean,
        authenticated: Boolean,
    ): JsonObject {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return buildJsonObject {}
        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: throw ApiException("115 返回格式异常")
        if (!checkState) return obj
        val stateEl = obj["state"] as? JsonPrimitive
        val failed = when {
            stateEl == null -> false
            stateEl.isString -> stateEl.content == "false" || stateEl.content == "0"
            else -> stateEl.booleanOrNull == false || stateEl.intOrNull == 0
        }
        if (failed) {
            val code = listOf("errno", "errNo", "errcode", "code")
                .firstNotNullOfOrNull { key ->
                    val p = obj[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
                    p.intOrNull ?: p.contentOrNull?.toIntOrNull()
                } ?: 0
            val deny = (obj["data"] as? JsonObject)?.get("deny") as? JsonObject
            val serverMsg = (deny?.get("display_message") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: listOf("error_msg", "error", "msg", "message")
                .firstNotNullOfOrNull { key ->
                    (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                }.orEmpty()
            if (code in LOGIN_EXPIRED_CODES && authenticated) {
                onSessionExpired?.invoke()
                throw AuthExpiredException(mapError(code, serverMsg))
            }
            throw ApiException(mapError(code, serverMsg))
        }
        return obj
    }

    private fun appendQuery(url: String, query: Map<String, String>): String {
        if (query.isEmpty()) return url
        val encoded = query.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return if ('?' in url) "$url&$encoded" else "$url?$encoded"
    }

    companion object {
        private val LOGIN_EXPIRED_CODES = setOf(99, 990001, 40101032, 40101035, 40101037)

        internal fun mapError(code: Int, serverMsg: String): String = when (code) {
            99, 990001, 40101032, 40101035, 40101037 -> "115 登录已失效或被其他设备挤出，请重新登录"
            10004 -> "不支持或无效的离线下载链接"
            10008 -> "该离线任务已存在"
            10010 -> "本月离线下载配额已用完"
            20004 -> "目标已存在同名文件或文件夹"
            50001, 50003, 50015 -> "文件不存在或提取码已失效"
            50028 -> "文件过大，当前账号无法直接获取下载链接"
            70005, 231011 -> "目标文件不存在或已删除"
            91002 -> "不能复制到自身或子目录"
            800006 -> "不能移动到自身或子目录"
            40199002 -> "二维码已过期，请刷新重试"
            4100009, 4100026 -> "分享链接已失效或不存在"
            else -> serverMsg.ifBlank { if (code != 0) "115 操作失败（错误码 $code）" else "115 操作失败" }
        }
    }
}
