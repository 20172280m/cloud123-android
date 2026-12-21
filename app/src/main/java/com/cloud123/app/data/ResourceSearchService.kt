package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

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
)

data class ResourceSearchResult(
    val items: List<ResourceSearchItem>,
    val page: Int,
    val hasNext: Boolean,
    val pageUrl: String,
    val warning: String = "",
)

/**
 * 在线资源库多站检索与解析引擎（使用项目内置 OkHttp + jsoup + JDK XML）：
 * - 支持 RSS（动漫花园、Nyaa、通用 RSS）、JSON API（萌番组）、HTML（BtSow、磁力猫、种子搜、通用 HTML）。
 * - 遇到 Cloudflare / CAPTCHA / 人机验证拦截时不做绕过，明确提示用户更换镜像域名或在浏览器打开。
 */
object ResourceSearchService {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val SIZE_REGEX = Regex("(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
    private val DATE_REGEX = Regex("(\\d{4}-\\d{2}-\\d{2}(?:\\s+\\d{2}:\\d{2})?)")
    private val HASH40_REGEX = Regex("([0-9a-fA-F]{40})")
    private val MAGNET_REGEX = Regex("magnet:\\?[^\"'\\s<>]+", RegexOption.IGNORE_CASE)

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
            ResourceSiteParser.DMHY_RSS -> "$base/topics/rss/rss.xml?keyword=$encoded"
            ResourceSiteParser.BANGUMI_MOE_API -> "$base/api/v2/torrent/search"
            ResourceSiteParser.NYAA_RSS -> "$base/?page=rss&q=$encoded&c=0_0&f=0"
            ResourceSiteParser.CILIMAO_HTML -> "$base/search?word=$encoded&page=$safePage"
            ResourceSiteParser.ZHONGZISOU_HTML -> "$base/list/$encoded/$safePage"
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
    ): ResourceSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        require(trimmed.isNotEmpty()) { "请输入搜索关键词" }
        val safePage = page.coerceAtLeast(1)
        val searchUrl = buildSearchUrl(source, trimmed, safePage)
        requireHttpUrl(searchUrl)

        when (source.parser) {
            ResourceSiteParser.BANGUMI_MOE_API -> searchBangumiMoe(source, trimmed, safePage, searchUrl, client)
            ResourceSiteParser.DMHY_RSS -> {
                val xml = fetchText(searchUrl, client)
                val items = parseDmhyRss(xml, source)
                ResourceSearchResult(items = items, page = safePage, hasNext = false, pageUrl = searchUrl)
            }
            ResourceSiteParser.NYAA_RSS -> {
                val xml = fetchText(searchUrl, client)
                val items = parseNyaaRss(xml, source)
                ResourceSearchResult(items = items, page = safePage, hasNext = false, pageUrl = searchUrl)
            }
            ResourceSiteParser.GENERIC_RSS -> {
                val xml = fetchText(searchUrl, client)
                val items = parseGenericRss(xml, source)
                ResourceSearchResult(items = items, page = safePage, hasNext = false, pageUrl = searchUrl)
            }
            ResourceSiteParser.BTSOW_HTML -> {
                val html = fetchText(searchUrl, client)
                val items = parseBtSowHtml(html, source, searchUrl)
                ResourceSearchResult(items = items, page = safePage, hasNext = items.size >= 15, pageUrl = searchUrl)
            }
            ResourceSiteParser.CILIMAO_HTML,
            ResourceSiteParser.ZHONGZISOU_HTML,
            ResourceSiteParser.GENERIC_HTML,
            -> {
                val html = fetchText(searchUrl, client)
                val items = parseGenericHtml(html, source, searchUrl)
                ResourceSearchResult(items = items, page = safePage, hasNext = items.size >= 10, pageUrl = searchUrl)
            }
        }
    }

    /** 若列表页只有详情页链接（未直接内联 magnet），打开详情页提取磁力链接。 */
    suspend fun resolveMagnetIfNeeded(
        item: ResourceSearchItem,
        client: OkHttpClient = AppGraph.http,
    ): String = withContext(Dispatchers.IO) {
        if (item.magnet.startsWith("magnet:", ignoreCase = true)) return@withContext item.magnet
        val detail = item.detailUrl.trim()
        require(detail.isNotEmpty()) { "该条目未提供磁力链接或详情页地址" }
        requireHttpUrl(detail)
        val html = fetchText(detail, client)
        val doc = Jsoup.parse(html, detail)
        val direct = doc.select("a[href^=magnet:]").firstOrNull()?.attr("href")?.trim()
        if (!direct.isNullOrBlank()) return@withContext direct
        val fromRegex = MAGNET_REGEX.find(html)?.value?.replace("&amp;", "&")?.trim()
        if (!fromRegex.isNullOrBlank()) return@withContext fromRegex
        val hash = HASH40_REGEX.find(detail)?.groupValues?.getOrNull(1)
        if (!hash.isNullOrBlank()) return@withContext buildMagnet(hash, item.title)
        error("未在详情页提取到磁力链接，可尝试在浏览器中打开查看")
    }

    private suspend fun searchBangumiMoe(
        source: ResourceSource,
        query: String,
        page: Int,
        apiUrl: String,
        client: OkHttpClient,
    ): ResourceSearchResult {
        val payload = JSONObject()
            .put("query", query)
            .put("p", page)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url(apiUrl)
            .post(payload)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "application/json")
            .build()
        val apiResult = try {
            val parsed = CancellableHttp.use(client.newCall(req)) { res, job ->
                val body = readBoundedBody(res, job)
                if (isAntiBotResponse(res.code, body)) error(ANTI_BOT_MESSAGE)
                if (!res.isSuccessful) error("HTTP ${res.code}")
                parseBangumiMoeJson(body, source, page, apiUrl)
            }
            Result.success(parsed)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
        if (apiResult.isSuccess) return apiResult.getOrThrow()
        val primaryErr = apiResult.exceptionOrNull()
        if (primaryErr?.message == ANTI_BOT_MESSAGE) throw primaryErr
        // 兜底 RSS 接口
        val rssUrl = "${source.baseUrl.trim().trimEnd('/')}/rss/search/${URLEncoder.encode(query, Charsets.UTF_8.name())}"
        val xml = fetchText(rssUrl, client)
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

    internal fun parseBtSowHtml(html: String, source: ResourceSource, pageUrl: String): List<ResourceSearchItem> {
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
        return items
    }

    internal fun parseGenericHtml(html: String, source: ResourceSource, pageUrl: String): List<ResourceSearchItem> {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val items = mutableListOf<ResourceSearchItem>()

        // 1) 优先解析直接带 magnet: 链接的条目
        for (a in doc.select("a[href^=magnet:]")) {
            val magnet = a.attr("href").trim()
            if (!magnet.startsWith("magnet:", true)) continue
            val hashKey = HASH40_REGEX.find(magnet)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT) ?: magnet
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

    private suspend fun fetchText(url: String, client: OkHttpClient): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, job ->
            val body = readBoundedBody(res, job)
            if (isAntiBotResponse(res.code, body)) error(ANTI_BOT_MESSAGE)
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
                error("响应内容超过 4 MB 上限，请尝试更换镜像域名或点击「浏览器打开」")
            }
        }
    }

    internal fun isAntiBotResponse(httpCode: Int, body: String): Boolean {
        val lower = body.take(8_000).lowercase(Locale.ROOT)
        val marker = "cf-browser-verification" in lower ||
            "challenges.cloudflare.com" in lower ||
            "just a moment..." in lower ||
            "__cf_chl_" in lower ||
            "verify you are human" in lower ||
            "hcaptcha" in lower ||
            "turnstile" in lower
        return (httpCode == 403 || httpCode == 503) && marker || ("just a moment..." in lower && "cloudflare" in lower)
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
    private const val ANTI_BOT_MESSAGE = "该站点触发了人机验证/访问拦截，请在右上角站源设置中更换可用镜像域名或点击「浏览器打开」"
}
