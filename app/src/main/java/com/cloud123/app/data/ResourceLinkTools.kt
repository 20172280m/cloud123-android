package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class SiteRequestCredentials(
    val cookie: String = "",
    val userAgent: String = "",
)

/** 站点返回人机验证 / Cloudflare / JS 挑战页时抛出，交由界面引导用户在内置可见网页中亲自验证。 */
class ResourceVerificationRequiredException(
    val siteName: String,
    val verifyUrl: String,
    message: String,
) : Exception(message)

data class ResourceSearchItem(
    val id: String,
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val magnet: String,
    val sizeText: String = "",
    val dateText: String = "",
    val seeders: Int = -1,
    val leechers: Int = -1,
    val detailUrl: String = "",
    val matchedKeyword: String = "",
    val fileCount: Int = -1,
)

/** 供播放、离线保存、跨网盘识别和插件共用的链接处理，不发起站点搜索。 */
object ResourceLinkTools {
    internal const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private val SIZE_PARSE_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*(TiB|GiB|MiB|KiB|TB|GB|MB|KB|B)", RegexOption.IGNORE_CASE)
    internal val HASH40_REGEX = Regex("([0-9a-fA-F]{40})")
    internal val BTIH_REGEX = Regex("btih:([0-9a-fA-F]{40}|[a-zA-Z2-7]{32})", RegexOption.IGNORE_CASE)
    internal val MAGNET_REGEX = Regex("magnet:\\?[^\"'\\s<>]+", RegexOption.IGNORE_CASE)
    /** 提取磁力链接中的 infohash（兼容 40 位十六进制与 32 位 Base32，如动漫花园）。 */
    fun extractInfoHash(magnet: String): String? {
        val match = BTIH_REGEX.find(magnet)?.groupValues?.getOrNull(1) ?: return null
        return match.uppercase(Locale.ROOT)
    }

    /** 将 `1.83 GB` / `70.2 GiB` / `965.3 MB` 等大小文本换算为字节数，失败返回 -1。 */
    fun parseSizeBytes(raw: String): Long {
        val m = SIZE_PARSE_REGEX.find(raw.trim()) ?: return -1L
        val value = m.groupValues[1].toDoubleOrNull() ?: return -1L
        if (!value.isFinite() || value < 0.0) return -1L
        val factor = when (m.groupValues[2].uppercase(Locale.ROOT)) {
            "B" -> 1.0
            "KB", "KIB" -> 1024.0
            "MB", "MIB" -> 1024.0 * 1024.0
            "GB", "GIB" -> 1024.0 * 1024.0 * 1024.0
            "TB", "TIB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> return -1L
        }
        return (value * factor).toLong()
    }

    /** 若列表页只有详情页链接（未直接内联 magnet），打开详情页提取磁力链接。 */
    suspend fun resolveMagnetIfNeeded(
        item: ResourceSearchItem,
        client: OkHttpClient = AppGraph.http,
        credentials: SiteRequestCredentials? = null,
    ): String = withContext(Dispatchers.IO) {
        if (item.magnet.startsWith("magnet:", ignoreCase = true)) return@withContext item.magnet
        val detail = item.detailUrl.trim()
        require(detail.isNotEmpty()) { "该条目未提供磁力链接或详情页地址" }
        requireHttpUrl(detail)
        val effectiveCreds = credentials ?: run {
            val saved = runCatching { ResourceSourcePrefs.loadSiteVerification(detail) }.getOrNull()
            if (saved == null) SiteRequestCredentials()
            else SiteRequestCredentials(cookie = saved.cookie, userAgent = saved.userAgent)
        }
        val dummySource = ResourceSource(item.sourceId, item.sourceName, detail, ResourceSiteParser.GENERIC_HTML)
        val html = fetchText(dummySource, detail, client, effectiveCreds)
        val doc = Jsoup.parse(html, detail)
        val direct = doc.select("a[href^=magnet:]").firstOrNull()?.attr("href")?.trim()
        if (!direct.isNullOrBlank()) return@withContext direct
        val fromRegex = MAGNET_REGEX.find(html)?.value?.replace("&amp;", "&")?.trim()
        if (!fromRegex.isNullOrBlank()) return@withContext fromRegex
        val hash = HASH40_REGEX.find(detail)?.groupValues?.getOrNull(1)
        if (!hash.isNullOrBlank()) return@withContext buildMagnet(hash, item.title)
        error("未在详情页提取到磁力链接，可尝试在浏览器中打开查看")
    }

    internal fun isRateLimitedResponse(body: String): Boolean {
        val lower = body.take(2_000).lowercase(Locale.ROOT)
        return "too many requests" in lower && body.length < 4_000
    }

    internal suspend fun fetchText(
        source: ResourceSource,
        url: String,
        client: OkHttpClient,
        credentials: SiteRequestCredentials,
    ): String {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", credentials.userAgent.ifBlank { BROWSER_UA })
            .header("Accept", "text/html,application/xhtml+xml,application/xml,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        if (credentials.cookie.isNotBlank()) {
            reqBuilder.header("Cookie", credentials.cookie)
        }
        return CancellableHttp.use(client.newCall(reqBuilder.build())) { res, job ->
            val body = readBoundedBody(res, job)
            if (isAntiBotResponse(res.code, body)) {
                throw ResourceVerificationRequiredException(
                    siteName = source.name,
                    verifyUrl = url,
                    message = ANTI_BOT_MESSAGE,
                )
            }
            if (!res.isSuccessful) error("HTTP ${res.code}（可尝试更换镜像域名）")
            body
        }
    }

    internal fun readBoundedBody(res: okhttp3.Response, job: Job): String {
        val stream = res.body?.byteStream() ?: return ""
        return stream.use { input ->
            try {
                BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }
                    .toString(Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                error("响应内容超过 4 MB 上限，请尝试更换镜像域名或点击「浏览器」")
            }
        }
    }

    internal fun isAntiBotResponse(httpCode: Int, body: String): Boolean {
        val lower = body.take(8_000).lowercase(Locale.ROOT)
        val challengeMarker = "cf-browser-verification" in lower ||
            "challenges.cloudflare.com" in lower ||
            "just a moment..." in lower ||
            "__cf_chl_" in lower ||
            "verify you are human" in lower ||
            "hcaptcha" in lower ||
            "turnstile" in lower ||
            "recaptcha" in lower ||
            "ddos-guard" in lower ||
            "altcha" in lower ||
            "checking your browser" in lower ||
            "bot verification" in lower ||
            "安全验证" in lower ||
            "人机验证" in lower
        if ((httpCode == 403 || httpCode == 429 || httpCode == 503) && challengeMarker) return true
        if ("just a moment..." in lower && "cloudflare" in lower) return true
        // BtSow 等站点的 200 JS 挑战跳转壳页（<title>Loading...</title> + window.location.replace('...?ch=1&js=...')）
        val isJsRedirectGate = "<title>loading...</title>" in lower &&
            "window.location.replace(" in lower &&
            ("ch=1&js=" in lower || "?ch=1" in lower || "&js=eyj" in lower)
        return isJsRedirectGate
    }

    internal fun isGeoBlockedResponse(body: String): Boolean {
        val lower = body.take(12_000).lowercase(Locale.ROOT)
        return ("due to copyright restrictions" in lower && "prohibited in the country" in lower) ||
            ("由於版權限制" in lower && ("禁止" in lower || "所在國家" in lower)) ||
            ("由于版权限制" in lower && ("禁止" in lower || "所在国家" in lower))
    }

    internal fun buildMagnet(hash: String, name: String): String {
        val clean = hash.trim().uppercase(Locale.ROOT)
        return if (name.isBlank()) "magnet:?xt=urn:btih:$clean"
        else "magnet:?xt=urn:btih:$clean&dn=${URLEncoder.encode(name.trim(), Charsets.UTF_8.name())}"
    }

    internal fun requireHttpUrl(url: String) {
        val scheme = runCatching { URI(url).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        require(scheme == "http" || scheme == "https") { "站点地址仅支持 http:// 或 https://" }
    }

    internal const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
    internal const val ANTI_BOT_MESSAGE = "该站点需要人工验证，请点击「去网页验证」在内置网页完成后自动重试"
    internal const val GEO_BLOCKED_MESSAGE = "由于版权限制，当前网络出口地区禁止访问，请切换到非日本节点后重试"
}
