package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.OnlineSubtitleConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SubhdProbeStatus(val label: String) {
    OK("可用"),
    RATE_LIMITED("限流"),
    CHALLENGE_OR_BLOCKED("受限"),
    TIMEOUT("超时"),
    NETWORK_ERROR("不可达"),
}

data class SubhdDomainProbe(
    val domain: String,
    val status: SubhdProbeStatus,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val message: String = "",
)

enum class SubhdNetworkSummaryKind {
    ALL_OK,
    PARTIAL_OK,
    ALL_FAILED,
}

data class SubhdNetworkReport(
    val currentDomain: String,
    val results: List<SubhdDomainProbe>,
    val summaryKind: SubhdNetworkSummaryKind,
    val recommendedDomain: String? = null,
    val headline: String,
    val advice: String,
)

/**
 * SubHD 在线字幕服务：
 * - 搜索直接解析公开 HTML 搜索页（支持 subhd.me / subhdtw.com / subhd.one 三域名切换）；
 * - 提供「测试 SubHD 网络」并发探测三域名连通性、延迟与是否限流/受限；
 * - 下载不绕过站点的「人机验证」，由用户在内置可见 WebView 中触发下载后自动保存会话 Cookie 并解析/挂载字幕包。
 */
object SubhdSubtitleService {
    val DEFAULT_DOMAINS: List<String> = OnlineSubtitleConfig.SUBHD_DOMAINS
    const val DEFAULT_DOMAIN: String = OnlineSubtitleConfig.DEFAULT_SUBHD_DOMAIN
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val MAX_HTML_BYTES = 2 * 1024 * 1024
    private const val MAX_DOWNLOAD_BYTES = 15 * 1024 * 1024
    private const val MAX_RESULTS = 20
    private const val MAX_REDIRECTS = 6

    private val CARD_SPLIT_REGEX = Regex("""<div class="pt-3 pe-3 pb-2\b""")
    private val SID_REGEX = Regex("""href\s*=\s*['"]/a/([A-Za-z0-9]+)['"]""")
    private val CN_TITLE_REGEX = Regex("""<div class="float-start f16 fw-bold">\s*<a[^>]*href\s*=\s*['"]/a/[A-Za-z0-9]+['"][^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val RELEASE_TITLE_REGEX = Regex("""<div class="view-text text-secondary">\s*<a[^>]*href\s*=\s*['"]/a/[A-Za-z0-9]+['"][^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG_BLOCK_REGEX = Regex("""<div class="text-truncate py-2 f11">(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val SPAN_REGEX = Regex("""<span[^>]*>(.*?)</span>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val DOWNLOAD_COUNT_REGEX = Regex("""bi-download[\s\S]*?</svg>\s*<span[^>]*>\s*([0-9][0-9.,kKmMwW]*)\s*</span>""", RegexOption.IGNORE_CASE)
    private val AUTHOR_REGEX = Regex("""(?:发布人|發布人)\s*<a[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val CONTENT_DISPOSITION_UTF8 = Regex("""filename\*\s*=\s*UTF-8''([^;\s]+)""", RegexOption.IGNORE_CASE)
    private val CONTENT_DISPOSITION_PLAIN = Regex("""filename\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)

    fun normalizeDomain(raw: String?): String {
        val clean = raw.orEmpty()
            .trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .trim()
            .lowercase(Locale.ROOT)
        return clean.takeIf { it in DEFAULT_DOMAINS } ?: DEFAULT_DOMAIN
    }

    fun isAllowedSubhdHost(host: String?): Boolean {
        val clean = host.orEmpty().trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return false
        return DEFAULT_DOMAINS.any { clean == it || clean.endsWith(".$it") } ||
            clean == "subhd.tv" || clean.endsWith(".subhd.tv")
    }

    fun searchUrl(query: String, domain: String = DEFAULT_DOMAIN): String {
        val cleanDomain = normalizeDomain(domain)
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name()).replace("+", "%20")
        return "https://$cleanDomain/search/$encoded"
    }

    fun detailUrl(sid: String, domain: String = DEFAULT_DOMAIN): String {
        val cleanDomain = normalizeDomain(domain)
        val cleanSid = sid.trim().filter { it.isLetterOrDigit() }
        return "https://$cleanDomain/a/$cleanSid"
    }

    /** 并发探测三个 SubHD 域名连通性、延迟与限流/验证状态。 */
    suspend fun probeDomains(
        currentDomain: String = DEFAULT_DOMAIN,
        domains: List<String> = DEFAULT_DOMAINS,
        savedCookie: String = "",
        baseUrlOverride: (String) -> String = { "https://$it/" },
        client: OkHttpClient = AppGraph.http,
    ): SubhdNetworkReport = withContext(Dispatchers.IO) {
        val active = normalizeDomain(currentDomain)
        val probeClient = client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val results = coroutineScope {
            domains.map { domain ->
                async {
                    probeSingleDomain(
                        domain = domain,
                        url = baseUrlOverride(domain),
                        cookie = if (domain.equals(active, ignoreCase = true)) savedCookie else "",
                        client = probeClient,
                    )
                }
            }.awaitAll()
        }
        summarizeNetworkReport(active, results)
    }

    private suspend fun probeSingleDomain(
        domain: String,
        url: String,
        cookie: String,
        client: OkHttpClient,
    ): SubhdDomainProbe {
        val started = System.nanoTime()
        return try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml")
            if (cookie.isNotBlank()) {
                reqBuilder.header("Cookie", cookie.trim())
            }
            CancellableHttp.use(client.newCall(reqBuilder.build())) { res, _ ->
                val latencyMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
                val code = res.code
                val snippet = runCatching {
                    val stream = res.body?.byteStream() ?: return@runCatching ""
                    val buf = ByteArray(4096)
                    val read = stream.read(buf)
                    if (read <= 0) "" else String(buf, 0, read, Charsets.UTF_8)
                }.getOrDefault("")
                when {
                    code == 429 -> SubhdDomainProbe(
                        domain = domain,
                        status = SubhdProbeStatus.RATE_LIMITED,
                        httpCode = code,
                        latencyMs = latencyMs,
                        message = "请求过频被限流（HTTP 429）",
                    )
                    code == 403 || code == 503 || isChallengeHtml(snippet) -> SubhdDomainProbe(
                        domain = domain,
                        status = SubhdProbeStatus.CHALLENGE_OR_BLOCKED,
                        httpCode = code,
                        latencyMs = latencyMs,
                        message = "触发人机验证或拦截（HTTP $code）",
                    )
                    code in 200..299 -> SubhdDomainProbe(
                        domain = domain,
                        status = SubhdProbeStatus.OK,
                        httpCode = code,
                        latencyMs = latencyMs,
                        message = "${latencyMs} ms",
                    )
                    else -> SubhdDomainProbe(
                        domain = domain,
                        status = SubhdProbeStatus.NETWORK_ERROR,
                        httpCode = code,
                        latencyMs = latencyMs,
                        message = "HTTP $code",
                    )
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: SocketTimeoutException) {
            val latencyMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            SubhdDomainProbe(
                domain = domain,
                status = SubhdProbeStatus.TIMEOUT,
                latencyMs = latencyMs,
                message = "连接超时",
            )
        } catch (err: Exception) {
            val latencyMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            SubhdDomainProbe(
                domain = domain,
                status = SubhdProbeStatus.NETWORK_ERROR,
                latencyMs = latencyMs,
                message = err.message?.take(40).orEmpty().ifBlank { "网络不可达" },
            )
        }
    }

    internal fun summarizeNetworkReport(
        currentDomain: String,
        results: List<SubhdDomainProbe>,
    ): SubhdNetworkReport {
        val okList = results.filter { it.status == SubhdProbeStatus.OK }.sortedBy { it.latencyMs }
        val total = results.size
        val currentProbe = results.firstOrNull { it.domain.equals(currentDomain, ignoreCase = true) }
        val anyRateLimited = results.any { it.status == SubhdProbeStatus.RATE_LIMITED }
        val anyChallenged = results.any { it.status == SubhdProbeStatus.CHALLENGE_OR_BLOCKED }
        val recommended = okList.firstOrNull()?.domain

        return when {
            okList.size == total && total > 0 -> {
                val advice = if (recommended != null && !recommended.equals(currentDomain, ignoreCase = true) &&
                    currentProbe != null && currentProbe.latencyMs - okList.first().latencyMs > 300L
                ) {
                    "全部域名正常，${recommended} 响应最快（${okList.first().latencyMs} ms），可按需切换。"
                } else {
                    "三个域名均可正常连接；如遇下载验证，可点「验证并保存」在内置页面完成。"
                }
                SubhdNetworkReport(
                    currentDomain = currentDomain,
                    results = results,
                    summaryKind = SubhdNetworkSummaryKind.ALL_OK,
                    recommendedDomain = recommended,
                    headline = "全部可用（${okList.size}/$total）",
                    advice = advice,
                )
            }
            okList.isNotEmpty() -> {
                val advice = when {
                    currentProbe == null || currentProbe.status != SubhdProbeStatus.OK ->
                        "当前域名 $currentDomain 不可用，建议切换至 ${okList.first().domain}；若开启了代理，建议将 SubHD 纳入直连。"
                    anyRateLimited ->
                        "部分域名被限流（HTTP 429），当前域名 $currentDomain 仍可用，请稍候降低搜索频率。"
                    else ->
                        "部分域名连接异常，当前域名 $currentDomain 仍可正常使用。"
                }
                SubhdNetworkReport(
                    currentDomain = currentDomain,
                    results = results,
                    summaryKind = SubhdNetworkSummaryKind.PARTIAL_OK,
                    recommendedDomain = recommended,
                    headline = "部分可用（${okList.size}/$total）",
                    advice = advice,
                )
            }
            else -> {
                val advice = when {
                    anyRateLimited -> "三个域名均提示限流（HTTP 429），请等待片刻后再试，并检查是否共享出口 IP。"
                    anyChallenged -> "三个域名均触发人机验证或拦截，请点「验证并保存」在内置页面手动通过验证，或将 SubHD 设为直连。"
                    else -> "全部域名均无法连接。建议检查网络状态；若使用代理/VPN，请尝试将 subhd.me / subhdtw.com / subhd.one 加入直连规则。"
                }
                SubhdNetworkReport(
                    currentDomain = currentDomain,
                    results = results,
                    summaryKind = SubhdNetworkSummaryKind.ALL_FAILED,
                    recommendedDomain = null,
                    headline = "全部连不上（0/$total）",
                    advice = advice,
                )
            }
        }
    }

    /** 检索 SubHD 公开搜索页 HTML。 */
    suspend fun search(
        query: String,
        domain: String = DEFAULT_DOMAIN,
        cookie: String = "",
        searchUrlOverride: String? = null,
        client: OkHttpClient = AppGraph.http,
    ): List<OnlineSubtitleCandidate> = withContext(Dispatchers.IO) {
        val cleanDomain = normalizeDomain(domain)
        val url = searchUrlOverride ?: searchUrl(query, cleanDomain)
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", "https://$cleanDomain/")
            .header("Accept", "text/html,application/xhtml+xml")
        if (cookie.isNotBlank()) {
            reqBuilder.header("Cookie", cookie.trim())
        }
        CancellableHttp.use(client.newCall(reqBuilder.build())) { res, _ ->
            when (res.code) {
                429 -> error("触发限流（HTTP 429），请在在线字幕设置中换域名或稍后重试")
                403, 503 -> error("触发验证或拦截（HTTP ${res.code}），请在在线字幕设置中换域名或完成验证")
                !in 200..299 -> error("HTTP ${res.code}")
            }
            val html = String(readBounded(res.body?.byteStream(), MAX_HTML_BYTES), Charsets.UTF_8)
            if (isChallengeHtml(html)) {
                error("当前域名触发人机验证，请在「播放设置 → 在线字幕搜索」完成验证或切换域名")
            }
            parseSearchHtml(html, cleanDomain)
        }
    }

    /** 解析 SubHD 搜索页 HTML 卡片（兼容简/繁体站域名）。 */
    internal fun parseSearchHtml(
        html: String,
        domain: String = DEFAULT_DOMAIN,
    ): List<OnlineSubtitleCandidate> {
        val cleanDomain = normalizeDomain(domain)
        val chunks = html.split(CARD_SPLIT_REGEX)
        if (chunks.size <= 1) return emptyList()
        val seenSids = HashSet<String>()
        val out = mutableListOf<OnlineSubtitleCandidate>()

        for (i in 1 until chunks.size) {
            val block = chunks[i]
            val sid = SID_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (sid.isEmpty() || !seenSids.add(sid)) continue

            val cnTitle = CN_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml).orEmpty()
            val releaseTitle = RELEASE_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml).orEmpty()
            val title = when {
                releaseTitle.isNotBlank() && cnTitle.isNotBlank() && !releaseTitle.contains(cnTitle, ignoreCase = true) ->
                    "$cnTitle · $releaseTitle"
                releaseTitle.isNotBlank() -> releaseTitle
                cnTitle.isNotBlank() -> cnTitle
                else -> "SubHD #$sid"
            }

            val tagHtml = TAG_BLOCK_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()
            val spans = SPAN_REGEX.findAll(tagHtml).map { stripHtml(it.groupValues[1]) }.filter { it.isNotEmpty() }.toList()
            val format = spans.firstNotNullOfOrNull { OnlineSubtitleService.extractFormat(it) }
                ?: OnlineSubtitleService.extractFormat(releaseTitle)
                ?: "srt"
            val langTokens = spans.mapNotNull { normalizeTagLanguage(it) }.distinct()
            val language = langTokens.joinToString("/").ifBlank { "未知语言" }

            val dlCount = DOWNLOAD_COUNT_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val author = AUTHOR_REGEX.find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml).orEmpty()
            val detailText = buildList {
                if (dlCount.isNotEmpty()) add("下载 $dlCount")
                if (author.isNotEmpty()) add(author)
            }.joinToString(" · ")

            out += OnlineSubtitleCandidate(
                id = "subhd:$sid",
                source = OnlineSubtitleSource.SUBHD,
                title = title,
                format = format,
                language = language,
                isHashMatch = false,
                detailText = detailText,
                downloadUrl = "https://$cleanDomain/a/$sid",
                subhdId = sid,
            )
            if (out.size >= MAX_RESULTS) break
        }
        return out
    }

    /** 在用户在可见 WebView 中触发下载后，携带当前浏览器会话 Cookie 拉取真实字幕文件或压缩包。 */
    suspend fun downloadFromUrl(
        downloadUrl: String,
        refererUrl: String,
        fallbackTitle: String,
        fallbackFormat: String,
        cookie: String = "",
        userAgent: String = BROWSER_UA,
        contentDisposition: String? = null,
        client: OkHttpClient = AppGraph.http,
    ): OnlineSubtitleDownloadResult = withContext(Dispatchers.IO) {
        val noRedirectClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        var currentUrl = downloadUrl
        var finalBytes: ByteArray? = null
        var finalContentType: String? = null
        var finalDisposition: String? = contentDisposition
        var finalUrl = downloadUrl

        repeat(MAX_REDIRECTS) {
            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("Connection", "close")
                .header("User-Agent", userAgent.ifBlank { BROWSER_UA })
                .header("Referer", refererUrl)
            if (cookie.isNotBlank() && isAllowedSubhdHost(runCatching { URI(currentUrl).host }.getOrNull())) {
                reqBuilder.header("Cookie", cookie.trim())
            }
            val step = CancellableHttp.use(noRedirectClient.newCall(reqBuilder.build())) { res, _ ->
                if (res.code in setOf(301, 302, 303, 307, 308)) {
                    val loc = res.header("Location")?.trim() ?: error("下载重定向缺少 Location")
                    URI(currentUrl).resolve(loc).toString() to null
                } else {
                    if (!res.isSuccessful) error("下载 SubHD 字幕失败（HTTP ${res.code}）")
                    val bytes = readBounded(res.body?.byteStream(), MAX_DOWNLOAD_BYTES)
                    null to Triple(bytes, res.header("Content-Type"), res.header("Content-Disposition"))
                }
            }
            val nextUrl = step.first
            if (nextUrl != null) {
                currentUrl = nextUrl
                finalUrl = nextUrl
            } else {
                val payload = step.second ?: error("未收到字幕文件内容")
                finalBytes = payload.first
                finalContentType = payload.second
                if (!payload.third.isNullOrBlank()) finalDisposition = payload.third
                return@repeat
            }
        }

        val bytes = finalBytes ?: error("下载 SubHD 字幕重定向次数过多")
        val remoteFileName = extractFilenameFromDisposition(finalDisposition)
            ?: extractFilenameFromUrl(finalUrl)
            ?: fallbackTitle
        OnlineSubtitleService.parseDownloadedPayload(
            payload = bytes,
            remoteFileName = remoteFileName,
            fallbackTitle = fallbackTitle,
            fallbackFormat = fallbackFormat,
            contentType = finalContentType,
        )
    }

    internal fun extractFilenameFromDisposition(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        CONTENT_DISPOSITION_UTF8.find(disposition)?.groupValues?.getOrNull(1)?.let { encoded ->
            return runCatching { URLDecoder.decode(encoded, Charsets.UTF_8.name()) }.getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
        val m = CONTENT_DISPOSITION_PLAIN.find(disposition) ?: return null
        return (m.groupValues[1].ifBlank { m.groupValues[2] }).trim().takeIf { it.isNotEmpty() }
    }

    private fun extractFilenameFromUrl(url: String): String? = runCatching {
        val path = URI(url).path.orEmpty()
        val last = path.substringAfterLast('/').trim()
        URLDecoder.decode(last, Charsets.UTF_8.name()).takeIf { it.contains('.') }
    }.getOrNull()

    private fun isChallengeHtml(sample: String): Boolean {
        val lower = sample.lowercase(Locale.ROOT)
        return lower.contains("<title>just a moment") ||
            lower.contains("cf-browser-verification") ||
            lower.contains("challenge-platform")
    }

    private fun normalizeTagLanguage(tag: String): String? = when (tag) {
        "双语", "雙語" -> "双语"
        "简体", "簡體" -> "简体"
        "繁体", "繁體" -> "繁体"
        "英语", "英語", "英文" -> "英文"
        "日语", "日語", "日文" -> "日文"
        "韩语", "韓語", "韩文", "韓文" -> "韩文"
        "中字", "中文" -> "中文"
        else -> null
    }

    private fun stripHtml(raw: String): String {
        val noTags = HTML_TAG_REGEX.replace(raw, " ")
        val decoded = noTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&#x2F;", "/")
        return WHITESPACE_REGEX.replace(decoded, " ").trim()
    }

    private fun readBounded(input: java.io.InputStream?, maxBytes: Int): ByteArray {
        val stream = input ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use {
            while (true) {
                val read = it.read(buf)
                if (read <= 0) break
                if (out.size() + read > maxBytes) error("响应体积超过限制（${maxBytes / 1024 / 1024} MB）")
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }
}
