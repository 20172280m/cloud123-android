package com.cloud123.app.data.remote

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.BaiduCredential
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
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
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class BaiduRawResponse(
    val statusCode: Int,
    val body: String,
    val setCookies: List<String>,
    val location: String,
    val usedCookie: String = "",
)

/**
 * 百度网盘 HTTP 客户端：
 * - 自动携带 Cookie（BDUSS / STOKEN / BAIDUID / PTOKEN 及按需附加的 BDCLND 等）。
 * - 懒加载并缓存当前会话的 `bdstoken`（修改/删除/分享/转存接口所需）。
 * - 内置轻量节流（>=100ms）与 JSONP 脱壳解析，统一处理百度 `errno` 错误码。
 */
class BaiduHttpClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val rateMutex = Mutex()
    private val bdsTokenMutex = Mutex()
    private var lastRequestAtMs: Long = 0L
    @Volatile private var cachedBds: Pair<String, String>? = null

    private val longPollClient by lazy {
        Http.client.newBuilder()
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    private val noRedirectClient by lazy {
        Http.client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    @Volatile
    var credentialProvider: () -> BaiduCredential? = { null }

    @Volatile
    var onSessionExpired: (suspend (failedCookie: String) -> Unit)? = null

    fun clearCachedBdsToken() {
        cachedBds = null
    }

    /** 返回当前激活凭据的不可逆摘要，用于缓存按账号隔离且不在内存键中保留明文 BDUSS。 */
    fun activeOwnerKey(): String {
        val bduss = credentialProvider()?.bduss?.trim().orEmpty()
        if (bduss.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(bduss.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** 下载、播放与 Range 探测必须携带与百度接口一致的 Cookie / UA / Referer。 */
    fun downloadHeaders(
        forStreaming: Boolean = false,
        userAgentOverride: String? = null,
    ): Map<String, String> = buildMap {
        credentialProvider()?.takeIf { it.isValid }?.let { put("Cookie", it.toCookieHeader()) }
        val ua = when {
            !userAgentOverride.isNullOrBlank() -> userAgentOverride
            forStreaming -> BaiduConfig.USER_AGENT
            else -> BaiduConfig.DOWNLOAD_USER_AGENT
        }
        put("User-Agent", ua)
        put("Referer", if (forStreaming) BaiduConfig.REFERER else BaiduConfig.DLINK_REFERER)
    }

    fun isBaiduUrl(url: String): Boolean {
        val host = url.trim().toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return BAIDU_DOMAINS.any { domain -> host == domain || host.endsWith(".$domain") }
    }

    suspend fun ensureBdsToken(
        forceRefresh: Boolean = false,
        credentialOverride: BaiduCredential? = null,
    ): String {
        val cred = credentialOverride ?: credentialProvider()
            ?: throw AuthExpiredException("请先登录百度网盘")
        val owner = cred.bduss
        val isActiveCred = credentialOverride == null || credentialOverride.bduss == credentialProvider()?.bduss
        if (!forceRefresh) {
            cachedBds?.takeIf { it.first == owner && it.second.isNotBlank() }?.let { return it.second }
        }
        return bdsTokenMutex.withLock {
            if (!forceRefresh) {
                cachedBds?.takeIf { it.first == owner && it.second.isNotBlank() }?.let { return@withLock it.second }
            }
            val tokenFromVar = try {
                val resp = getJson(
                    url = BaiduConfig.API_TEMPLATE_VAR,
                    query = mapOf(
                        "fields" to """["bdstoken","uk","username","photo"]""",
                        "web" to "1",
                        "app_id" to BaiduConfig.APP_ID,
                        "clienttype" to "0",
                    ),
                    credentialOverride = cred,
                    checkErrno = true,
                )
                val result = resp["result"] as? JsonObject ?: resp
                JsonDeep.findString(result, listOf("bdstoken")).orEmpty()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (_: Exception) {
                ""
            }
            val resolved = tokenFromVar.ifBlank {
                try {
                    val html = getRaw(
                        url = BaiduConfig.API_DISK_HOME,
                        credentialOverride = cred,
                    )
                    extractBdsTokenFromHtml(html)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (expired: AuthExpiredException) {
                    throw expired
                } catch (_: Exception) {
                    ""
                }
            }
            if (resolved.isNotBlank() && isActiveCred) {
                cachedBds = owner to resolved
            }
            resolved
        }
    }

    suspend fun getJson(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = BaiduConfig.REFERER,
        origin: String = BaiduConfig.ORIGIN,
        userAgent: String = BaiduConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: BaiduCredential? = null,
        extraCookies: Map<String, String> = emptyMap(),
        checkErrno: Boolean = true,
        longPoll: Boolean = false,
    ): JsonObject = withContext(Dispatchers.IO) {
        val fullUrl = appendQuery(url, query)
        val raw = execute(
            builder = Request.Builder().url(fullUrl).get(),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
            extraCookies = extraCookies,
            longPoll = longPoll,
        )
        parseAndCheck(
            raw.body,
            checkErrno = checkErrno,
            authenticated = authenticated && credentialOverride == null,
            failedCookie = raw.usedCookie,
        )
    }

    suspend fun postForm(
        url: String,
        form: List<Pair<String, String>> = emptyList(),
        query: Map<String, String> = emptyMap(),
        referer: String = BaiduConfig.REFERER,
        origin: String = BaiduConfig.ORIGIN,
        userAgent: String = BaiduConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: BaiduCredential? = null,
        extraCookies: Map<String, String> = emptyMap(),
        checkErrno: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        val fullUrl = appendQuery(url, query)
        val body = FormBody.Builder().apply {
            form.forEach { (k, v) -> add(k, v) }
        }.build()
        val raw = execute(
            builder = Request.Builder().url(fullUrl).post(body),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
            extraCookies = extraCookies,
        )
        parseAndCheck(
            raw.body,
            checkErrno = checkErrno,
            authenticated = authenticated && credentialOverride == null,
            failedCookie = raw.usedCookie,
        )
    }

    suspend fun getRaw(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = BaiduConfig.REFERER,
        origin: String = BaiduConfig.ORIGIN,
        userAgent: String = BaiduConfig.USER_AGENT,
        authenticated: Boolean = true,
        credentialOverride: BaiduCredential? = null,
        extraCookies: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        execute(
            builder = Request.Builder().url(appendQuery(url, query)).get(),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
            extraCookies = extraCookies,
        ).body
    }

    suspend fun getRawWithHeaders(
        url: String,
        query: Map<String, String> = emptyMap(),
        referer: String = BaiduConfig.REFERER,
        origin: String = BaiduConfig.ORIGIN,
        userAgent: String = BaiduConfig.USER_AGENT,
        authenticated: Boolean = false,
        credentialOverride: BaiduCredential? = null,
        extraCookies: Map<String, String> = emptyMap(),
        followRedirects: Boolean = true,
        allowNon2xx: Boolean = !followRedirects,
    ): BaiduRawResponse = withContext(Dispatchers.IO) {
        execute(
            builder = Request.Builder().url(appendQuery(url, query)).get(),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            authenticated = authenticated,
            credentialOverride = credentialOverride,
            extraCookies = extraCookies,
            followRedirects = followRedirects,
            allowNon2xx = allowNon2xx,
        )
    }

    private suspend fun execute(
        builder: Request.Builder,
        referer: String,
        origin: String,
        userAgent: String,
        authenticated: Boolean,
        credentialOverride: BaiduCredential?,
        extraCookies: Map<String, String>,
        longPoll: Boolean = false,
        followRedirects: Boolean = true,
        allowNon2xx: Boolean = false,
    ): BaiduRawResponse {
        val cred = credentialOverride ?: credentialProvider()
        if (authenticated && (cred == null || !cred.isValid)) {
            throw AuthExpiredException("请先登录百度网盘")
        }
        if (!longPoll) paceRequest()
        builder
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        if (origin.isNotBlank()) builder.header("Origin", origin)
        val cookieHeader = when {
            cred != null && cred.isValid -> cred.toCookieHeader(extraCookies)
            extraCookies.isNotEmpty() -> extraCookies.entries
                .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .joinToString("; ") { "${it.key}=${it.value}" }
            else -> ""
        }
        if (cookieHeader.isNotBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        val activeClient = when {
            longPoll -> longPollClient
            !followRedirects -> noRedirectClient
            else -> Http.client
        }
        val usedCookie = if (authenticated && credentialOverride == null) cred?.toCookieHeader().orEmpty() else ""
        val response = CancellableHttp.use(activeClient.newCall(builder.build())) { res, _ ->
            val bodyText = res.body?.byteStream()?.use { BoundedInput.read(it, 16L * 1024 * 1024) }
                ?.toString(Charsets.UTF_8).orEmpty()
            BaiduRawResponse(
                statusCode = res.code,
                body = bodyText,
                setCookies = res.headers("Set-Cookie"),
                location = res.header("Location").orEmpty(),
                usedCookie = usedCookie,
            )
        }
        if (!allowNon2xx) {
            if (response.statusCode == 401 || response.statusCode == 403) {
                if (authenticated && credentialOverride == null && response.statusCode == 401) {
                    clearCachedBdsToken()
                    onSessionExpired?.invoke(usedCookie)
                    throw AuthExpiredException("百度网盘登录已失效，请重新登录")
                }
                throw ApiException("百度网盘请求被拒绝（HTTP ${response.statusCode}）", code = response.statusCode)
            }
            if (response.statusCode !in 200..299) {
                throw ApiException("百度网盘请求失败（HTTP ${response.statusCode}）", code = response.statusCode)
            }
        }
        return response
    }

    private suspend fun paceRequest() {
        rateMutex.withLock {
            val now = System.currentTimeMillis()
            val gap = now - lastRequestAtMs
            if (gap in 0 until BaiduConfig.MIN_REQUEST_INTERVAL_MS) {
                delay(BaiduConfig.MIN_REQUEST_INTERVAL_MS - gap)
            }
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private suspend fun parseAndCheck(
        raw: String,
        checkErrno: Boolean,
        authenticated: Boolean,
        failedCookie: String = "",
    ): JsonObject {
        val trimmed = stripJsonp(raw)
        if (trimmed.isEmpty()) throw ApiException("百度网盘返回空响应")
        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: throw ApiException("百度网盘返回格式无法解析")
        if (!checkErrno) return obj

        val errno = (obj["errno"] as? JsonPrimitive)?.intOrNull
            ?: (obj["error_code"] as? JsonPrimitive)?.intOrNull
        if (errno != null && errno != 0) {
            val serverMsg = (obj["errmsg"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["error_msg"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["show_msg"] as? JsonPrimitive)?.contentOrNull
                ?: ""
            if (authenticated && errno in EXPIRED_ERRNOS) {
                clearCachedBdsToken()
                onSessionExpired?.invoke(failedCookie)
                throw AuthExpiredException(serverMsg.ifBlank { "百度网盘登录已失效，请重新登录" })
            }
            throw ApiException(friendlyError(errno, serverMsg), code = errno)
        }
        return obj
    }

    private fun appendQuery(url: String, query: Map<String, String>): String {
        if (query.isEmpty()) return url
        val encoded = query.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8").replace("+", "%20")}"
        }
        val sep = if (url.contains('?')) '&' else '?'
        return "$url$sep$encoded"
    }

    internal companion object {
        internal val BAIDU_DOMAINS = listOf(
            "baidupcs.com",
            "pan.baidu.com",
            "pcs.baidu.com",
            "yun.baidu.com",
        )
        // Cookie 网页接口下 110/111 为业务限流或任务冲突错误，仅 -6 表示会话失效。
        private val EXPIRED_ERRNOS = setOf(-6)
        private val BDSTOKEN_REGEX = Regex("""["']bdstoken["']\s*[:=]\s*["']([A-Za-z0-9]{16,64})["']""")

        internal fun stripJsonp(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.startsWith('{') && trimmed.endsWith('}')) return trimmed
            val open = trimmed.indexOf('(')
            val close = trimmed.lastIndexOf(')')
            if (open > 0 && close > open) {
                val inner = trimmed.substring(open + 1, close).trim()
                if (inner.startsWith('{') && inner.endsWith('}')) return inner
            }
            return trimmed
        }

        internal fun extractBdsTokenFromHtml(html: String): String =
            BDSTOKEN_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()

        internal fun parseCookiesFromSetCookieHeaders(headers: List<String>): Map<String, String> {
            val result = linkedMapOf<String, String>()
            headers.forEach { header ->
                val pair = header.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq > 0 && eq < pair.lastIndex) {
                    val name = pair.substring(0, eq).trim().uppercase()
                    val value = pair.substring(eq + 1).trim()
                    if (value.isNotEmpty() && !value.equals("deleted", ignoreCase = true)) {
                        result[name] = value
                    }
                }
            }
            return result
        }

        internal fun friendlyError(errno: Int, serverMsg: String): String = when (errno) {
            -6 -> "百度网盘登录已失效，请重新登录"
            110 -> serverMsg.ifBlank { "操作过于频繁或分享次数超限，请稍后再试" }
            111 -> serverMsg.ifBlank { "当前存在未完成任务或转存受限，请稍后重试" }
            -7 -> "文件名或路径包含不支持的特殊字符"
            -8 -> "目标位置已存在同名文件或文件夹"
            -9 -> "文件或目录不存在"
            -12 -> "提取码错误，请核对后重试"
            -62 -> "操作过于频繁或触发验证，请稍后再试"
            2 -> serverMsg.ifBlank { "百度网盘参数无效，请重试" }
            4 -> "当前未通过提取码校验或无权访问该分享"
            12 -> "批量转存超出百度网盘单次数量限制，请分批勾选转存"
            105 -> "分享链接不存在或已失效"
            115 -> "该文件因百度网盘限制暂不允许分享"
            132 -> "触发百度网盘安全风控，请稍后再试或在官方客户端完成该操作"
            31024 -> "无权访问该百度网盘文件"
            31066 -> "文件不存在或已被删除"
            else -> serverMsg.ifBlank { "百度网盘请求失败（错误码 $errno）" }
        }
    }
}
