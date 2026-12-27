package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

enum class ExtCatalogTab(val id: String, val label: String) {
    HISTORY("history", "足迹"),
    RECOMMEND("recommend", "推荐"),
    RANKING("ranking", "排行榜"),
    DISCOVER("discover", "全部"),
    SEARCH("search", "搜索"),
}

enum class ExtCatalogSort(val param: String, val label: String) {
    DEFAULT("", "综合"),
    NEWEST("new", "最新"),
    HOT("hot", "热门"),
    MAGNET("magnet", "含磁力"),
}

enum class ExtCatalogPeriod(val param: String, val label: String) {
    DAY("daily", "日榜"),
    WEEK("weekly", "周榜"),
    MONTH("monthly", "月榜"),
}

data class ExtCatalogItem(
    val id: String,
    val code: String = "",
    val title: String,
    val date: String = "",
    val badge: String = "",
    val coverUrl: String = "",
    val sampleUrls: List<String> = emptyList(),
    val detailUrl: String = "",
    val referer: String = "",
    val rating: Float = 0f,
    val ratingCount: Int = 0,
    val hasSub: Boolean = false,
    val category: String = "",
    val isLatest: Boolean = false,
) {
    /** 合并封面与预览图，供卡片切换与详情页画廊使用。 */
    val previewImages: List<String>
        get() = buildList {
            if (coverUrl.isNotBlank()) add(coverUrl)
            sampleUrls.forEach { url ->
                if (url.isNotBlank() && url !in this) add(url)
            }
        }

    /** 右侧横向预览帧：优先使用 sampleUrls，若无额外样本则回退封面。 */
    val sidePreviews: List<String>
        get() = sampleUrls.filter { it.isNotBlank() }.ifEmpty {
            listOfNotNull(coverUrl.takeIf { it.isNotBlank() })
        }

    /** 唯一存储键（足迹/收藏去重）。 */
    val storageKey: String
        get() = detailUrl.trim().ifBlank { code.ifBlank { id } }
}

data class ExtCatalogPage(
    val items: List<ExtCatalogItem>,
    val page: Int,
    val hasNext: Boolean,
    val pageUrl: String,
    val latestItems: List<ExtCatalogItem> = emptyList(),
)

data class ExtCatalogMagnet(
    val title: String,
    val magnet: String,
    val sizeText: String = "",
    val dateText: String = "",
    val tags: List<String> = emptyList(),
    val isHd: Boolean = false,
    val hasSub: Boolean = false,
)

data class ExtCatalogActor(
    val name: String,
    val avatarUrl: String = "",
    val profileUrl: String = "",
)

data class ExtCatalogComment(
    val author: String,
    val content: String,
    val rating: Float = 0f,
    val date: String = "",
    val likes: Int = 0,
)

data class ExtCatalogDetail(
    val item: ExtCatalogItem,
    val metaPairs: List<Pair<String, String>> = emptyList(),
    val tags: List<String> = emptyList(),
    val galleryUrls: List<String> = emptyList(),
    val description: String = "",
    val magnets: List<ExtCatalogMagnet> = emptyList(),
    val rating: Float = 0f,
    val ratingCount: Int = 0,
    val actors: List<ExtCatalogActor> = emptyList(),
    val relatedItems: List<ExtCatalogItem> = emptyList(),
    val comments: List<ExtCatalogComment> = emptyList(),
)

/**
 * 通用扩展片库解析与请求服务（默认关闭，完全由用户自行填写站点域名）：
 * - 不内置任何第三方成人站点域名或私有签名密钥；
 * - 复用 [ResourceSourcePrefs.loadSiteVerification] 保存的域名级 Cookie 与 User-Agent；
 * - 遇到 Cloudflare / CAPTCHA / JS 验证壳页时抛出 [ResourceVerificationRequiredException]，
 *   由界面引导用户在可见 WebView 中亲自完成验证。
 */
object ExtCatalogService {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024

    private val CODE_REGEX = Regex("\\b([A-Za-z]{2,6}-\\d{2,6})\\b")
    private val DATE_REGEX = Regex("(\\d{4}[-/]\\d{2}[-/]\\d{2})")
    private val RATING_REGEX = Regex("(?:^|\\s)(\\d(?:\\.\\d)?)\\s*(?:分|/\\s*10)?(?:\\s|$)")
    private val RATING_COUNT_REGEX = Regex("(\\d{1,7})\\s*(?:人|评|votes?|ratings?)", RegexOption.IGNORE_CASE)
    private val SIZE_REGEX = Regex("(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
    private val MAGNET_REGEX = Regex("magnet:\\?[^\"'\\s<>]+", RegexOption.IGNORE_CASE)
    private val SUB_REGEX = Regex("字幕|中字|chs|sub(?:title)?|-c\\b", RegexOption.IGNORE_CASE)

    fun isConfigured(baseUrl: String): Boolean {
        val clean = baseUrl.trim()
        if (clean.isEmpty()) return false
        val scheme = runCatching { URI(clean).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        val host = runCatching { URI(clean).host.orEmpty() }.getOrNull().orEmpty()
        return (scheme == "http" || scheme == "https") && host.isNotBlank()
    }

    fun buildListUrl(
        baseUrl: String,
        tab: ExtCatalogTab,
        sort: ExtCatalogSort,
        period: ExtCatalogPeriod,
        query: String,
        page: Int,
        category: String = "",
    ): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        require(isConfigured(cleanBase)) { "请先在「站源设置」中填写扩展片库站点地址" }
        val safePage = page.coerceAtLeast(1)
        val trimmedQuery = query.trim()
        val catParam = category.trim().takeIf { it.isNotEmpty() && it != "all" }
            ?.let { "&cat=${URLEncoder.encode(it, Charsets.UTF_8.name())}" }.orEmpty()
        return when {
            tab == ExtCatalogTab.SEARCH && trimmedQuery.isNotEmpty() -> {
                val q = URLEncoder.encode(trimmedQuery, Charsets.UTF_8.name())
                val sortParam = if (sort.param.isNotEmpty()) "&sort=${sort.param}" else ""
                "$cleanBase/search?q=$q&page=$safePage$sortParam$catParam"
            }
            tab == ExtCatalogTab.RANKING -> {
                "$cleanBase/rankings?p=${period.param}&page=$safePage$catParam"
            }
            else -> {
                val params = buildList {
                    if (sort.param.isNotEmpty()) add("sort=${sort.param}")
                    if (category.trim().isNotEmpty() && category.trim() != "all") {
                        add("cat=${URLEncoder.encode(category.trim(), Charsets.UTF_8.name())}")
                    }
                    if (safePage > 1) add("page=$safePage")
                }.joinToString("&")
                if (params.isEmpty()) "$cleanBase/" else "$cleanBase/?$params"
            }
        }
    }

    fun imageHeadersFor(referer: String, targetUrl: String = ""): Map<String, String> {
        val creds = loadCredentials(targetUrl.ifBlank { referer })
        return buildMap {
            if (referer.startsWith("http://", true) || referer.startsWith("https://", true)) {
                put("Referer", referer)
            }
            put("User-Agent", creds.userAgent.ifBlank { BROWSER_UA })
            if (creds.cookie.isNotBlank()) put("Cookie", creds.cookie)
        }
    }

    suspend fun fetchList(
        baseUrl: String,
        siteName: String,
        tab: ExtCatalogTab,
        sort: ExtCatalogSort,
        period: ExtCatalogPeriod,
        query: String,
        page: Int = 1,
        category: String = "",
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val url = buildListUrl(baseUrl, tab, sort, period, query, page, category)
        val html = fetchHtml(siteName, url, baseUrl, client)
        parseListHtml(html, url, page.coerceAtLeast(1))
    }

    suspend fun fetchDetail(
        item: ExtCatalogItem,
        baseUrl: String,
        siteName: String,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogDetail = withContext(Dispatchers.IO) {
        val target = item.detailUrl.trim()
        require(isConfigured(target)) { "该条目缺少有效的详情页地址" }
        val html = fetchHtml(siteName, target, baseUrl, client)
        parseDetailHtml(html, item, target)
    }

    internal fun parseListHtml(
        html: String,
        pageUrl: String,
        page: Int,
    ): ExtCatalogPage {
        val doc = Jsoup.parse(html, pageUrl)

        // 策略 0：单独提取「近期更新」分区（若页面提供 .latest-section / [data-section=latest]）
        val cardSelectors = ".movie-list .item, .video-list .item, .grid-item, .catalog-item, .card, article, .box"
        val latestSeen = LinkedHashSet<String>()
        val latestItems = mutableListOf<ExtCatalogItem>()
        val latestContainers = doc.select(".latest-section, [data-section=latest]")
        for (container in latestContainers) {
            container.select(".item, .poster-item, .grid-item, .card, article").forEach { card ->
                if (card.selectFirst("img") == null || card.selectFirst("a[href]") == null) return@forEach
                val item = extractCardItem(card, pageUrl, forceLatest = true) ?: return@forEach
                val key = item.detailUrl.ifBlank { item.title }
                if (latestSeen.add(key)) latestItems += item
            }
        }

        // 策略 1：常见片库卡片容器（优先排除仅属于近期更新专区的条目，避免主推荐流重复）
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<ExtCatalogItem>()
        val candidates = doc.select(cardSelectors).filter { el ->
            el.selectFirst("img") != null &&
                el.selectFirst("a[href]") != null &&
                el.text().length <= 500 &&
                el.parents().none { p -> p.hasClass("latest-section") || p.attr("data-section").equals("latest", true) }
        }
        for (card in candidates) {
            val item = extractCardItem(card, pageUrl) ?: continue
            val key = item.detailUrl.ifBlank { item.title }
            if (seen.add(key)) items += item
        }

        // 若页面仅有一组卡片（无独立推荐流），则主列表回退复用 latestItems
        if (items.isEmpty() && latestItems.isNotEmpty()) {
            latestItems.forEach { item ->
                val key = item.detailUrl.ifBlank { item.title }
                if (seen.add(key)) items += item
            }
        }

        // 策略 2：若未命中标准卡片容器，退化解析包裹图片的锚点
        if (items.isEmpty()) {
            for (anchor in doc.select("a[href]:has(img)")) {
                val img = anchor.selectFirst("img") ?: continue
                val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                if (!href.startsWith("http://", true) && !href.startsWith("https://", true)) continue
                val cover = extractImageUrl(img, pageUrl)
                val title = anchor.attr("title").trim()
                    .ifBlank { img.attr("alt").trim() }
                    .ifBlank { anchor.text().replace(Regex("\\s+"), " ").trim() }
                if (title.length < 2 || cover.isBlank()) continue
                if (!seen.add(href)) continue
                val code = CODE_REGEX.find(title)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT).orEmpty()
                val parentText = anchor.parent()?.text().orEmpty()
                val date = DATE_REGEX.find(parentText)?.groupValues?.getOrNull(1).orEmpty()
                items += ExtCatalogItem(
                    id = href.hashCode().toString(),
                    code = code,
                    title = title,
                    date = date,
                    coverUrl = cover,
                    sampleUrls = extractSampleUrls(anchor, cover, pageUrl),
                    detailUrl = href,
                    referer = pageUrl,
                    hasSub = SUB_REGEX.containsMatchIn(title),
                )
            }
        }

        val hasNext = doc.select("a.pagination-next, a[rel=next], a[href]").any { a ->
            val cls = a.className()
            val rel = a.attr("rel")
            val text = a.text().trim()
            val href = a.attr("href")
            cls.contains("pagination-next", true) ||
                rel.equals("next", true) ||
                text.equals("下一页") ||
                text.equals("Next", true) ||
                Regex("[?&]page=${page + 1}(?:&|$)").containsMatchIn(href)
        }
        return ExtCatalogPage(
            items = items,
            page = page,
            hasNext = hasNext,
            pageUrl = pageUrl,
            latestItems = latestItems,
        )
    }

    internal fun parseDetailHtml(
        html: String,
        fallbackItem: ExtCatalogItem,
        pageUrl: String,
    ): ExtCatalogDetail {
        val doc = Jsoup.parse(html, pageUrl)
        val rawTitle = doc.selectFirst("h1, h2.title, .video-title, .detail-title")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .ifBlank { fallbackItem.title }
        val code = fallbackItem.code.ifBlank {
            CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT).orEmpty()
        }

        val metaPairs = mutableListOf<Pair<String, String>>()
        val seenKeys = HashSet<String>()
        for (block in doc.select(".panel-block, .meta-row, tr")) {
            val label = block.selectFirst("strong, th, .meta-label")?.text()
                ?.trim()?.trimEnd(':', '：').orEmpty()
            if (label.isEmpty() || label.length > 16 || !seenKeys.add(label)) continue
            val valueEl = block.selectFirst(".value, td, .meta-value")
            val value = valueEl?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                .ifBlank {
                    block.text().substringAfter(label).trim().trimStart(':', '：').trim()
                }
            if (value.isNotEmpty() && value.length <= 160 && value != label) {
                metaPairs += label to value
            }
        }
        for (dt in doc.select("dt")) {
            val label = dt.text().trim().trimEnd(':', '：')
            val value = dt.nextElementSibling()?.takeIf { it.tagName() == "dd" }
                ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (label.isNotEmpty() && value.isNotEmpty() && seenKeys.add(label)) {
                metaPairs += label to value
            }
        }

        val tags = doc.select(".tags a, .tag-list a, a[href*='/tags/'], a[href*='/genre/'], .chip")
            .map { it.text().trim() }
            .filter { it.length in 1..24 }
            .distinct()
            .take(18)

        val gallery = LinkedHashSet<String>()
        if (fallbackItem.coverUrl.isNotBlank()) gallery += fallbackItem.coverUrl
        doc.select(".video-cover, .cover img, meta[property='og:image']").forEach { el ->
            val u = if (el.tagName() == "meta") el.attr("content").trim() else extractImageUrl(el, pageUrl)
            if (u.startsWith("http://", true) || u.startsWith("https://", true)) gallery += u
        }
        fallbackItem.sampleUrls.forEach { if (it.startsWith("http", true)) gallery += it }
        doc.select(".preview-images a[href], .gallery a[href], .screenshots a[href]").forEach { a ->
            val href = a.absUrl("href").ifBlank { a.attr("href") }.trim()
            if (isImageUrl(href)) gallery += href
            a.selectFirst("img")?.let { img ->
                val src = extractImageUrl(img, pageUrl)
                if (src.startsWith("http", true)) gallery += src
            }
        }
        doc.select(".preview-images img, .gallery img, .screenshots img").forEach { img ->
            val src = extractImageUrl(img, pageUrl)
            if (src.startsWith("http", true)) gallery += src
        }

        val description = doc.selectFirst(".overview, .description, .summary, .video-desc")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .ifBlank { doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty() }
            .take(400)

        val magnets = parseMagnets(doc, html, rawTitle)

        // 解析详情页评分与人数（未命中时回退列表条目）
        val detailScoreText = doc.select(".score, .rating, .rate").joinToString(" ") { it.text() }
        val detailRatingAttr = doc.selectFirst("[data-rating]")?.attr("data-rating")?.trim().orEmpty()
        val detailRating = (detailRatingAttr.toFloatOrNull()
            ?: RATING_REGEX.find(detailScoreText)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ?: fallbackItem.rating)
            .let { if (it in 0.1f..10f) it else fallbackItem.rating }
        val detailCountText = doc.select(".rating-count, .score-count, .votes, .score, .rating")
            .joinToString(" ") { it.text() } + " " + metaPairs.joinToString(" ") { "${it.first} ${it.second}" }
        val detailCountAttr = doc.selectFirst("[data-rating-count]")?.attr("data-rating-count")?.trim().orEmpty()
        val detailRatingCount = (detailCountAttr.toIntOrNull()
            ?: RATING_COUNT_REGEX.find(detailCountText)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: fallbackItem.ratingCount)
            .coerceAtLeast(0)

        // 解析演职/主创卡片（去重）
        val actors = mutableListOf<ExtCatalogActor>()
        val seenActors = HashSet<String>()
        doc.select(".actor-list .actor, .actor-list a, .performers .item, .cast-list .item, .actors a, a[href*='/actors/']")
            .forEach { el ->
                val link = if (el.tagName() == "a") el else el.selectFirst("a[href]")
                val name = el.selectFirst(".name, .actor-name")?.text()?.trim().orEmpty()
                    .ifBlank { el.attr("title").trim() }
                    .ifBlank { el.text().replace(Regex("\\s+"), " ").trim() }
                if (name.isEmpty() || name.length > 28 || !seenActors.add(name)) return@forEach
                val avatar = el.selectFirst("img")?.let { extractImageUrl(it, pageUrl) }.orEmpty()
                val profile = link?.let { resolveUrl(it.attr("href").trim(), pageUrl) }.orEmpty()
                actors += ExtCatalogActor(name = name, avatarUrl = avatar, profileUrl = profile)
            }

        // 解析相关推荐条目
        val relatedItems = mutableListOf<ExtCatalogItem>()
        val seenRelated = HashSet<String>()
        seenRelated += pageUrl
        doc.select(".related-movies .item, .recommendations .item, .similar .item, [data-section=related] .item, [data-section=related] .poster-item")
            .forEach { card ->
                val rel = extractCardItem(card, pageUrl) ?: return@forEach
                val key = rel.detailUrl.ifBlank { rel.title }
                if (seenRelated.add(key)) relatedItems += rel
            }

        // 解析评论区
        val comments = mutableListOf<ExtCatalogComment>()
        doc.select(".comments .comment, .reviews .review, .review-item, [data-section=comments] .item")
            .forEach { el ->
                val content = el.selectFirst(".content, .comment-body, .review-text, p")
                    ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (content.length < 2) return@forEach
                val author = el.selectFirst(".author, .username, .user, strong")
                    ?.text()?.trim().orEmpty().ifBlank { "匿名用户" }.take(24)
                val cRating = el.attr("data-rating").toFloatOrNull()
                    ?: el.selectFirst(".score, .rating")?.text()?.let {
                        RATING_REGEX.find(it)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    } ?: 0f
                val cDate = el.selectFirst(".date, time, .time")?.text()?.let {
                    DATE_REGEX.find(it)?.groupValues?.getOrNull(1)
                } ?: DATE_REGEX.find(el.text())?.groupValues?.getOrNull(1).orEmpty()
                val likes = el.attr("data-likes").toIntOrNull()
                    ?: el.selectFirst(".likes, .like-count")?.text()?.let {
                        Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    } ?: 0
                comments += ExtCatalogComment(
                    author = author,
                    content = content.take(300),
                    rating = if (cRating in 0.1f..10f) cRating else 0f,
                    date = cDate,
                    likes = likes.coerceAtLeast(0),
                )
            }

        val mergedItem = fallbackItem.copy(
            code = code,
            title = rawTitle,
            coverUrl = gallery.firstOrNull().orEmpty(),
            sampleUrls = gallery.drop(1),
            detailUrl = pageUrl,
            referer = pageUrl,
            rating = detailRating,
            ratingCount = detailRatingCount,
        )
        return ExtCatalogDetail(
            item = mergedItem,
            metaPairs = metaPairs.take(12),
            tags = tags,
            galleryUrls = gallery.toList().take(24),
            description = description,
            magnets = magnets,
            rating = detailRating,
            ratingCount = detailRatingCount,
            actors = actors.take(16),
            relatedItems = relatedItems.take(16),
            comments = comments.take(30),
        )
    }

    internal fun parseMagnets(
        doc: org.jsoup.nodes.Document,
        rawHtml: String,
        fallbackTitle: String,
    ): List<ExtCatalogMagnet> {
        val seen = HashSet<String>()
        val result = mutableListOf<ExtCatalogMagnet>()

        // 优先解析带元信息的磁力卡片/表格行
        for (a in doc.select("a[href^=magnet:]")) {
            val href = a.attr("href").trim()
            if (!href.startsWith("magnet:", true)) continue
            val key = ResourceSearchService.extractInfoHash(href) ?: href.lowercase(Locale.ROOT)
            if (!seen.add(key)) continue
            val row = generateSequence(a.parent()) { it.parent() }
                .take(4)
                .firstOrNull { el ->
                    el.tagName() in setOf("tr", "li", "div", "article") &&
                        el.text().length in 4..600 &&
                        el.select("a[href^=magnet:]").size <= 2
                } ?: a.parent()
            val rowText = row?.text().orEmpty()
            val title = row?.selectFirst(".magnet-name, .name, .title, .filename")?.text()?.trim().orEmpty()
                .ifBlank { a.selectFirst(".name")?.text()?.trim().orEmpty() }
                .ifBlank { a.attr("title").trim() }
                .ifBlank {
                    a.text().trim().takeUnless { it.equals("下载", true) || it.equals("复制", true) || it.equals("magnet", true) }.orEmpty()
                }
                .ifBlank { fallbackTitle }
            val sizeText = row?.selectFirst(".meta, .size")?.text()?.let {
                SIZE_REGEX.find(it)?.groupValues?.getOrNull(1)
            } ?: SIZE_REGEX.find(rowText)?.groupValues?.getOrNull(1).orEmpty()
            val dateText = row?.selectFirst(".time, .date")?.text()?.let {
                DATE_REGEX.find(it)?.groupValues?.getOrNull(1)
            } ?: DATE_REGEX.find(rowText)?.groupValues?.getOrNull(1).orEmpty()
            val tags = row?.select(".tag, .badge, .label")
                ?.map { it.text().trim() }
                ?.filter { it.length in 1..12 }
                ?.distinct()
                ?.take(5)
                .orEmpty()
            val combined = (title + " " + tags.joinToString(" ")).lowercase(Locale.ROOT)
            val isHd = "hd" in combined || "1080" in combined || "4k" in combined || "2160" in combined || "高清" in combined
            val hasSub = "字幕" in combined || "中字" in combined || "sub" in combined || "chs" in combined || "-c" in combined
            result += ExtCatalogMagnet(
                title = title,
                magnet = href,
                sizeText = sizeText,
                dateText = dateText,
                tags = tags,
                isHd = isHd,
                hasSub = hasSub,
            )
        }

        // 兜底：扫描 HTML 内嵌的纯文本磁力链接
        if (result.isEmpty()) {
            MAGNET_REGEX.findAll(rawHtml).forEach { match ->
                val href = match.value.replace("&amp;", "&").trim()
                val key = ResourceSearchService.extractInfoHash(href) ?: href.lowercase(Locale.ROOT)
                if (seen.add(key)) {
                    result += ExtCatalogMagnet(title = fallbackTitle, magnet = href)
                }
            }
        }
        return result
    }

    private fun extractCardItem(card: Element, pageUrl: String, forceLatest: Boolean = false): ExtCatalogItem? {
        val anchor = card.select("a[href]").firstOrNull { a ->
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            href.startsWith("http://", true) || href.startsWith("https://", true)
        } ?: return null
        val detailUrl = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        val img = card.selectFirst("img") ?: return null
        val coverUrl = extractImageUrl(img, pageUrl)
        if (coverUrl.isBlank()) return null

        val codeEl = card.selectFirst(".code, .video-title strong, strong")
        val rawTitle = card.selectFirst(".video-title, .title, h2, h3, .name")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .ifBlank { anchor.attr("title").trim() }
            .ifBlank { img.attr("alt").trim() }
        if (rawTitle.isBlank()) return null

        val code = codeEl?.text()?.trim()?.let { CODE_REGEX.find(it)?.groupValues?.getOrNull(1) }
            ?: CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)
            ?: ""
        val date = card.selectFirst(".meta, .date, time")?.text()?.let {
            DATE_REGEX.find(it)?.groupValues?.getOrNull(1)
        } ?: DATE_REGEX.find(card.text())?.groupValues?.getOrNull(1).orEmpty()
        val badge = card.selectFirst(".badge, .tag, .label")?.text()?.trim()?.take(10).orEmpty()
        val samples = extractSampleUrls(card, coverUrl, pageUrl)

        val ratingAttr = card.attr("data-rating").trim()
        val ratingText = card.selectFirst(".score, .rating, .rate")?.text().orEmpty()
        val rating = (ratingAttr.toFloatOrNull()
            ?: RATING_REGEX.find(ratingText)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ?: 0f)
            .let { if (it in 0.1f..10f) it else 0f }

        val countAttr = card.attr("data-rating-count").trim()
        val countText = card.select(".rating-count, .score-count, .votes, .score, .rating").joinToString(" ") { it.text() }
        val ratingCount = (countAttr.toIntOrNull()
            ?: RATING_COUNT_REGEX.find(countText)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: 0)
            .coerceAtLeast(0)

        val category = card.attr("data-category").trim()
            .ifBlank { card.selectFirst(".category")?.text()?.trim().orEmpty() }
            .take(16)
        val hasSub = card.attr("data-sub").equals("true", true) ||
            card.select(".badge, .tag, .label, .sub").any { SUB_REGEX.containsMatchIn(it.text()) } ||
            SUB_REGEX.containsMatchIn(rawTitle)

        return ExtCatalogItem(
            id = detailUrl.hashCode().toString(),
            code = code.uppercase(Locale.ROOT),
            title = rawTitle,
            date = date,
            badge = badge,
            coverUrl = coverUrl,
            sampleUrls = samples,
            detailUrl = detailUrl,
            referer = pageUrl,
            rating = rating,
            ratingCount = ratingCount,
            hasSub = hasSub,
            category = category,
            isLatest = forceLatest || card.attr("data-latest").equals("true", true),
        )
    }

    private fun extractImageUrl(img: Element, pageUrl: String): String {
        val raw = listOf("data-src", "data-original", "data-lazy-src", "src")
            .firstNotNullOfOrNull { attr ->
                img.attr(attr).trim().takeIf { it.isNotEmpty() && !it.startsWith("data:", true) }
            }.orEmpty()
        if (raw.isEmpty()) return ""
        return when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            raw.startsWith("//") -> "https:$raw"
            else -> runCatching { URI(pageUrl).resolve(raw).toString() }.getOrDefault("")
        }
    }

    private fun extractSampleUrls(container: Element, coverUrl: String, pageUrl: String): List<String> {
        val urls = LinkedHashSet<String>()
        listOf("data-samples", "data-previews", "data-gallery").forEach { attr ->
            val raw = container.attr(attr).ifBlank { container.selectFirst("[$attr]")?.attr(attr).orEmpty() }
            if (raw.isNotBlank()) {
                raw.split(",", "|", ";").forEach { part ->
                    val resolved = resolveUrl(part.trim(), pageUrl)
                    if (resolved.startsWith("http", true) && resolved != coverUrl) urls += resolved
                }
            }
        }
        container.select("img").forEach { img ->
            val resolved = extractImageUrl(img, pageUrl)
            if (resolved.startsWith("http", true) && resolved != coverUrl) urls += resolved
        }
        return urls.toList().take(12)
    }

    private fun resolveUrl(raw: String, pageUrl: String): String = when {
        raw.isEmpty() -> ""
        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
        raw.startsWith("//") -> "https:$raw"
        else -> runCatching { URI(pageUrl).resolve(raw).toString() }.getOrDefault("")
    }

    private fun isImageUrl(url: String): Boolean {
        val clean = url.substringBefore('?').lowercase(Locale.ROOT)
        return clean.endsWith(".jpg") || clean.endsWith(".jpeg") || clean.endsWith(".png") || clean.endsWith(".webp")
    }

    private fun loadCredentials(url: String): SiteRequestCredentials {
        val saved = runCatching { ResourceSourcePrefs.loadSiteVerification(url) }.getOrNull()
        return if (saved == null) SiteRequestCredentials()
        else SiteRequestCredentials(cookie = saved.cookie, userAgent = saved.userAgent)
    }

    private suspend fun fetchHtml(
        siteName: String,
        url: String,
        baseUrl: String,
        client: OkHttpClient,
    ): String {
        val creds = loadCredentials(url.ifBlank { baseUrl })
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", creds.userAgent.ifBlank { BROWSER_UA })
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        if (creds.cookie.isNotBlank()) {
            reqBuilder.header("Cookie", creds.cookie)
        }
        return CancellableHttp.use(client.newCall(reqBuilder.build())) { res, job ->
            val body = res.body?.byteStream()?.use { input ->
                try {
                    BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }
                        .toString(Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    error("响应内容超过 4 MB 上限")
                }
            }.orEmpty()
            if (ResourceSearchService.isAntiBotResponse(res.code, body)) {
                throw ResourceVerificationRequiredException(
                    siteName = siteName,
                    verifyUrl = url,
                    message = ResourceSearchService.ANTI_BOT_MESSAGE,
                )
            }
            if (res.code == 429 || ResourceSearchService.isRateLimitedResponse(body)) {
                error("请求过于频繁，请稍后重试")
            }
            if (!res.isSuccessful) error("HTTP ${res.code}（可检查站点地址或点击网页验证）")
            body
        }
    }
}

/** 扩展片库条目 JSON 编解码与本地足迹/收藏持久化。 */
internal object ExtCatalogItemCodec {
    fun encodeList(items: List<ExtCatalogItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            val samples = JSONArray()
            item.sampleUrls.forEach { samples.put(it) }
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("code", item.code)
                    .put("title", item.title)
                    .put("date", item.date)
                    .put("badge", item.badge)
                    .put("coverUrl", item.coverUrl)
                    .put("sampleUrls", samples)
                    .put("detailUrl", item.detailUrl)
                    .put("referer", item.referer)
                    .put("rating", item.rating.toDouble())
                    .put("ratingCount", item.ratingCount)
                    .put("hasSub", item.hasSub)
                    .put("category", item.category)
                    .put("isLatest", item.isLatest),
            )
        }
        return arr.toString()
    }

    fun decodeList(json: String): List<ExtCatalogItem> {
        if (json.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isEmpty()) continue
                val sampleArr = obj.optJSONArray("sampleUrls")
                val samples = buildList {
                    if (sampleArr != null) {
                        for (j in 0 until sampleArr.length()) {
                            val u = sampleArr.optString(j).trim()
                            if (u.isNotEmpty()) add(u)
                        }
                    }
                }
                add(
                    ExtCatalogItem(
                        id = obj.optString("id").ifBlank { title.hashCode().toString() },
                        code = obj.optString("code"),
                        title = title,
                        date = obj.optString("date"),
                        badge = obj.optString("badge"),
                        coverUrl = obj.optString("coverUrl"),
                        sampleUrls = samples,
                        detailUrl = obj.optString("detailUrl"),
                        referer = obj.optString("referer"),
                        rating = obj.optDouble("rating", 0.0).toFloat().takeIf { it in 0.1f..10f } ?: 0f,
                        ratingCount = obj.optInt("ratingCount", 0).coerceAtLeast(0),
                        hasSub = obj.optBoolean("hasSub", false),
                        category = obj.optString("category"),
                        isLatest = obj.optBoolean("isLatest", false),
                    ),
                )
            }
        }
    }
}

object ExtCatalogStore {
    private const val MAX_HISTORY = 80
    private const val MAX_FAVORITES = 120

    fun loadHistory(): List<ExtCatalogItem> =
        ExtCatalogItemCodec.decodeList(ResourceSourcePrefs.loadExtCatalogHistoryJson())

    fun recordHistory(item: ExtCatalogItem) {
        val key = item.storageKey
        val next = (listOf(item) + loadHistory().filterNot { it.storageKey == key }).take(MAX_HISTORY)
        ResourceSourcePrefs.saveExtCatalogHistoryJson(ExtCatalogItemCodec.encodeList(next))
    }

    fun clearHistory() {
        ResourceSourcePrefs.saveExtCatalogHistoryJson("")
    }

    fun loadFavorites(): List<ExtCatalogItem> =
        ExtCatalogItemCodec.decodeList(ResourceSourcePrefs.loadExtCatalogFavoritesJson())

    fun isFavorite(item: ExtCatalogItem): Boolean =
        loadFavorites().any { it.storageKey == item.storageKey }

    fun toggleFavorite(item: ExtCatalogItem): Boolean {
        val key = item.storageKey
        val current = loadFavorites()
        val exists = current.any { it.storageKey == key }
        val next = if (exists) {
            current.filterNot { it.storageKey == key }
        } else {
            (listOf(item) + current).take(MAX_FAVORITES)
        }
        ResourceSourcePrefs.saveExtCatalogFavoritesJson(ExtCatalogItemCodec.encodeList(next))
        return !exists
    }
}
