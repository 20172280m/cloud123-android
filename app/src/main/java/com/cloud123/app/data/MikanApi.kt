package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

data class MikanSeason(
    val year: Int,
    val season: String,
) {
    val label: String get() = "$year $season"
}

data class MikanBangumi(
    val id: String,
    val title: String,
    val coverUrl: String,
    val updateText: String = "",
    val detailUrl: String = "",
    val dayOfWeek: Int = -1,
)

data class MikanDayGroup(
    val dayOfWeek: Int,
    val label: String,
    val items: List<MikanBangumi>,
)

data class MikanHomeData(
    val currentSeason: MikanSeason?,
    val seasons: List<MikanSeason>,
    val dayGroups: List<MikanDayGroup>,
)

data class MikanSubgroup(
    val id: String,
    val name: String,
)

data class MikanEpisode(
    val id: String,
    val title: String,
    val magnet: String,
    val sizeText: String = "",
    val dateText: String = "",
    val subgroupId: String = "",
    val subgroupName: String = "",
    val detailUrl: String = "",
)

data class MikanBangumiDetail(
    val id: String,
    val title: String,
    val coverUrl: String,
    val description: String = "",
    val infoLines: List<String> = emptyList(),
    val subgroups: List<MikanSubgroup> = emptyList(),
    val episodes: List<MikanEpisode> = emptyList(),
    val detailUrl: String = "",
)

data class MikanSearchResult(
    val query: String,
    val bangumis: List<MikanBangumi>,
    val episodes: List<MikanEpisode>,
    val pageUrl: String,
    val warning: String = "",
)

enum class MikanTagKind { RESOLUTION, SOURCE, SUBTITLE, CODEC, CONTAINER }

data class MikanReleaseTag(
    val label: String,
    val kind: MikanTagKind,
)

private val TAG_RES_4K = Regex("(?i)(?<![A-Za-z0-9])(2160p|3840x2160|4k|uhd)(?![A-Za-z0-9])")
private val TAG_RES_2K = Regex("(?i)(?<![A-Za-z0-9])(1440p|2560x1440|2k)(?![A-Za-z0-9])")
private val TAG_RES_1080 = Regex("(?i)(?<![A-Za-z0-9])(1080p|1920x1080)(?![A-Za-z0-9])")
private val TAG_RES_720 = Regex("(?i)(?<![A-Za-z0-9])(720p|1280x720)(?![A-Za-z0-9])")
private val TAG_RES_480 = Regex("(?i)(?<![A-Za-z0-9])480p(?![A-Za-z0-9])")

private val TAG_SRC_BD_REMUX = Regex("(?i)(?<![A-Za-z0-9])(bd[ .-]?remux|blu[ .-]?ray[ .-]?remux)(?![A-Za-z0-9])")
private val TAG_SRC_BDRIP = Regex("(?i)(?<![A-Za-z0-9])(bd[ .-]?rip|blu[ .-]?ray|bdmv|bd)(?![A-Za-z0-9])")
private val TAG_SRC_WEBRIP = Regex("(?i)(?<![A-Za-z0-9])web[ .-]?rip(?![A-Za-z0-9])")
private val TAG_SRC_WEBDL = Regex("(?i)(?<![A-Za-z0-9])web[ .-]?dl(?![A-Za-z0-9])")
private val TAG_SRC_HDTV = Regex("(?i)(?<![A-Za-z0-9])hdtv(?![A-Za-z0-9])")
private val TAG_SRC_DVDRIP = Regex("(?i)(?<![A-Za-z0-9])dvd[ .-]?rip(?![A-Za-z0-9])")

private val TAG_SUB_BOTH = Regex("(?i)(简繁|繁简|简日[&/._+ -]*繁日|chs[&/._+ -]*cht|cht[&/._+ -]*chs|gb[&/._+ -]*big5|sc[&/._+ -]*tc)")
private val TAG_SUB_JPSC = Regex("(?i)(简日|jpsc|sc[&/._+ -]*jp|chs[&/._+ -]*jp|gb[&/._+ -]*jp)")
private val TAG_SUB_JPTC = Regex("(?i)(繁日|jptc|tc[&/._+ -]*jp|cht[&/._+ -]*jp|big5[&/._+ -]*jp)")
private val TAG_SUB_CHS = Regex("(?i)(简中|简体|(?<![A-Za-z0-9])(chs|gb|sc)(?![A-Za-z0-9]))")
private val TAG_SUB_CHT = Regex("(?i)(繁中|繁体|(?<![A-Za-z0-9])(cht|big5|tc)(?![A-Za-z0-9]))")
private val TAG_SUB_BILINGUAL = Regex("双语|中字|中文")
private val TAG_SUB_RAW = Regex("(?i)(无字|(?<![A-Za-z0-9])raws?(?![A-Za-z0-9]))")
private val TAG_DUB_JP = Regex("(?i)(日配|japanese[ ._-]*dub)")
private val TAG_DUB_CN = Regex("(?i)(国配|中配|chinese[ ._-]*dub)")

private val TAG_CODEC_HEVC = Regex("(?i)(?<![A-Za-z0-9])(hevc|h\\.?265|x265)(?![A-Za-z0-9])")
private val TAG_CODEC_AVC = Regex("(?i)(?<![A-Za-z0-9])(avc|h\\.?264|x264)(?![A-Za-z0-9])")
private val TAG_CODEC_AV1 = Regex("(?i)(?<![A-Za-z0-9])av1(?![A-Za-z0-9])")
private val TAG_CODEC_10BIT = Regex("(?i)(?<![A-Za-z0-9])(10|12)[ .-]?bit(?![A-Za-z0-9])")
private val TAG_CODEC_HDR = Regex("(?i)(?<![A-Za-z0-9])(hdr10\\+?|hdr)(?![A-Za-z0-9])")
private val TAG_CODEC_DV = Regex("(?i)(?<![A-Za-z0-9])(dovi|dolby[ ._-]*vision)(?![A-Za-z0-9])")

private val TAG_CTN_MP4 = Regex("(?i)(?<![A-Za-z0-9])mp4(?![A-Za-z0-9])")
private val TAG_CTN_MKV = Regex("(?i)(?<![A-Za-z0-9])mkv(?![A-Za-z0-9])")

/** 从蜜柑番剧资源标题中识别清晰度、片源、字幕/配音、视频编码与封装格式标签（按展示顺序去重）。 */
internal fun parseMikanReleaseTags(title: String): List<MikanReleaseTag> {
    if (title.isBlank()) return emptyList()
    val tags = mutableListOf<MikanReleaseTag>()

    when {
        TAG_RES_4K.containsMatchIn(title) -> tags += MikanReleaseTag("4K", MikanTagKind.RESOLUTION)
        TAG_RES_2K.containsMatchIn(title) -> tags += MikanReleaseTag("1440P", MikanTagKind.RESOLUTION)
        TAG_RES_1080.containsMatchIn(title) -> tags += MikanReleaseTag("1080P", MikanTagKind.RESOLUTION)
        TAG_RES_720.containsMatchIn(title) -> tags += MikanReleaseTag("720P", MikanTagKind.RESOLUTION)
        TAG_RES_480.containsMatchIn(title) -> tags += MikanReleaseTag("480P", MikanTagKind.RESOLUTION)
    }

    when {
        TAG_SRC_BD_REMUX.containsMatchIn(title) -> tags += MikanReleaseTag("BD Remux", MikanTagKind.SOURCE)
        TAG_SRC_BDRIP.containsMatchIn(title) -> tags += MikanReleaseTag("BDRip", MikanTagKind.SOURCE)
        TAG_SRC_WEBRIP.containsMatchIn(title) -> tags += MikanReleaseTag("WEB-Rip", MikanTagKind.SOURCE)
        TAG_SRC_WEBDL.containsMatchIn(title) -> tags += MikanReleaseTag("WEB-DL", MikanTagKind.SOURCE)
        TAG_SRC_HDTV.containsMatchIn(title) -> tags += MikanReleaseTag("HDTV", MikanTagKind.SOURCE)
        TAG_SRC_DVDRIP.containsMatchIn(title) -> tags += MikanReleaseTag("DVDRip", MikanTagKind.SOURCE)
    }

    when {
        TAG_SUB_BOTH.containsMatchIn(title) -> tags += MikanReleaseTag("简繁", MikanTagKind.SUBTITLE)
        TAG_SUB_JPSC.containsMatchIn(title) -> tags += MikanReleaseTag("简日", MikanTagKind.SUBTITLE)
        TAG_SUB_JPTC.containsMatchIn(title) -> tags += MikanReleaseTag("繁日", MikanTagKind.SUBTITLE)
        TAG_SUB_CHS.containsMatchIn(title) -> tags += MikanReleaseTag("简中", MikanTagKind.SUBTITLE)
        TAG_SUB_CHT.containsMatchIn(title) -> tags += MikanReleaseTag("繁中", MikanTagKind.SUBTITLE)
        TAG_SUB_BILINGUAL.containsMatchIn(title) -> tags += MikanReleaseTag("中字", MikanTagKind.SUBTITLE)
        TAG_SUB_RAW.containsMatchIn(title) -> tags += MikanReleaseTag("无字", MikanTagKind.SUBTITLE)
    }
    when {
        TAG_DUB_JP.containsMatchIn(title) -> tags += MikanReleaseTag("日配", MikanTagKind.SUBTITLE)
        TAG_DUB_CN.containsMatchIn(title) -> tags += MikanReleaseTag("国配", MikanTagKind.SUBTITLE)
    }

    when {
        TAG_CODEC_HEVC.containsMatchIn(title) -> tags += MikanReleaseTag("HEVC", MikanTagKind.CODEC)
        TAG_CODEC_AVC.containsMatchIn(title) -> tags += MikanReleaseTag("AVC", MikanTagKind.CODEC)
        TAG_CODEC_AV1.containsMatchIn(title) -> tags += MikanReleaseTag("AV1", MikanTagKind.CODEC)
    }
    TAG_CODEC_10BIT.find(title)?.let { m ->
        tags += MikanReleaseTag("${m.groupValues[1]}bit", MikanTagKind.CODEC)
    }
    if (TAG_CODEC_DV.containsMatchIn(title)) {
        tags += MikanReleaseTag("DV", MikanTagKind.CODEC)
    } else if (TAG_CODEC_HDR.containsMatchIn(title)) {
        tags += MikanReleaseTag("HDR", MikanTagKind.CODEC)
    }

    when {
        TAG_CTN_MP4.containsMatchIn(title) -> tags += MikanReleaseTag("MP4", MikanTagKind.CONTAINER)
        TAG_CTN_MKV.containsMatchIn(title) -> tags += MikanReleaseTag("MKV", MikanTagKind.CONTAINER)
    }

    return tags.distinctBy { it.label }
}

/**
 * 蜜柑计划（Mikan Project）公开页面与 RSS 解析客户端：
 * - 首页/季度番剧表：`{base}/` 与 `{base}/Home/BangumiCoverFlowByDayOfWeek`
 * - 番剧搜索：`{base}/Home/Search`（包含相关番剧封面 + 磁力列表，超 8MB 自动降级 RSS 搜索）
 * - 番剧详情：`{base}/Home/Bangumi/{id}`（海报、简介、放送信息、字幕组筛选与剧集磁力）
 */
object MikanApi {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    private const val MAX_PAGE_BYTES = 3 * 1024 * 1024
    private const val MAX_SEARCH_HTML_BYTES = 8 * 1024 * 1024
    private const val DEFAULT_MIKAN_BASE = "https://mikanime.tv"
    private const val ALT_MIKAN_BASE = "https://mikanani.me"

    /** 短期内存记忆本次启动已连通的官方域名，避免后续请求先撞超时再回退。 */
    @Volatile
    private var lastWorkingBase: String? = null

    fun clearPreferredBase() {
        lastWorkingBase = null
    }

    private data class FetchedPage(val body: String, val effectiveBaseUrl: String)

    private val SIZE_REGEX = Regex("(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
    private val DATE_REGEX = Regex("(\\d{4}[/-]\\d{2}[/-]\\d{2}(?:\\s+\\d{2}:\\d{2})?)")
    private val HASH40_REGEX = Regex("([0-9a-fA-F]{40})")
    private val BG_URL_REGEX = Regex("""url\(['"]?([^'")]+)['"]?\)""", RegexOption.IGNORE_CASE)
    private val BANGUMI_ID_REGEX = Regex("/Home/Bangumi/(\\d+)", RegexOption.IGNORE_CASE)

    fun dayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        0 -> "周日"
        7 -> "剧场版"
        8 -> "OVA"
        else -> "其他"
    }

    /** 展示顺序：周一至周日，随后剧场版与 OVA。 */
    private val DAY_ORDER = listOf(1, 2, 3, 4, 5, 6, 0, 7, 8)

    suspend fun fetchHome(
        baseUrl: String,
        client: OkHttpClient = AppGraph.http,
    ): MikanHomeData = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBase(baseUrl)
        val page = fetchTextWithFallback(cleanBase, "/", client, MAX_PAGE_BYTES)
        parseMikanHomeHtml(page.body, page.effectiveBaseUrl)
    }

    suspend fun fetchSeason(
        baseUrl: String,
        year: Int,
        season: String,
        client: OkHttpClient = AppGraph.http,
    ): List<MikanDayGroup> = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBase(baseUrl)
        val encodedSeason = URLEncoder.encode(season.trim(), Charsets.UTF_8.name())
        val path = "/Home/BangumiCoverFlowByDayOfWeek?year=$year&seasonStr=$encodedSeason"
        val page = fetchTextWithFallback(cleanBase, path, client, MAX_PAGE_BYTES)
        parseMikanDayGroups(page.body, page.effectiveBaseUrl)
    }

    suspend fun search(
        baseUrl: String,
        query: String,
        client: OkHttpClient = AppGraph.http,
    ): MikanSearchResult = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBase(baseUrl)
        val trimmed = query.trim()
        require(trimmed.isNotEmpty()) { "请输入搜索关键词" }
        val encoded = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
        val searchPath = "/Home/Search?searchstr=$encoded"
        val rssPath = "/RSS/Search?searchstr=$encoded"
        val searchUrl = "$cleanBase$searchPath"
        try {
            val page = fetchTextWithFallback(cleanBase, searchPath, client, MAX_SEARCH_HTML_BYTES)
            parseMikanSearchHtml(page.body, page.effectiveBaseUrl, trimmed, "${page.effectiveBaseUrl}$searchPath")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (err.message?.contains("过大") == true || err.message?.contains("安全验证") == true) {
                if (err.message?.contains("安全验证") == true) throw err
                val rssPage = fetchTextWithFallback(cleanBase, rssPath, client, MAX_PAGE_BYTES)
                val items = parseMikanRssSearchXml(rssPage.body, rssPage.effectiveBaseUrl)
                MikanSearchResult(
                    query = trimmed,
                    bangumis = emptyList(),
                    episodes = items,
                    pageUrl = "${rssPage.effectiveBaseUrl}$searchPath",
                    warning = "网页搜索结果体积较大，已自动切换轻量 RSS 返回 ${items.size} 条磁力结果",
                )
            } else {
                // 网页搜索失败时尝试轻量 RSS 兜底
                val rssResult = runCatching {
                    val rssPage = fetchTextWithFallback(cleanBase, rssPath, client, MAX_PAGE_BYTES)
                    rssPage to parseMikanRssSearchXml(rssPage.body, rssPage.effectiveBaseUrl)
                }
                val pair = rssResult.getOrNull()
                if (pair != null && pair.second.isNotEmpty()) {
                    MikanSearchResult(
                        query = trimmed,
                        bangumis = emptyList(),
                        episodes = pair.second,
                        pageUrl = "${pair.first.effectiveBaseUrl}$searchPath",
                        warning = "网页搜索异常（${err.message ?: "超时"}），已改用 RSS 返回磁力结果",
                    )
                } else {
                    throw err
                }
            }
        }
    }

    suspend fun fetchDetail(
        baseUrl: String,
        bangumiId: String,
        client: OkHttpClient = AppGraph.http,
    ): MikanBangumiDetail = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBase(baseUrl)
        val cleanId = bangumiId.trim()
        require(cleanId.all(Char::isDigit) && cleanId.isNotEmpty()) { "无效的番剧 ID" }
        val path = "/Home/Bangumi/$cleanId"
        val page = fetchTextWithFallback(cleanBase, path, client, MAX_PAGE_BYTES)
        parseMikanDetailHtml(page.body, page.effectiveBaseUrl, cleanId, "${page.effectiveBaseUrl}$path")
    }

    internal fun parseMikanHomeHtml(html: String, baseUrl: String): MikanHomeData {
        val doc = Jsoup.parse(html, baseUrl)
        val seasons = mutableListOf<MikanSeason>()
        val seen = linkedSetOf<String>()
        for (el in doc.select("a[data-year][data-season]")) {
            val year = el.attr("data-year").trim().toIntOrNull() ?: continue
            val season = el.attr("data-season").trim()
            if (season.isEmpty()) continue
            val key = "$year-$season"
            if (seen.add(key)) {
                seasons += MikanSeason(year, season)
            }
        }
        val currentText = doc.selectFirst(".sk-col.date-text, .navbar-nav .date-text")?.text().orEmpty()
        val currentMatch = Regex("(\\d{4})\\s*(春|夏|秋|冬)").find(currentText)
        val currentSeason = currentMatch?.let {
            MikanSeason(it.groupValues[1].toInt(), it.groupValues[2])
        } ?: seasons.firstOrNull()
        val groups = parseMikanDayGroups(html, baseUrl)
        return MikanHomeData(
            currentSeason = currentSeason,
            seasons = seasons,
            dayGroups = groups,
        )
    }

    internal fun parseMikanDayGroups(html: String, baseUrl: String): List<MikanDayGroup> {
        val doc = Jsoup.parse(html, baseUrl)
        val byDay = linkedMapOf<Int, MutableList<MikanBangumi>>()
        val sections = doc.select("div.sk-bangumi[data-dayofweek]")
        for (section in sections) {
            val day = section.attr("data-dayofweek").trim().toIntOrNull() ?: continue
            val list = byDay.getOrPut(day) { mutableListOf() }
            val seenIds = list.mapTo(mutableSetOf()) { it.id }
            for (li in section.select("ul.an-ul > li")) {
                val span = li.selectFirst("span[data-bangumiid]") ?: li.selectFirst("span[data-src]")
                val link = li.selectFirst("a.an-text[href]") ?: li.selectFirst("a[href*=/Home/Bangumi/]")
                val id = span?.attr("data-bangumiid")?.trim().orEmpty()
                    .ifBlank { BANGUMI_ID_REGEX.find(link?.attr("href").orEmpty())?.groupValues?.getOrNull(1).orEmpty() }
                if (id.isEmpty() || !seenIds.add(id)) continue
                val title = link?.attr("title")?.trim().orEmpty()
                    .ifBlank { link?.text()?.trim().orEmpty() }
                if (title.isEmpty()) continue
                val rawSrc = span?.attr("data-src")?.trim().orEmpty()
                    .ifBlank { li.selectFirst("img")?.attr("src")?.trim().orEmpty() }
                val cover = resolveUrl(baseUrl, rawSrc)
                val updateText = li.selectFirst("div.date-text")?.text()?.trim().orEmpty()
                val detailUrl = resolveUrl(baseUrl, link?.attr("href").orEmpty().ifBlank { "/Home/Bangumi/$id" })
                list += MikanBangumi(
                    id = id,
                    title = title,
                    coverUrl = cover,
                    updateText = updateText,
                    detailUrl = detailUrl,
                    dayOfWeek = day,
                )
            }
        }
        val ordered = mutableListOf<MikanDayGroup>()
        for (day in DAY_ORDER) {
            val items = byDay.remove(day).orEmpty()
            if (items.isNotEmpty()) ordered += MikanDayGroup(day, dayLabel(day), items)
        }
        for ((day, items) in byDay) {
            if (items.isNotEmpty()) ordered += MikanDayGroup(day, dayLabel(day), items)
        }
        return ordered
    }

    internal fun parseMikanSearchHtml(
        html: String,
        baseUrl: String,
        query: String,
        pageUrl: String,
    ): MikanSearchResult {
        val doc = Jsoup.parse(html, baseUrl)
        val bangumis = mutableListOf<MikanBangumi>()
        val seenBg = mutableSetOf<String>()
        for (li in doc.select("ul.an-ul > li")) {
            val anchor = li.selectFirst("a[href*=/Home/Bangumi/]") ?: continue
            val href = anchor.attr("href").trim()
            val id = BANGUMI_ID_REGEX.find(href)?.groupValues?.getOrNull(1).orEmpty()
            if (id.isEmpty() || !seenBg.add(id)) continue
            val titleEl = li.selectFirst(".an-text")
            val title = titleEl?.attr("title")?.trim().orEmpty()
                .ifBlank { titleEl?.text()?.trim().orEmpty() }
                .ifBlank { anchor.text().trim() }
            if (title.isEmpty()) continue
            val rawSrc = li.selectFirst("span[data-src]")?.attr("data-src")?.trim().orEmpty()
                .ifBlank { li.selectFirst("img")?.attr("src")?.trim().orEmpty() }
            bangumis += MikanBangumi(
                id = id,
                title = title,
                coverUrl = resolveUrl(baseUrl, rawSrc),
                updateText = li.selectFirst("div.date-text")?.text()?.trim().orEmpty(),
                detailUrl = resolveUrl(baseUrl, href),
            )
        }

        val episodes = mutableListOf<MikanEpisode>()
        val seenMagnet = mutableSetOf<String>()
        for (row in doc.select("table tr")) {
            val ep = parseEpisodeRow(row, baseUrl, subgroupId = "", subgroupName = "") ?: continue
            if (seenMagnet.add(ep.magnetKey())) {
                episodes += ep
            }
        }
        return MikanSearchResult(
            query = query,
            bangumis = bangumis,
            episodes = episodes,
            pageUrl = pageUrl,
        )
    }

    internal fun parseMikanRssSearchXml(xml: String, baseUrl: String): List<MikanEpisode> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val nodes = doc.getElementsByTagName("item")
        val items = mutableListOf<MikanEpisode>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val title = el.getElementsByTagName("title").item(0)?.textContent?.trim().orEmpty()
            if (title.isEmpty()) continue
            val link = el.getElementsByTagName("link").item(0)?.textContent?.trim().orEmpty()
            val enclosureUrl = (el.getElementsByTagName("enclosure").item(0) as? Element)?.getAttribute("url").orEmpty()
            val hash = HASH40_REGEX.find(link)?.groupValues?.getOrNull(1)
                ?: HASH40_REGEX.find(enclosureUrl)?.groupValues?.getOrNull(1)
                ?: continue
            val magnet = "magnet:?xt=urn:btih:${hash.lowercase(Locale.ROOT)}"
            val lengthAttr = (el.getElementsByTagName("enclosure").item(0) as? Element)?.getAttribute("length")?.toLongOrNull()
                ?: el.getElementsByTagName("contentLength").item(0)?.textContent?.trim()?.toLongOrNull()
                ?: 0L
            val pubDate = el.getElementsByTagName("pubDate").item(0)?.textContent?.trim().orEmpty()
            items += MikanEpisode(
                id = hash.lowercase(Locale.ROOT),
                title = title,
                magnet = magnet,
                sizeText = if (lengthAttr > 0L) formatSize(lengthAttr) else "",
                dateText = DATE_REGEX.find(pubDate.replace('T', ' '))?.groupValues?.getOrNull(1).orEmpty(),
                detailUrl = resolveUrl(baseUrl, link),
            )
        }
        return items
    }

    internal fun parseMikanDetailHtml(
        html: String,
        baseUrl: String,
        bangumiId: String,
        pageUrl: String,
    ): MikanBangumiDetail {
        val doc = Jsoup.parse(html, baseUrl)
        val posterStyle = doc.selectFirst("div.bangumi-poster")?.attr("style").orEmpty()
        val rawPoster = BG_URL_REGEX.find(posterStyle)?.groupValues?.getOrNull(1).orEmpty()
            .ifBlank { doc.selectFirst("div.bangumi-poster img")?.attr("src").orEmpty() }
        val coverUrl = resolveUrl(baseUrl, rawPoster)

        val titleEl = doc.selectFirst("p.bangumi-title")
        val title = titleEl?.ownText()?.trim().orEmpty()
            .ifBlank { titleEl?.text()?.trim().orEmpty() }
            .ifBlank { doc.title().substringBefore("-").trim() }
        val description = doc.selectFirst("p.header2-desc")?.text()?.trim().orEmpty()
        val infoLines = doc.select("p.bangumi-info").mapNotNull { p ->
            p.text().replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }
        }

        val subgroups = mutableListOf<MikanSubgroup>()
        val episodes = mutableListOf<MikanEpisode>()
        val seenSubgroups = mutableSetOf<String>()
        val subgroupHeaders = doc.select("div.subgroup-text[id]")
        for (header in subgroupHeaders) {
            val sgId = header.attr("id").trim()
            val sgName = header.select("a")
                .firstOrNull { !it.hasClass("mikan-rss") && it.text().isNotBlank() && it.text().trim() != "订阅" && it.text().trim() != "已订阅" }
                ?.text()?.trim().orEmpty()
                .ifBlank {
                    header.ownText().trim()
                        .removeSuffix("已订阅").removeSuffix("订阅").trim()
                }
                .ifBlank { "字幕组 $sgId" }
            if (sgId.isNotEmpty() && seenSubgroups.add(sgId)) {
                subgroups += MikanSubgroup(sgId, sgName)
            }
            // 向后遍历兄弟元素找到该字幕组对应的剧集表
            var sibling = header.nextElementSibling()
            while (sibling != null && !sibling.hasClass("subgroup-text")) {
                if (sibling.tagName().equals("table", ignoreCase = true) || sibling.selectFirst("table") != null) {
                    val table = if (sibling.tagName().equals("table", ignoreCase = true)) sibling else sibling.selectFirst("table")!!
                    for (row in table.select("tr")) {
                        val ep = parseEpisodeRow(row, baseUrl, sgId, sgName) ?: continue
                        episodes += ep
                    }
                    break
                }
                sibling = sibling.nextElementSibling()
            }
        }
        // 兜底：如果没有 div.subgroup-text 结构，直接解析页面中的所有 table tr
        if (episodes.isEmpty()) {
            for (row in doc.select("table tr")) {
                val ep = parseEpisodeRow(row, baseUrl, "", "") ?: continue
                episodes += ep
            }
        }
        return MikanBangumiDetail(
            id = bangumiId,
            title = title,
            coverUrl = coverUrl,
            description = description,
            infoLines = infoLines,
            subgroups = subgroups,
            episodes = episodes,
            detailUrl = pageUrl,
        )
    }

    private fun parseEpisodeRow(
        row: org.jsoup.nodes.Element,
        baseUrl: String,
        subgroupId: String,
        subgroupName: String,
    ): MikanEpisode? {
        val titleAnchor = row.selectFirst("a.magnet-link-wrap") ?: return null
        val title = titleAnchor.text().trim()
        if (title.isEmpty()) return null
        val rawMagnet = row.selectFirst("a[data-clipboard-text^=magnet:]")?.attr("data-clipboard-text")?.trim().orEmpty()
            .ifBlank { row.selectFirst("a[href^=magnet:]")?.attr("href")?.trim().orEmpty() }
            .ifBlank { row.selectFirst("input.js-magnet-checkbox")?.attr("data-magnet")?.trim().orEmpty() }
        val magnet = rawMagnet.replace("&amp;", "&", ignoreCase = true)
        val href = titleAnchor.attr("href").trim()
        val detailUrl = resolveUrl(baseUrl, href)
        val finalMagnet = if (magnet.startsWith("magnet:", ignoreCase = true)) {
            magnet
        } else {
            val hash = HASH40_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return null
            "magnet:?xt=urn:btih:${hash.lowercase(Locale.ROOT)}"
        }
        val hash = HASH40_REGEX.find(finalMagnet)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
            ?: title.hashCode().toString()
        val tdTexts = row.select("td").map { it.text().trim() }.drop(1)
        val sizeText = tdTexts.firstOrNull { SIZE_REGEX.matches(it) }
            ?: SIZE_REGEX.find(tdTexts.joinToString(" "))?.groupValues?.getOrNull(1).orEmpty()
        val dateText = tdTexts.firstOrNull { DATE_REGEX.containsMatchIn(it) }
            ?.let { DATE_REGEX.find(it)?.groupValues?.getOrNull(1).orEmpty() }.orEmpty()
        return MikanEpisode(
            id = if (subgroupId.isNotEmpty()) "${subgroupId}_$hash" else hash,
            title = title,
            magnet = finalMagnet,
            sizeText = sizeText,
            dateText = dateText,
            subgroupId = subgroupId,
            subgroupName = subgroupName,
            detailUrl = detailUrl,
        )
    }

    private fun MikanEpisode.magnetKey(): String =
        HASH40_REGEX.find(magnet)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT) ?: magnet

    internal fun candidateBases(baseUrl: String, preferredBase: String? = lastWorkingBase): List<String> {
        val clean = normalizeBase(baseUrl)
        val host = runCatching { URI(clean).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        if (host != "mikanani.me" && host != "mikanime.tv") return listOf(clean)
        val officialDefaults = when (host) {
            "mikanani.me" -> listOf(clean, DEFAULT_MIKAN_BASE)
            else -> listOf(clean, ALT_MIKAN_BASE)
        }
        val preferred = preferredBase?.trim()?.trimEnd('/')
        val preferredHost = preferred?.let { runCatching { URI(it).host?.lowercase(Locale.ROOT) }.getOrNull() }
        return if (preferred != null && (preferredHost == "mikanani.me" || preferredHost == "mikanime.tv")) {
            (listOf(preferred) + officialDefaults).distinct()
        } else {
            officialDefaults.distinct()
        }
    }

    private fun normalizeBase(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_MIKAN_BASE }
        val uri = runCatching { URI(clean) }.getOrNull()
        require(uri != null && (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) {
            "蜜柑计划域名必须以 http:// 或 https:// 开头"
        }
        return clean
    }

    private fun resolveUrl(baseUrl: String, path: String): String {
        val p = path.trim()
        if (p.isEmpty()) return ""
        return when {
            p.startsWith("http://", ignoreCase = true) || p.startsWith("https://", ignoreCase = true) -> p
            p.startsWith("//") -> "https:$p"
            p.startsWith("/") -> "${baseUrl.trimEnd('/')}$p"
            else -> "${baseUrl.trimEnd('/')}/$p"
        }
    }

    private suspend fun fetchTextWithFallback(
        baseUrl: String,
        path: String,
        client: OkHttpClient,
        maxBytes: Int,
    ): FetchedPage {
        val bases = candidateBases(baseUrl)
        val probeClient = if (bases.size > 1) {
            client.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        } else {
            client
        }
        var lastError: IOException? = null
        for ((idx, candidate) in bases.withIndex()) {
            val url = "$candidate$path"
            try {
                return fetchText(url, if (idx < bases.lastIndex) probeClient else client, maxBytes, fallbackBase = candidate)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: IOException) {
                lastError = err
            }
        }
        val attempted = bases.joinToString(" / ") { runCatching { URI(it).host }.getOrNull().orEmpty().ifBlank { it } }
        val detail = lastError?.let { describeNetworkError(it) }.orEmpty()
        val msg = if (bases.size > 1) {
            "连接蜜柑计划失败（已尝试 $attempted）：$detail。国内网络可确认使用 mikanime.tv，若仍超时请检查网络/代理或在「站源设置」切换镜像域名。"
        } else {
            "连接蜜柑计划失败（$attempted）：$detail。请在「站源设置」切换到 mikanime.tv 或检查网络/代理。"
        }
        throw ApiException(msg)
    }

    private fun describeNetworkError(err: IOException): String = when (err) {
        is SocketTimeoutException -> "连接或读取超时"
        is UnknownHostException -> "域名解析失败"
        is ConnectException -> "无法建立连接"
        else -> err.message?.takeIf { it.isNotBlank() } ?: "网络异常"
    }

    private suspend fun fetchText(
        url: String,
        client: OkHttpClient,
        maxBytes: Int,
        fallbackBase: String,
    ): FetchedPage {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) {
                throw ApiException("蜜柑计划请求失败（HTTP ${res.code}）", res.code)
            }
            val stream = res.body?.byteStream() ?: throw ApiException("蜜柑计划返回空内容")
            val bytes = BoundedInput.read(stream, maxBytes.toLong())
            val text = bytes.toString(Charsets.UTF_8)
            val lower = text.take(4096).lowercase(Locale.ROOT)
            if ("challenges.cloudflare.com" in lower || "just a moment..." in lower || "cf-turnstile" in lower) {
                throw ApiException("蜜柑计划当前域名触发了安全验证，请在「站源设置」切换备用域名（如 mikanime.tv）或用浏览器打开")
            }
            val finalUrl = res.request.url
            val portPart = if (finalUrl.port != 80 && finalUrl.port != 443) ":${finalUrl.port}" else ""
            val effectiveBase = "${finalUrl.scheme}://${finalUrl.host}$portPart".ifBlank { fallbackBase }
            val effectiveHost = finalUrl.host.lowercase(Locale.ROOT)
            if (effectiveHost == "mikanani.me" || effectiveHost == "mikanime.tv") {
                lastWorkingBase = "https://$effectiveHost"
            }
            FetchedPage(body = text, effectiveBaseUrl = effectiveBase)
        }
    }
}

fun MikanEpisode.toResourceSearchItem(sourceName: String = "蜜柑计划"): ResourceSearchItem = ResourceSearchItem(
    id = "mikan_$id",
    sourceId = "mikan",
    sourceName = subgroupName.ifBlank { sourceName },
    title = title,
    magnet = magnet,
    sizeText = sizeText,
    dateText = dateText,
    detailUrl = detailUrl,
)
