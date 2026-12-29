package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.core.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

enum class ResourceSortMode(val id: String, val label: String) {
    DEFAULT("default", "默认排序"),
    SIZE_DESC("size_desc", "文件大小"),
    FILE_COUNT_DESC("files_desc", "文件数量"),
    DATE_DESC("date_desc", "收录时间"),
    SEEDERS_DESC("seeders_desc", "做种数量"),
}

enum class ResourceTimeFilter(val id: String, val label: String, val maxAgeMs: Long) {
    ALL("all", "不限时间", -1L),
    DAY_1("1d", "近 1 天", 1L * 86_400_000L),
    DAY_7("7d", "近 7 天", 7L * 86_400_000L),
    DAY_30("30d", "近 30 天", 30L * 86_400_000L),
    DAY_365("365d", "近 1 年", 365L * 86_400_000L),
}

enum class ResourceSizeFilter(val id: String, val label: String, val minBytes: Long = -1L, val maxBytes: Long = -1L) {
    ALL("all", "不限大小"),
    UNDER_500M("lt_500m", "< 500 MB", maxBytes = 500L * 1024 * 1024),
    UNDER_1G("lt_1g", "< 1 GB", maxBytes = 1024L * 1024 * 1024),
    GE_500M("ge_500m", "≥ 500 MB", minBytes = 500L * 1024 * 1024),
    GE_1G("ge_1g", "≥ 1 GB", minBytes = 1024L * 1024 * 1024),
    GE_2G("ge_2g", "≥ 2 GB", minBytes = 2L * 1024 * 1024 * 1024),
    GE_5G("ge_5g", "≥ 5 GB", minBytes = 5L * 1024 * 1024 * 1024),
    GE_10G("ge_10g", "≥ 10 GB", minBytes = 10L * 1024 * 1024 * 1024),
    GE_20G("ge_20g", "≥ 20 GB", minBytes = 20L * 1024 * 1024 * 1024),
}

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

data class ResourceSearchResult(
    val items: List<ResourceSearchItem>,
    val page: Int,
    val hasNext: Boolean,
    val pageUrl: String,
    val warning: String = "",
)

data class BatchSiteStatus(
    val source: ResourceSource,
    val keyword: String,
    val count: Int = 0,
    val page: Int = 1,
    val hasNext: Boolean = false,
    val warning: String = "",
    val error: String = "",
    val needsVerification: Boolean = false,
    val verifyUrl: String = "",
    val pageUrl: String = "",
)

data class ResourceBatchSearchResult(
    val items: List<ResourceSearchItem>,
    val statuses: List<BatchSiteStatus>,
    val hasNext: Boolean,
)

/**
 * 在线资源库多站检索与解析引擎（使用项目内置 OkHttp + jsoup + JDK XML）：
 * - 动漫花园与 Nyaa 优先使用支持真实翻页的 HTML 列表（RSS 仅作兼容兜底）；
 * - 磁力猫适配现行 `/search-{q}-0-0-{page}.html` 路径并剥离分类角标；
 * - 萌番组使用 API v2（支持 `page < page_count` 真实翻页，RSS 兜底）；
 * - 遇到 Cloudflare / CAPTCHA / BtSow JS 验证壳页时不做任何绕过，抛出
 *   [ResourceVerificationRequiredException] 由界面引导用户在内置可见 WebView 中验证，
 *   验证后持久化该域名 Cookie + User-Agent 供后续请求复用。
 */
object ResourceSearchService {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    const val MAX_BATCH_KEYWORDS = 20

    private val SIZE_REGEX = Regex("(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
    private val SIZE_PARSE_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*(TiB|GiB|MiB|KiB|TB|GB|MB|KB|B)", RegexOption.IGNORE_CASE)
    private val FILE_COUNT_REGEX = Regex("文件数量\\s*[：:]\\s*(\\d+)")
    private val DATE_REGEX = Regex("(\\d{4}[-/]\\d{2}[-/]\\d{2}(?:\\s+\\d{2}:\\d{2}(?::\\d{2})?)?)")
    private val HASH40_REGEX = Regex("([0-9a-fA-F]{40})")
    private val BTIH_REGEX = Regex("btih:([0-9a-fA-F]{40}|[a-zA-Z2-7]{32})", RegexOption.IGNORE_CASE)
    private val MAGNET_REGEX = Regex("magnet:\\?[^\"'\\s<>]+", RegexOption.IGNORE_CASE)
    private val BATCH_SPLIT_REGEX = Regex("[\\r\\n,，;；]+")

    fun credentialsFor(source: ResourceSource): SiteRequestCredentials {
        val saved = runCatching { ResourceSourcePrefs.loadSiteVerification(source.baseUrl) }.getOrNull()
        return if (saved == null) SiteRequestCredentials()
        else SiteRequestCredentials(cookie = saved.cookie, userAgent = saved.userAgent)
    }

    /** 拆分多关键词批量输入，去重并限制最多 [maxKeywords] 个。 */
    fun splitBatchKeywords(raw: String, maxKeywords: Int = MAX_BATCH_KEYWORDS): List<String> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (part in raw.split(BATCH_SPLIT_REGEX)) {
            val clean = part.trim()
            if (clean.isEmpty()) continue
            if (seen.add(clean.lowercase(Locale.ROOT))) {
                result += clean
                if (result.size >= maxKeywords.coerceAtLeast(1)) break
            }
        }
        return result
    }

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

    /** 解析常见收录时间格式（`yyyy-MM-dd [HH:mm[:ss]]`、`yyyy/MM/dd ...`、RFC-2822 RSS 日期）。 */
    fun parseDateMillis(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty()) return -1L
        val normalized = clean.replace('/', '-')
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            if (normalized.length >= pattern.length) {
                val sample = normalized.take(pattern.length)
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.ROOT).apply {
                        isLenient = false
                        timeZone = TimeZone.getTimeZone("GMT+8")
                    }.parse(sample)?.time
                }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
        }
        return runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH).apply {
                isLenient = true
            }.parse(clean)?.time ?: -1L
        }.getOrDefault(-1L)
    }

    /** 统一在客户端执行时间筛选、大小筛选与排序，覆盖全部站点及跨站并发结果。 */
    fun applyFiltersAndSort(
        items: List<ResourceSearchItem>,
        sortMode: ResourceSortMode,
        sizeFilter: ResourceSizeFilter,
        timeFilter: ResourceTimeFilter,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ResourceSearchItem> {
        if (items.isEmpty()) return emptyList()
        val filtered = items.filter { item ->
            val sizeOk = if (sizeFilter == ResourceSizeFilter.ALL) {
                true
            } else {
                val bytes = parseSizeBytes(item.sizeText)
                when {
                    bytes < 0L -> false
                    sizeFilter.minBytes >= 0L && bytes < sizeFilter.minBytes -> false
                    sizeFilter.maxBytes >= 0L && bytes >= sizeFilter.maxBytes -> false
                    else -> true
                }
            }
            val timeOk = if (timeFilter == ResourceTimeFilter.ALL) {
                true
            } else {
                val ts = parseDateMillis(item.dateText)
                ts > 0L && (nowMs - ts) <= timeFilter.maxAgeMs
            }
            sizeOk && timeOk
        }
        return when (sortMode) {
            ResourceSortMode.DEFAULT -> filtered
            ResourceSortMode.SIZE_DESC -> filtered.sortedWith(
                compareByDescending<ResourceSearchItem> { parseSizeBytes(it.sizeText) >= 0L }
                    .thenByDescending { parseSizeBytes(it.sizeText) },
            )
            ResourceSortMode.FILE_COUNT_DESC -> filtered.sortedWith(
                compareByDescending<ResourceSearchItem> { it.fileCount >= 0 }
                    .thenByDescending { it.fileCount }
                    .thenByDescending { parseSizeBytes(it.sizeText) },
            )
            ResourceSortMode.DATE_DESC -> filtered.sortedWith(
                compareByDescending<ResourceSearchItem> { parseDateMillis(it.dateText) > 0L }
                    .thenByDescending { parseDateMillis(it.dateText) },
            )
            ResourceSortMode.SEEDERS_DESC -> filtered.sortedWith(
                compareByDescending<ResourceSearchItem> { it.seeders >= 0 }
                    .thenByDescending { it.seeders }
                    .thenByDescending { parseSizeBytes(it.sizeText) },
            )
        }
    }

    fun buildSearchUrl(source: ResourceSource, query: String, page: Int): String {
        val safePage = page.coerceAtLeast(1)
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val base = source.baseUrl.trim().trimEnd('/')
        if (source.searchUrlTemplate.isNotBlank()) {
            return source.searchUrlTemplate
                .replace("{q}", encoded)
                .replace("{query}", encoded)
                .replace("{page}", safePage.toString())
        }
        requireHttpUrl(base)
        return when (source.parser) {
            ResourceSiteParser.BTSOW_HTML -> "$base/search/$encoded/page/$safePage"
            ResourceSiteParser.DMHY_RSS -> "$base/topics/list/page/$safePage?keyword=$encoded"
            ResourceSiteParser.BANGUMI_MOE_API -> "$base/api/v2/torrent/search"
            ResourceSiteParser.NYAA_RSS -> "$base/?f=0&c=0_0&q=$encoded&p=$safePage"
            ResourceSiteParser.CILIMAO_HTML -> "$base/search-$encoded-0-0-$safePage.html"
            ResourceSiteParser.ZHONGZISOU_HTML -> "$base/list/$encoded/$safePage"
            ResourceSiteParser.HEIMACILI_HTML -> "$base/search?keyword=$encoded&page=$safePage"
            ResourceSiteParser.BTDIGG_HTML -> "$base/search?q=$encoded&p=${safePage - 1}&order=0"
            ResourceSiteParser.GENERIC_RSS -> "$base/?q=$encoded&page=$safePage"
            ResourceSiteParser.GENERIC_HTML -> "$base/search?q=$encoded&page=$safePage"
        }
    }

    fun buildBrowserPageUrl(source: ResourceSource, query: String, page: Int): String {
        val base = source.baseUrl.trim().trimEnd('/')
        return if (source.parser == ResourceSiteParser.BANGUMI_MOE_API && base.isNotBlank()) {
            "$base/search/title?q=${URLEncoder.encode(query.trim(), Charsets.UTF_8.name())}"
        } else {
            runCatching { buildSearchUrl(source, query, page) }.getOrDefault(base)
        }
    }

    suspend fun search(
        source: ResourceSource,
        query: String,
        page: Int = 1,
        client: OkHttpClient = AppGraph.http,
        credentials: SiteRequestCredentials = credentialsFor(source),
    ): ResourceSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        require(trimmed.isNotEmpty()) { "请输入搜索关键词" }
        val safePage = page.coerceAtLeast(1)
        val searchUrl = buildSearchUrl(source, trimmed, safePage)
        requireHttpUrl(searchUrl)

        when (source.parser) {
            ResourceSiteParser.BANGUMI_MOE_API ->
                searchBangumiMoe(source, trimmed, safePage, searchUrl, client, credentials)
            ResourceSiteParser.DMHY_RSS ->
                searchDmhyWithFallback(source, trimmed, safePage, searchUrl, client, credentials)
            ResourceSiteParser.NYAA_RSS ->
                searchNyaaWithFallback(source, trimmed, safePage, searchUrl, client, credentials)
            ResourceSiteParser.GENERIC_RSS -> {
                val xml = fetchText(source, searchUrl, client, credentials)
                val items = parseGenericRss(xml, source)
                val pagedTemplate = source.searchUrlTemplate.contains("{page}")
                ResourceSearchResult(
                    items = items,
                    page = safePage,
                    hasNext = pagedTemplate && items.size >= 20,
                    pageUrl = searchUrl,
                )
            }
            ResourceSiteParser.BTSOW_HTML -> {
                val html = fetchText(source, searchUrl, client, credentials)
                val (items, hasNext) = parseBtSowHtmlWithPaging(html, source, searchUrl, safePage)
                ResourceSearchResult(items = items, page = safePage, hasNext = hasNext, pageUrl = searchUrl)
            }
            ResourceSiteParser.CILIMAO_HTML -> {
                val html = fetchText(source, searchUrl, client, credentials)
                val parsed = parseCilimaoHtml(html, source, searchUrl, safePage)
                if (parsed.items.isNotEmpty()) {
                    parsed
                } else {
                    val fallbackItems = parseGenericHtml(html, source, searchUrl)
                    ResourceSearchResult(
                        items = fallbackItems,
                        page = safePage,
                        hasNext = fallbackItems.size >= 15,
                        pageUrl = searchUrl,
                    )
                }
            }
            ResourceSiteParser.HEIMACILI_HTML -> {
                val html = fetchText(source, searchUrl, client, credentials)
                val parsed = parseHeimaciliHtml(html, source, searchUrl, safePage)
                if (parsed.items.isNotEmpty()) {
                    parsed
                } else {
                    val fallbackItems = parseGenericHtml(html, source, searchUrl)
                    ResourceSearchResult(
                        items = fallbackItems,
                        page = safePage,
                        hasNext = hasNextPageLink(html, searchUrl, safePage) || fallbackItems.size >= 10,
                        pageUrl = searchUrl,
                    )
                }
            }
            ResourceSiteParser.BTDIGG_HTML -> {
                val html = fetchText(source, searchUrl, client, credentials)
                if (isRateLimitedResponse(html)) {
                    error("BTDigg 当前限流（Too Many Requests），请稍后重试或更换镜像域名")
                }
                parseBtDiggHtml(html, source, searchUrl, safePage)
            }
            ResourceSiteParser.ZHONGZISOU_HTML,
            ResourceSiteParser.GENERIC_HTML,
            -> {
                val html = fetchText(source, searchUrl, client, credentials)
                val items = parseGenericHtml(html, source, searchUrl)
                val hasNext = hasNextPageLink(html, searchUrl, safePage) || items.size >= 10
                ResourceSearchResult(items = items, page = safePage, hasNext = hasNext, pageUrl = searchUrl)
            }
        }
    }

    /** 并发执行多站点 / 多关键词批量搜索，单站失败或触发验证不影响其他站点结果并按 infohash 去重。 */
    suspend fun batchSearch(
        sources: List<ResourceSource>,
        keywords: List<String>,
        page: Int = 1,
        concurrency: Int = 3,
        client: OkHttpClient = AppGraph.http,
        credentialsProvider: (ResourceSource) -> SiteRequestCredentials = ::credentialsFor,
    ): ResourceBatchSearchResult = withContext(Dispatchers.IO) {
        val cleanSources = sources.distinctBy { it.id }
        val cleanKeywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }
        if (cleanSources.isEmpty() || cleanKeywords.isEmpty()) {
            return@withContext ResourceBatchSearchResult(emptyList(), emptyList(), hasNext = false)
        }
        val safePage = page.coerceAtLeast(1)
        val showKeywordTag = cleanKeywords.size > 1
        val gate = Semaphore(concurrency.coerceIn(1, 4))
        val tasks = buildList {
            for (kw in cleanKeywords) {
                for (src in cleanSources) {
                    add(src to kw)
                }
            }
        }
        val outcomes = coroutineScope {
            tasks.map { (src, kw) ->
                async {
                    gate.withPermit {
                        val fallbackUrl = buildBrowserPageUrl(src, kw, safePage)
                        try {
                            val res = search(src, kw, safePage, client, credentialsProvider(src))
                            val tagged = if (showKeywordTag) {
                                res.items.map { it.copy(matchedKeyword = kw) }
                            } else {
                                res.items
                            }
                            BatchSiteStatus(
                                source = src,
                                keyword = kw,
                                count = tagged.size,
                                page = res.page,
                                hasNext = res.hasNext,
                                warning = res.warning,
                                pageUrl = res.pageUrl,
                            ) to tagged
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (verify: ResourceVerificationRequiredException) {
                            BatchSiteStatus(
                                source = src,
                                keyword = kw,
                                page = safePage,
                                error = verify.message ?: ANTI_BOT_MESSAGE,
                                needsVerification = true,
                                verifyUrl = verify.verifyUrl,
                                pageUrl = verify.verifyUrl,
                            ) to emptyList()
                        } catch (err: Exception) {
                            BatchSiteStatus(
                                source = src,
                                keyword = kw,
                                page = safePage,
                                error = err.message ?: "搜索失败",
                                pageUrl = fallbackUrl,
                            ) to emptyList()
                        }
                    }
                }
            }.awaitAll()
        }

        val deduped = LinkedHashMap<String, ResourceSearchItem>()
        for ((_, list) in outcomes) {
            for (item in list) {
                val key = extractInfoHash(item.magnet)
                    ?: item.magnet.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
                    ?: item.detailUrl.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
                    ?: "${item.sourceId}:${item.id}"
                val prev = deduped[key]
                if (prev == null) {
                    deduped[key] = item
                } else {
                    val mergedSeeders = maxOf(prev.seeders, item.seeders)
                    val mergedLeechers = maxOf(prev.leechers, item.leechers)
                    val mergedFileCount = maxOf(prev.fileCount, item.fileCount)
                    val mergedSize = prev.sizeText.ifBlank { item.sizeText }
                    val mergedDate = prev.dateText.ifBlank { item.dateText }
                    deduped[key] = prev.copy(
                        sizeText = mergedSize,
                        dateText = mergedDate,
                        seeders = mergedSeeders,
                        leechers = mergedLeechers,
                        fileCount = mergedFileCount,
                    )
                }
            }
        }
        val statuses = outcomes.map { it.first }
        ResourceBatchSearchResult(
            items = deduped.values.toList(),
            statuses = statuses,
            hasNext = statuses.any { it.hasNext },
        )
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

    private suspend fun searchDmhyWithFallback(
        source: ResourceSource,
        query: String,
        page: Int,
        htmlUrl: String,
        client: OkHttpClient,
        credentials: SiteRequestCredentials,
    ): ResourceSearchResult {
        val htmlResult = try {
            val html = fetchText(source, htmlUrl, client, credentials)
            Result.success(parseDmhyHtml(html, source, htmlUrl, page))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            throw verify
        } catch (error: Exception) {
            Result.failure(error)
        }
        if (htmlResult.isSuccess) return htmlResult.getOrThrow()
        // 自定义仅支持 RSS 的镜像兜底
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val base = source.baseUrl.trim().trimEnd('/')
        val rssUrl = if (source.searchUrlTemplate.contains("rss", ignoreCase = true)) {
            htmlUrl
        } else {
            "$base/topics/rss/rss.xml?keyword=$encoded"
        }
        val xml = fetchText(source, rssUrl, client, credentials)
        val items = parseDmhyRss(xml, source)
        return ResourceSearchResult(
            items = items,
            page = 1,
            hasNext = false,
            pageUrl = rssUrl,
            warning = "列表页不可用，已切换 RSS 结果（仅第 1 页）",
        )
    }

    private suspend fun searchNyaaWithFallback(
        source: ResourceSource,
        query: String,
        page: Int,
        htmlUrl: String,
        client: OkHttpClient,
        credentials: SiteRequestCredentials,
    ): ResourceSearchResult {
        val htmlResult = try {
            val html = fetchText(source, htmlUrl, client, credentials)
            Result.success(parseNyaaHtml(html, source, htmlUrl, page))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            throw verify
        } catch (error: Exception) {
            Result.failure(error)
        }
        if (htmlResult.isSuccess) return htmlResult.getOrThrow()
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val base = source.baseUrl.trim().trimEnd('/')
        val rssUrl = if (source.searchUrlTemplate.contains("rss", ignoreCase = true)) {
            htmlUrl
        } else {
            "$base/?page=rss&q=$encoded&c=0_0&f=0"
        }
        val xml = fetchText(source, rssUrl, client, credentials)
        val items = parseNyaaRss(xml, source)
        return ResourceSearchResult(
            items = items,
            page = 1,
            hasNext = false,
            pageUrl = rssUrl,
            warning = "列表页不可用，已切换 RSS 结果（仅第 1 页）",
        )
    }

    private suspend fun searchBangumiMoe(
        source: ResourceSource,
        query: String,
        page: Int,
        apiUrl: String,
        client: OkHttpClient,
        credentials: SiteRequestCredentials,
    ): ResourceSearchResult {
        val payload = JSONObject()
            .put("query", query)
            .put("p", page)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val reqBuilder = Request.Builder()
            .url(apiUrl)
            .post(payload)
            .header("User-Agent", credentials.userAgent.ifBlank { BROWSER_UA })
            .header("Accept", "application/json")
        if (credentials.cookie.isNotBlank()) reqBuilder.header("Cookie", credentials.cookie)
        val apiResult = try {
            val parsed = CancellableHttp.use(client.newCall(reqBuilder.build())) { res, job ->
                val body = readBoundedBody(res, job)
                if (isAntiBotResponse(res.code, body)) {
                    throw ResourceVerificationRequiredException(
                        siteName = source.name,
                        verifyUrl = buildBrowserPageUrl(source, query, page),
                        message = ANTI_BOT_MESSAGE,
                    )
                }
                if (!res.isSuccessful) error("HTTP ${res.code}")
                parseBangumiMoeJson(body, source, page, apiUrl)
            }
            Result.success(parsed)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            throw verify
        } catch (error: Exception) {
            Result.failure(error)
        }
        if (apiResult.isSuccess) return apiResult.getOrThrow()
        // 兜底 RSS 接口
        val rssUrl = "${source.baseUrl.trim().trimEnd('/')}/rss/search/${URLEncoder.encode(query, Charsets.UTF_8.name())}"
        val xml = fetchText(source, rssUrl, client, credentials)
        val items = parseGenericRss(xml, source)
        return ResourceSearchResult(
            items = items,
            page = 1,
            hasNext = false,
            pageUrl = rssUrl,
            warning = "API 不可用，已切换 RSS 结果",
        )
    }

    internal fun parseBangumiMoeJson(
        json: String,
        source: ResourceSource,
        page: Int,
        pageUrl: String,
    ): ResourceSearchResult {
        val root = JSONObject(json)
        val arr = root.optJSONArray("torrents") ?: return ResourceSearchResult(emptyList(), page, false, pageUrl)
        val items = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val magnet = obj.optString("magnet").trim()
                val infoHash = obj.optString("infoHash").trim()
                val resolvedMagnet = when {
                    magnet.startsWith("magnet:", ignoreCase = true) -> magnet
                    infoHash.length == 40 -> buildMagnet(infoHash, title)
                    else -> continue
                }
                if (title.isEmpty()) continue
                val rawSize = obj.optString("size").trim()
                val sizeText = rawSize.toLongOrNull()?.let { formatSize(it) } ?: rawSize
                val pub = obj.optString("publish_time").trim().take(10)
                val seeders = obj.optInt("seeders", -1)
                val leechers = obj.optInt("leechers", -1)
                val tid = obj.optString("_id").trim()
                val detailUrl = if (tid.isNotEmpty()) "${source.baseUrl.trimEnd('/')}/torrent/$tid" else ""
                add(
                    ResourceSearchItem(
                        id = "${source.id}:${tid.ifBlank { i.toString() }}",
                        sourceId = source.id,
                        sourceName = source.name,
                        title = title,
                        magnet = resolvedMagnet,
                        sizeText = sizeText,
                        dateText = pub,
                        seeders = seeders,
                        leechers = leechers,
                        detailUrl = detailUrl,
                    ),
                )
            }
        }
        val pageCount = root.optInt("page_count", page)
        return ResourceSearchResult(items = items, page = page, hasNext = page < pageCount, pageUrl = pageUrl)
    }

    /** 解析动漫花园 HTML 搜索列表（支持真实翻页、Base32 磁力、大小、日期及做种/下载数）。 */
    internal fun parseDmhyHtml(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): ResourceSearchResult {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()
        for (tr in doc.select("tr")) {
            val magnetLink = tr.selectFirst("a.arrow-magnet, a[href^=magnet:]") ?: continue
            val magnet = magnetLink.attr("href").trim()
            if (!magnet.startsWith("magnet:", ignoreCase = true)) continue
            val titleAnchor = tr.selectFirst("td.title a[href*=/topics/view/]")
                ?: tr.select("td a[href*=/topics/view/]").lastOrNull()
                ?: continue
            val title = titleAnchor.text().replace(Regex("\\s+"), " ").trim()
            if (title.isEmpty()) continue
            val hashKey = extractInfoHash(magnet) ?: magnet
            if (!seen.add(hashKey)) continue
            val detailUrl = titleAnchor.absUrl("href").ifBlank { titleAnchor.attr("href") }
            val tds = tr.select("> td")
            val dateText = tds.getOrNull(0)?.text()?.let { DATE_REGEX.find(it)?.groupValues?.getOrNull(1) }.orEmpty()
            val sizeText = tds.getOrNull(4)?.text()?.trim().orEmpty()
                .takeIf { SIZE_REGEX.matches(it) }
                ?: SIZE_REGEX.find(tr.text())?.groupValues?.getOrNull(1).orEmpty()
            val seeders = tds.getOrNull(5)?.text()?.trim()?.toIntOrNull() ?: -1
            val leechers = tds.getOrNull(6)?.text()?.trim()?.toIntOrNull() ?: -1
            items += ResourceSearchItem(
                id = "${source.id}:$hashKey",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = sizeText,
                dateText = dateText,
                seeders = seeders,
                leechers = leechers,
                detailUrl = if (detailUrl.startsWith("http", ignoreCase = true)) detailUrl else "",
            )
        }
        val hasNext = doc.select("a[href*='/topics/list/page/${page + 1}']").isNotEmpty()
        return ResourceSearchResult(items = items, page = page, hasNext = hasNext, pageUrl = pageUrl)
    }

    /** 解析 Nyaa HTML 搜索列表（支持真实翻页、大小、日期及做种/下载数）。 */
    internal fun parseNyaaHtml(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): ResourceSearchResult {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()
        for (tr in doc.select("tbody tr")) {
            val magnetLink = tr.selectFirst("a[href^=magnet:]") ?: continue
            val magnet = magnetLink.attr("href").trim()
            if (!magnet.startsWith("magnet:", ignoreCase = true)) continue
            val titleAnchor = tr.select("a[href^=/view/]").firstOrNull { a ->
                val href = a.attr("href")
                !href.contains("#comments") && a.text().trim().isNotEmpty()
            } ?: continue
            val title = titleAnchor.attr("title").ifBlank { titleAnchor.text() }.trim()
            if (title.isEmpty()) continue
            val hashKey = extractInfoHash(magnet) ?: magnet
            if (!seen.add(hashKey)) continue
            val detailUrl = titleAnchor.absUrl("href").ifBlank { titleAnchor.attr("href") }
            val tds = tr.select("> td")
            val sizeText = tds.firstOrNull { SIZE_REGEX.matches(it.text().trim()) }?.text()?.trim().orEmpty()
            val dateText = tds.firstOrNull { it.hasAttr("data-timestamp") || DATE_REGEX.containsMatchIn(it.text()) }
                ?.text()?.let { DATE_REGEX.find(it)?.groupValues?.getOrNull(1) }.orEmpty()
            // Nyaa 固定末三列为：做种、下载、完成
            val seeders = if (tds.size >= 3) tds[tds.size - 3].text().trim().toIntOrNull() ?: -1 else -1
            val leechers = if (tds.size >= 3) tds[tds.size - 2].text().trim().toIntOrNull() ?: -1 else -1
            items += ResourceSearchItem(
                id = "${source.id}:$hashKey",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = sizeText,
                dateText = dateText,
                seeders = seeders,
                leechers = leechers,
                detailUrl = if (detailUrl.startsWith("http", ignoreCase = true)) detailUrl else "",
            )
        }
        val hasNext = doc.select("a[href*='p=${page + 1}']").any { a ->
            val href = a.attr("href")
            Regex("[?&]p=${page + 1}(?:&|$)").containsMatchIn(href)
        }
        return ResourceSearchResult(items = items, page = page, hasNext = hasNext, pageUrl = pageUrl)
    }

    /** 解析磁力猫现行卡片布局（剥离分类角标，提取 `/hash/{40hex}.html` 磁力、大小与日期）。 */
    internal fun parseCilimaoHtml(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): ResourceSearchResult {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()
        for (article in doc.select("article.zsky-result-row")) {
            val link = article.selectFirst("a.zsky-result-link, a[href*='/hash/']") ?: continue
            val href = link.absUrl("href").ifBlank { link.attr("href") }
            val hash = HASH40_REGEX.find(href)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT) ?: continue
            if (!seen.add(hash)) continue
            val cloned = link.clone()
            cloned.select(".zsky-result-category, .magcat-category, svg").remove()
            val title = cloned.text().replace(Regex("\\s+"), " ").trim()
            if (title.isEmpty()) continue
            val metaText = article.selectFirst(".zsky-result-meta")?.text().orEmpty()
            val sizeText = SIZE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty()
            val dateText = DATE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty()
            items += ResourceSearchItem(
                id = "${source.id}:$hash",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = buildMagnet(hash, title),
                sizeText = sizeText,
                dateText = dateText,
                detailUrl = if (href.startsWith("http", ignoreCase = true)) href else "",
            )
        }
        val hasNext = doc.select("a[href*='-0-0-${page + 1}.html']").isNotEmpty() || items.size >= 20
        return ResourceSearchResult(items = items, page = page, hasNext = hasNext, pageUrl = pageUrl)
    }

    /** 解析黑马磁力结果卡片（兼容「文件大小 / 文件数量 / 收录时间」与磁力/40位哈希链接）。 */
    internal fun parseHeimaciliHtml(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): ResourceSearchResult {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()

        // 优先匹配包含「文件大小 / 收录时间」的结果块
        val candidates = doc.select("div, li, article").filter { el ->
            val t = el.text()
            t.length in 15..2500 &&
                (t.contains("文件大小") || t.contains("收录时间")) &&
                el.children().none { child ->
                    val ct = child.text()
                    (ct.contains("文件大小") || ct.contains("收录时间")) &&
                        (child.selectFirst("a[href^=magnet:], a[href*='/hash/'], a[href*='/detail/'], a[href*='/info/']") != null)
                }
        }
        for (block in candidates) {
            val magnetLink = block.selectFirst("a[href^=magnet:]")
            val detailLink = block.select("a[href]:not([href^=magnet:])").firstOrNull { a ->
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                HASH40_REGEX.containsMatchIn(href) || a.text().trim().length >= 2
            } ?: continue
            val detailUrl = detailLink.absUrl("href").ifBlank { detailLink.attr("href") }
            val magnet = magnetLink?.attr("href")?.trim().orEmpty().ifBlank {
                HASH40_REGEX.find(detailUrl)?.groupValues?.getOrNull(1)?.let { buildMagnet(it, detailLink.text()) }
                    ?: MAGNET_REGEX.find(block.outerHtml())?.value?.replace("&amp;", "&").orEmpty()
            }
            if (magnet.isEmpty() && !detailUrl.startsWith("http", ignoreCase = true)) continue
            val hashKey = extractInfoHash(magnet)
                ?: HASH40_REGEX.find(detailUrl)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                ?: detailUrl.lowercase(Locale.ROOT)
            if (!seen.add(hashKey)) continue
            val title = detailLink.text().replace(Regex("\\s+"), " ").trim()
            if (title.isEmpty()) continue
            val text = block.text()
            val sizeText = Regex("(?:文件)?大小\\s*[：:]\\s*(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)
                ?: SIZE_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty()
            val fileCount = FILE_COUNT_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
            val dateText = Regex("收录时间\\s*[：:]\\s*(\\d{4}[-/]\\d{2}[-/]\\d{2}(?:\\s+\\d{2}:\\d{2}(?::\\d{2})?)?)")
                .find(text)?.groupValues?.getOrNull(1)
                ?: DATE_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty()
            items += ResourceSearchItem(
                id = "${source.id}:$hashKey",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = sizeText,
                dateText = dateText,
                detailUrl = if (detailUrl.startsWith("http", ignoreCase = true)) detailUrl else "",
                fileCount = fileCount,
            )
        }
        val hasNext = hasNextPageLink(html, pageUrl, page) || items.size >= 10
        return ResourceSearchResult(items = items, page = page, hasNext = hasNext, pageUrl = pageUrl)
    }

    /** 解析 BTDigg 搜索结果页（`.one_result` / `.torrent_name a` / `.torrent_size` / `.torrent_files` / `.torrent_age` / `.torrent_magnet a`）。 */
    internal fun parseBtDiggHtml(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): ResourceSearchResult {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()
        for (row in doc.select(".one_result")) {
            val titleAnchor = row.selectFirst(".torrent_name a")
            val title = titleAnchor?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val detailUrl = titleAnchor?.absUrl("href")?.ifBlank { titleAnchor.attr("href") }.orEmpty()
            val magnet = row.selectFirst(".torrent_magnet a")?.attr("href")?.trim().orEmpty()
            if (title.isEmpty() || magnet.isEmpty()) continue
            val hashKey = extractInfoHash(magnet) ?: magnet
            if (!seen.add(hashKey)) continue
            val sizeText = row.selectFirst(".torrent_size")?.text()?.trim().orEmpty()
            val fileCount = row.selectFirst(".torrent_files")?.text()?.let {
                Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
            } ?: -1
            val dateText = row.selectFirst(".torrent_age")?.text()
                ?.replace("found", "", ignoreCase = true)?.trim().orEmpty()
            items += ResourceSearchItem(
                id = "${source.id}:$hashKey",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = sizeText,
                dateText = dateText,
                detailUrl = if (detailUrl.startsWith("http", ignoreCase = true)) detailUrl else "",
                fileCount = fileCount,
            )
        }
        val hasNext = doc.select("a[href*='&p='], a[href*='?p=']").any { a ->
            val t = a.text().trim()
            t.contains("Next", ignoreCase = true) || t.contains("→")
        }
        return ResourceSearchResult(items = items, page = page, hasNext = hasNext, pageUrl = pageUrl)
    }

    internal fun isRateLimitedResponse(body: String): Boolean {
        val lower = body.take(2_000).lowercase(Locale.ROOT)
        return "too many requests" in lower && body.length < 4_000
    }

    internal fun parseDmhyRss(xml: String, source: ResourceSource): List<ResourceSearchItem> =
        parseRssElements(xml).mapIndexedNotNull { idx, el ->
            val title = el.childText("title")
            val enclosureUrl = el.getElementsByTagName("enclosure").let { nl ->
                if (nl.length > 0) (nl.item(0) as? Element)?.getAttribute("url").orEmpty().trim() else ""
            }
            val link = el.childText("link")
            val magnet = when {
                enclosureUrl.startsWith("magnet:", ignoreCase = true) -> enclosureUrl
                link.startsWith("magnet:", ignoreCase = true) -> link
                else -> ""
            }
            if (title.isEmpty() || (magnet.isEmpty() && link.isEmpty())) return@mapIndexedNotNull null
            val desc = el.childText("description")
            val size = SIZE_REGEX.find(desc)?.groupValues?.getOrNull(1).orEmpty()
            val pub = el.childText("pubDate").take(16)
            ResourceSearchItem(
                id = "${source.id}:$idx:${title.hashCode()}",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = size,
                dateText = pub,
                detailUrl = if (link.startsWith("http", ignoreCase = true)) link else "",
            )
        }

    internal fun parseNyaaRss(xml: String, source: ResourceSource): List<ResourceSearchItem> =
        parseRssElements(xml).mapIndexedNotNull { idx, el ->
            val title = el.childText("title")
            val infoHash = el.childTextLocal("infoHash")
            val link = el.childText("link")
            val guid = el.childText("guid")
            val magnet = when {
                infoHash.length == 40 -> buildMagnet(infoHash, title)
                link.startsWith("magnet:", ignoreCase = true) -> link
                else -> ""
            }
            if (title.isEmpty() || magnet.isEmpty()) return@mapIndexedNotNull null
            val size = el.childTextLocal("size")
            val seeders = el.childTextLocal("seeders").toIntOrNull() ?: -1
            val leechers = el.childTextLocal("leechers").toIntOrNull() ?: -1
            val pub = el.childText("pubDate").take(16)
            val detail = listOf(guid, link).firstOrNull { it.startsWith("http", ignoreCase = true) && !it.endsWith(".torrent", true) }.orEmpty()
            ResourceSearchItem(
                id = "${source.id}:$idx:${infoHash.ifBlank { title.hashCode().toString() }}",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = size,
                dateText = pub,
                seeders = seeders,
                leechers = leechers,
                detailUrl = detail,
            )
        }

    internal fun parseGenericRss(xml: String, source: ResourceSource): List<ResourceSearchItem> =
        parseRssElements(xml).mapIndexedNotNull { idx, el ->
            val title = el.childText("title")
            val enclosureUrl = el.getElementsByTagName("enclosure").let { nl ->
                if (nl.length > 0) (nl.item(0) as? Element)?.getAttribute("url").orEmpty().trim() else ""
            }
            val link = el.childText("link")
            val infoHash = el.childTextLocal("infoHash")
            val desc = el.childText("description")
            val magnet = when {
                enclosureUrl.startsWith("magnet:", ignoreCase = true) -> enclosureUrl
                link.startsWith("magnet:", ignoreCase = true) -> link
                infoHash.length == 40 -> buildMagnet(infoHash, title)
                else -> MAGNET_REGEX.find(desc)?.value?.replace("&amp;", "&").orEmpty()
            }
            if (title.isEmpty() || (magnet.isEmpty() && !link.startsWith("http", true))) return@mapIndexedNotNull null
            val size = el.childTextLocal("size").ifBlank { SIZE_REGEX.find(desc)?.groupValues?.getOrNull(1).orEmpty() }
            val pub = el.childText("pubDate").take(16)
            ResourceSearchItem(
                id = "${source.id}:$idx:${title.hashCode()}",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = size,
                dateText = pub,
                detailUrl = if (link.startsWith("http", true)) link else "",
            )
        }

    internal fun parseBtSowHtml(html: String, source: ResourceSource, pageUrl: String): List<ResourceSearchItem> =
        parseBtSowHtmlWithPaging(html, source, pageUrl, 1).first

    private fun parseBtSowHtmlWithPaging(
        html: String,
        source: ResourceSource,
        pageUrl: String,
        page: Int,
    ): Pair<List<ResourceSearchItem>, Boolean> {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()
        for (a in doc.select("a[href*=/magnet/detail/hash/]")) {
            val absUrl = a.absUrl("href").ifBlank { a.attr("href") }
            val hash = HASH40_REGEX.find(absUrl)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT) ?: continue
            if (!seen.add(hash)) continue
            val title = a.attr("title").ifBlank { a.selectFirst(".file")?.text().orEmpty() }.ifBlank { a.text() }.trim()
            if (title.isEmpty()) continue
            val containerText = (a.selectFirst(".size-date")?.text().orEmpty() + " " + (a.parent()?.text().orEmpty())).trim()
            val size = a.selectFirst(".size")?.text()?.trim().orEmpty()
                .ifBlank { SIZE_REGEX.find(containerText)?.groupValues?.getOrNull(1).orEmpty() }
            val date = a.selectFirst(".date")?.text()?.trim().orEmpty()
                .ifBlank { DATE_REGEX.find(containerText)?.groupValues?.getOrNull(1).orEmpty() }
            items += ResourceSearchItem(
                id = "${source.id}:$hash",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = buildMagnet(hash, title),
                sizeText = size,
                dateText = date,
                detailUrl = absUrl,
            )
        }
        val hasNext = doc.select("a[href*='/page/${page + 1}']").isNotEmpty() || items.size >= 15
        return items to hasNext
    }

    internal fun parseGenericHtml(html: String, source: ResourceSource, pageUrl: String): List<ResourceSearchItem> {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()

        // 1) 优先解析直接带 magnet: 链接的条目
        for (a in doc.select("a[href^=magnet:]")) {
            val magnet = a.attr("href").trim()
            if (!magnet.startsWith("magnet:", true)) continue
            val hashKey = extractInfoHash(magnet) ?: magnet
            if (!seen.add(hashKey)) continue
            val container = generateSequence(a.parent()) { it.parent() }
                .take(4)
                .firstOrNull { el ->
                    el.text().length in 10..600 && (el.tagName() == "tr" || el.tagName() == "li" || el.tagName() == "div" || el.tagName() == "dl")
                } ?: a.parent()
            val title = container?.select("a:not([href^=magnet:])")?.firstOrNull { it.text().trim().length >= 4 }?.text()?.trim()
                ?.ifBlank { a.attr("title").trim() }
                ?: a.text().trim().ifBlank { "磁力资源" }
            val metaText = container?.text().orEmpty()
            val size = SIZE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty()
            val date = DATE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty()
            val detailUrl = container?.select("a[href]:not([href^=magnet:])")?.firstOrNull {
                val href = it.absUrl("href")
                href.startsWith("http", true) && it.text().trim().length >= 4
            }?.absUrl("href").orEmpty()
            items += ResourceSearchItem(
                id = "${source.id}:$hashKey",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = magnet,
                sizeText = size,
                dateText = date,
                detailUrl = detailUrl,
            )
        }

        if (items.isNotEmpty()) return items

        // 2) 退化解析 href 内包含 40 位 infohash 的详情链接
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            val hash = HASH40_REGEX.find(href)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT) ?: continue
            val title = a.attr("title").ifBlank { a.text() }.trim()
            if (title.length < 3 || !seen.add(hash)) continue
            val metaText = a.parent()?.parent()?.text().orEmpty().take(400)
            items += ResourceSearchItem(
                id = "${source.id}:$hash",
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                magnet = buildMagnet(hash, title),
                sizeText = SIZE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty(),
                dateText = DATE_REGEX.find(metaText)?.groupValues?.getOrNull(1).orEmpty(),
                detailUrl = if (href.startsWith("http", true)) href else "",
            )
        }
        return items
    }

    private fun hasNextPageLink(html: String, pageUrl: String, page: Int): Boolean {
        val next = page + 1
        val doc = Jsoup.parse(html, pageUrl)
        return doc.select("a[href]").any { a ->
            val href = a.attr("href")
            Regex("(?:[?&]page=$next(?:&|$)|/$next(?:\\?|$))").containsMatchIn(href)
        }
    }

    private fun parseRssElements(xml: String): List<Element> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val nodes = doc.getElementsByTagName("item")
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.childText(tag: String): String {
        val nl = getElementsByTagName(tag)
        if (nl.length == 0) return ""
        return nl.item(0)?.textContent?.trim().orEmpty()
    }

    private fun Element.childTextLocal(localName: String): String {
        val children = childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            val nodeLocal = node.localName ?: node.nodeName?.substringAfter(':')
            if (nodeLocal.equals(localName, ignoreCase = true)) {
                return node.textContent?.trim().orEmpty()
            }
        }
        return ""
    }

    private suspend fun fetchText(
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

    private fun readBoundedBody(res: okhttp3.Response, job: Job): String {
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

    private fun requireHttpUrl(url: String) {
        val scheme = runCatching { URI(url).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        require(scheme == "http" || scheme == "https") { "站点地址仅支持 http:// 或 https://" }
    }

    private const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
    internal const val ANTI_BOT_MESSAGE = "该站点需要人工验证，请点击「去网页验证」在内置网页完成后自动重试"
    internal const val GEO_BLOCKED_MESSAGE = "由于版权限制，当前网络出口地区禁止访问，请切换到非日本节点后重试"
}
